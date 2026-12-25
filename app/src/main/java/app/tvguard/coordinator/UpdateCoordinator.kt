package app.tvguard.coordinator

import app.tvguard.threatdb.ThreatDatabase
import app.tvguard.threatdb.ThreatDatabaseStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant

enum class UpdateStatus { CHECKING, CURRENT, UPDATED, UNREACHABLE, REJECTED }

/** [database] is the list the next scan uses, or null if it is not known yet or cannot be read. */
data class UpdateState(val status: UpdateStatus, val database: ThreatDatabase?, val lastCheckedAt: Instant?)

/** Looks for a newer malware list. A failure keeps the current list and never blocks a scan. */
class UpdateCoordinator(
    private val download: () -> ByteArray,
    private val store: ThreatDatabaseStore,
    private val recordError: (Exception) -> Unit,
    private val now: () -> Instant,
    private val scope: CoroutineScope,
) {
    private val lock = Any()
    private var latestUpdate: Job? = null
    private val mutableState = MutableStateFlow(UpdateState(UpdateStatus.CHECKING, null, null))
    val state: StateFlow<UpdateState> = mutableState.asStateFlow()

    /** Returns the check that is already running, if there is one. */
    fun startUpdate(): Job = synchronized(lock) {
        latestUpdate?.takeIf { it.isActive } ?: scope.launch {
            show(UpdateStatus.CHECKING)
            show(update())
        }.also { latestUpdate = it }
    }

    private fun update(): UpdateStatus = try {
        val isNewer = store.accept(download())
        store.recordCheck(now())
        if (isNewer) UpdateStatus.UPDATED else UpdateStatus.CURRENT
    } catch (e: IOException) {
        if (!e.isOffline()) recordError(e)
        UpdateStatus.UNREACHABLE
    } catch (e: Exception) {
        recordError(e)
        UpdateStatus.REJECTED
    }

    private fun show(status: UpdateStatus) {
        val database = try {
            store.load()
        } catch (e: Exception) {
            recordError(e)
            null
        }
        mutableState.value = UpdateState(status, database, store.lastCheckedAt())
    }

    // Being offline is normal. Anything else, such as a refused certificate, has to be readable on the box.
    private fun IOException.isOffline() =
        this is UnknownHostException || this is SocketException || this is SocketTimeoutException
}
