package app.tvguard.coordinator

import android.app.Application
import app.tvguard.alerts.AlertQueueStore
import app.tvguard.alerts.AlertText
import app.tvguard.alerts.Channel
import app.tvguard.alerts.PhoneBrowser
import app.tvguard.alerts.SecretStore
import app.tvguard.alerts.SendResult
import app.tvguard.alerts.SetupPage
import app.tvguard.alerts.englishTexts
import app.tvguard.alerts.finding
import app.tvguard.alerts.scanThatFound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.security.KeyStoreException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class AlertCoordinatorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val key = KeyGenerator.getInstance("AES").generateKey()
    private val errors = Collections.synchronizedList(mutableListOf<Exception>())
    private val sent = Collections.synchronizedList(mutableListOf<String>())
    private var answer = SendResult.SENT
    private val queue by lazy { AlertQueueStore(folder.root.resolve("queue.json"), errors::add) }

    @After
    fun stop() = scope.cancel()

    @Test
    fun `without a webhook it serves the phone page, and saves what the phone sends`() {
        val coordinator = coordinator().apply { open() }
        val page = coordinator.awaitPage()

        assertEquals(200, PhoneBrowser.send(page.address, page.code, WEBHOOK).first)

        assertEquals(AlertState(isSetUp = true, notice = AlertNotice.SAVED), coordinator.awaitNotice())
        assertEquals(WEBHOOK, store().read())
        assertNotListening(page)
    }

    @Test
    fun `with a webhook it does not listen until asked`() {
        store().save(WEBHOOK)
        val coordinator = coordinator().apply { open() }
        assertEquals(AlertState(isSetUp = true), coordinator.await { it.isSetUp != null })

        coordinator.startPhonePage()
        val page = coordinator.awaitPage()
        PhoneBrowser.send(page.address, page.code, "$WEBHOOK-new")

        assertEquals(AlertNotice.SAVED, coordinator.awaitNotice().notice)
        assertEquals("$WEBHOOK-new", store().read())
    }

    @Test
    fun `leaving the screen stops the page`() {
        val coordinator = coordinator().apply { open() }
        val page = coordinator.awaitPage()

        coordinator.close()

        assertEquals(AlertState(), coordinator.await { it.phonePage == null })
        assertNotListening(page)
        assertNull(store().read())
    }

    @Test
    fun `coming back gives a new page, and the old one stays closed`() {
        val coordinator = coordinator().apply { open() }
        val oldPage = coordinator.awaitPage()
        coordinator.close()
        coordinator.open()

        val newPage = coordinator.await { it.phonePage != null && it.phonePage != oldPage }.phonePage!!
        assertEquals(200, PhoneBrowser.open(newPage.link).first)
        assertNotListening(oldPage)
    }

    @Test
    fun `the time limit stops the page`() {
        val coordinator = coordinator(timeLimit = 300.milliseconds).apply { open() }
        val page = coordinator.awaitPage()

        assertEquals(AlertState(isSetUp = false, notice = AlertNotice.TIME_UP), coordinator.awaitNotice())
        assertNotListening(page)
    }

    @Test
    fun `five wrong codes stop the page`() {
        val coordinator = coordinator().apply { open() }
        val page = coordinator.awaitPage()

        repeat(5) { PhoneBrowser.send(page.address, "wrong", WEBHOOK) }

        assertEquals(AlertNotice.TOO_MANY_WRONG_CODES, coordinator.awaitNotice().notice)
        assertNotListening(page)
        assertNull(store().read())
    }

    @Test
    fun `says when there is no network to serve the page on`() {
        val offline = coordinator(readLocalAddress = { null }).apply { open() }
        assertEquals(AlertNotice.PAGE_UNAVAILABLE, offline.awaitNotice().notice)
        assertEquals(emptyList<Exception>(), errors)

        val failing = coordinator(readLocalAddress = { throw IOException("example") }).apply { open() }
        assertEquals(AlertNotice.PAGE_UNAVAILABLE, failing.awaitNotice().notice)
        assertEquals(1, errors.size)
    }

    @Test
    fun `nothing is saved when the box cannot encrypt it`() {
        val coordinator = coordinator(loadKey = { throw KeyStoreException("example") })

        assertTrue(coordinator.saveTyped(listOf(WEBHOOK)))

        assertEquals(AlertState(isSetUp = false, notice = AlertNotice.NOT_STORED), coordinator.awaitNotice())
        assertEquals(0, folder.root.list().orEmpty().size)
        assertEquals("example", errors.single().message)
    }

    @Test
    fun `a typed webhook ends the phone page, and a typing mistake does not`() {
        val coordinator = coordinator().apply { open() }
        val page = coordinator.awaitPage()

        assertFalse(coordinator.saveTyped(listOf("https://example.com/")))
        assertEquals(200, PhoneBrowser.open(page.link).first)

        assertTrue(coordinator.saveTyped(listOf(" $WEBHOOK ")))
        assertEquals(AlertNotice.SAVED, coordinator.awaitNotice().notice)
        assertEquals(WEBHOOK, store().read())
        assertNotListening(page)
    }

    @Test
    fun `reports how the test alert went`() {
        store().save(WEBHOOK)
        val expectedNotices = mapOf(
            SendResult.SENT to AlertNotice.SENT,
            SendResult.REFUSED to AlertNotice.REFUSED,
            SendResult.BUSY to AlertNotice.BUSY,
            SendResult.UNREACHABLE to AlertNotice.UNREACHABLE,
        )
        expectedNotices.forEach { (result, notice) ->
            answer = result
            val coordinator = coordinator().apply { sendTest() }
            assertEquals(AlertState(isSetUp = true, notice = notice), coordinator.await { it.notice == notice })
        }
        assertEquals(List(4) { WEBHOOK }, sent)
    }

    @Test
    fun `an impatient second press sends one message`() {
        store().save(WEBHOOK)
        val discordAnswers = CountDownLatch(1)
        val coordinator = coordinator(beforeAnswer = { discordAnswers.await(5, TimeUnit.SECONDS) })
        coordinator.sendTest()
        coordinator.await { it.notice == AlertNotice.SENDING }

        coordinator.sendTest()
        discordAnswers.countDown()

        coordinator.await { it.notice == AlertNotice.SENT }
        assertEquals(1, sent.size)
    }

    @Test
    fun `a removed webhook is gone, and no test can be sent`() {
        store().save(WEBHOOK)
        val coordinator = coordinator().apply { remove() }
        assertEquals(AlertState(isSetUp = false, notice = AlertNotice.REMOVED), coordinator.awaitNotice())

        coordinator.sendTest()
        assertEquals(AlertState(isSetUp = false), coordinator.await { it.notice == null })
        assertNull(store().read())
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `a new webhook is told what was found before, also if another one was told already`() {
        store().save(WEBHOOK)
        queue.record(scanThatFound(finding("com.example.bad")))
        queue.markSent(Channel.DISCORD, queue.waitingFor(Channel.DISCORD))
        val coordinator = coordinator().apply { open() }
        assertEquals(AlertCounts(found = 1, waiting = 0), coordinator.await { it.isSetUp == true }.counts)

        coordinator.saveTyped(listOf("$WEBHOOK-new"))

        awaitTrue { sent == listOf("$WEBHOOK-new") }
        coordinator.await { it.notice == AlertNotice.SAVED && it.counts == AlertCounts(found = 1, waiting = 0) }
    }

    @Test
    fun `alerts can be sent again, and one that fails is shown as waiting`() {
        store().save(WEBHOOK)
        queue.record(scanThatFound(finding("com.example.bad")))
        queue.markSent(Channel.DISCORD, queue.waitingFor(Channel.DISCORD))
        val coordinator = coordinator()

        coordinator.sendAgain()
        assertEquals(AlertCounts(found = 1, waiting = 0), coordinator.await { it.notice == AlertNotice.SENT }.counts)

        answer = SendResult.REFUSED
        coordinator.sendAgain()
        assertEquals(AlertCounts(found = 1, waiting = 1), coordinator.await { it.notice == AlertNotice.REFUSED }.counts)
        assertEquals(2, sent.size)
    }

    private fun awaitTrue(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(5)
        assertTrue("timed out", condition())
    }

    private fun coordinator(
        timeLimit: Duration = 10.minutes,
        readLocalAddress: () -> InetAddress? = InetAddress::getLoopbackAddress,
        loadKey: () -> SecretKey = { key },
        beforeAnswer: () -> Unit = {},
    ): AlertCoordinator {
        val store = store(loadKey)
        val delivery = AlertDelivery(
            queue = queue,
            secretStores = mapOf(Channel.DISCORD to store),
            send = { _, webhook, _ ->
                sent += webhook
                beforeAnswer()
                answer
            },
            texts = AlertText(englishTexts) { "" },
            planRetry = {},
            recordError = errors::add,
        )
        return AlertCoordinator(
            Channel.DISCORD,
            store,
            delivery,
            SetupPage(Channel.DISCORD, englishTexts),
            readLocalAddress,
            errors::add,
            scope,
            timeLimit,
        )
    }

    private fun store(loadKey: () -> SecretKey = { key }) =
        SecretStore(folder.root.resolve("webhook.json"), loadKey, errors::add)

    private fun AlertCoordinator.await(condition: (AlertState) -> Boolean): AlertState =
        runBlocking { withTimeout(5_000) { state.first(condition) } }

    private fun AlertCoordinator.awaitPage(): PhonePage = await { it.phonePage != null }.phonePage!!

    private fun AlertCoordinator.awaitNotice(): AlertState = await { it.notice != null }

    private fun assertNotListening(page: PhonePage) {
        assertThrows(IOException::class.java) { PhoneBrowser.open(page.address) }
    }

    private companion object {
        const val WEBHOOK = "https://discord.com/api/webhooks/1/made-up-token"
    }
}
