package app.tvguard.coordinator

import app.tvguard.alerts.Channel
import app.tvguard.alerts.SecretStore
import app.tvguard.alerts.SendResult
import app.tvguard.alerts.SetupEnd
import app.tvguard.alerts.SetupForm
import app.tvguard.alerts.SetupPage
import app.tvguard.alerts.SetupPageServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetAddress
import java.security.SecureRandom
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** The latest thing to tell the owner about alerts. */
enum class AlertNotice {
    SAVED,
    NOT_STORED,
    REMOVED,
    NOT_REMOVED,
    PAGE_UNAVAILABLE,
    TIME_UP,
    TOO_MANY_WRONG_CODES,
    SENDING,
    SENT,
    REFUSED,
    BUSY,
    UNREACHABLE,
}

/** Where a phone finds the setup page, and the one-time code it has to send. */
data class PhonePage(val address: String, val code: String) {
    val link: String get() = "$address/?code=$code"
}

/** [isSetUp] is null until it has been read. [phonePage] is null while the box is not listening. */
data class AlertState(
    val isSetUp: Boolean? = null,
    val phonePage: PhonePage? = null,
    val notice: AlertNotice? = null,
    val counts: AlertCounts = AlertCounts(),
)

/** Everything the screen of one [channel] can do. The box listens for a phone only between [open] and [close]. */
class AlertCoordinator(
    private val channel: Channel,
    private val secretStore: SecretStore,
    private val delivery: AlertDelivery,
    private val phonePages: SetupPage,
    private val readLocalAddress: () -> InetAddress?,
    private val recordError: (Exception) -> Unit,
    private val scope: CoroutineScope,
    private val timeLimit: Duration = 10.minutes,
) {
    private val lock = Mutex()
    private var latestStep: Job? = null
    private val mutableState = MutableStateFlow(AlertState())
    val state: StateFlow<AlertState> = mutableState.asStateFlow()

    /** For other screens. [state] only knows it between [open] and [close]. */
    suspend fun isSetUp(): Boolean = withContext(Dispatchers.IO) { secretStore.read() != null }

    /** If the channel is not set up, this goes straight to the phone page. */
    fun open() = next {
        show(notice = null)
        if (state.value.isSetUp == false) servePhonePage()
    }

    fun close() = next { mutableState.value = AlertState() }

    fun startPhonePage() = next { servePhonePage() }

    /** False if the values cannot be right. Then nothing changes. */
    fun saveTyped(values: List<String>): Boolean {
        val secret = channel.secretIn(values) ?: return false
        next { finish(if (store(secret)) AlertNotice.SAVED else AlertNotice.NOT_STORED) }
        return true
    }

    fun remove() = next {
        val isRemoved = attempt { secretStore.clear() }
        finish(if (isRemoved) AlertNotice.REMOVED else AlertNotice.NOT_REMOVED)
    }

    fun sendTest() = report { delivery.sendTest(channel) }

    /** Sends an alert about everything found, also about what was sent before. */
    fun sendAgain() = report { delivery.startOver(channel) }

    private fun report(sendAlert: suspend () -> SendResult?) {
        // A second press must not send a second message.
        if (state.value.notice == AlertNotice.SENDING) return
        next {
            mutableState.update { it.copy(phonePage = null, notice = AlertNotice.SENDING) }
            show(sendAlert()?.let(::noticeFor))
        }
    }

    /** Only one step runs at a time. A new one ends the phone page of the one before, and waits until it is closed. */
    @Synchronized
    private fun next(step: suspend () -> Unit) {
        latestStep?.cancel()
        latestStep = scope.launch { lock.withLock { step() } }
    }

    private suspend fun servePhonePage() {
        val notice = try {
            val address = readLocalAddress()
            if (address == null) AlertNotice.PAGE_UNAVAILABLE else noticeFor(serveAt(address))
        } catch (e: IOException) {
            recordError(e)
            AlertNotice.PAGE_UNAVAILABLE
        }
        finish(notice)
    }

    private suspend fun serveAt(address: InetAddress): SetupEnd = coroutineScope {
        val code = SecureRandom().nextInt(CODE_COUNT).toString().padStart(CODE_LENGTH, '0')
        val form = SetupForm(channel, code, ::store)
        SetupPageServer(address, form, phonePages).use { server ->
            launch { server.serve() }
            val page = PhonePage("http://${address.hostAddress}:${server.port}", code)
            mutableState.update { it.copy(phonePage = page, notice = null) }
            try {
                withTimeoutOrNull(timeLimit) { form.end.first { it != null } }
            } finally {
                form.close()
            }
        }
        checkNotNull(form.end.value)
    }

    private fun finish(notice: AlertNotice) {
        show(notice)
        // Whoever is behind the new webhook or token was not told anything yet. Not a step, so that leaving the
        // screen does not stop it.
        if (notice != AlertNotice.SAVED && notice != AlertNotice.REMOVED) return
        scope.launch {
            delivery.startOver(channel)
            mutableState.update { if (it.isSetUp == null) it else it.copy(counts = delivery.countsFor(channel)) }
        }
    }

    private fun show(notice: AlertNotice?) {
        mutableState.value =
            AlertState(secretStore.read() != null, notice = notice, counts = delivery.countsFor(channel))
    }

    private fun noticeFor(end: SetupEnd): AlertNotice = when (end) {
        SetupEnd.SAVED -> AlertNotice.SAVED
        SetupEnd.NOT_STORED -> AlertNotice.NOT_STORED
        SetupEnd.TOO_MANY_WRONG_CODES -> AlertNotice.TOO_MANY_WRONG_CODES
        SetupEnd.CLOSED -> AlertNotice.TIME_UP
    }

    private fun noticeFor(result: SendResult): AlertNotice = when (result) {
        SendResult.SENT -> AlertNotice.SENT
        SendResult.REFUSED -> AlertNotice.REFUSED
        SendResult.BUSY -> AlertNotice.BUSY
        SendResult.UNREACHABLE -> AlertNotice.UNREACHABLE
    }

    private fun store(secret: String): Boolean = attempt { secretStore.save(secret) }

    private fun attempt(step: () -> Unit): Boolean = try {
        step()
        true
    } catch (e: Exception) {
        recordError(e)
        false
    }

    private companion object {
        const val CODE_LENGTH = 6
        const val CODE_COUNT = 1_000_000
    }
}
