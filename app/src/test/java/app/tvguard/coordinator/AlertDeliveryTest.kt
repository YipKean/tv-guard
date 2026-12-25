package app.tvguard.coordinator

import android.app.Application
import app.tvguard.alerts.AlertQueueStore
import app.tvguard.alerts.AlertText
import app.tvguard.alerts.Channel
import app.tvguard.alerts.SecretStore
import app.tvguard.alerts.SendResult
import app.tvguard.alerts.englishTexts
import app.tvguard.alerts.finding
import app.tvguard.alerts.scanThatFound
import app.tvguard.scan.ScanResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class AlertDeliveryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val key = KeyGenerator.getInstance("AES").generateKey()
    private val errors = Collections.synchronizedList(mutableListOf<Exception>())
    private val sent = Collections.synchronizedList(mutableListOf<Pair<Channel, String>>())
    private var answerFor: (Channel) -> SendResult = { SendResult.SENT }
    private var plannedRetries = 0
    private var boxName = ""
    private val stores by lazy {
        Channel.entries.associateWith { SecretStore(File(folder.root, it.fileName), { key }, errors::add) }
    }
    private val bad = finding("com.example.bad")
    private val other = finding("com.example.other")

    @Test
    fun `a new finding is sent once, also after a restart`() {
        setUp(Channel.DISCORD)

        deliver(scanThatFound(bad))
        deliver(scanThatFound(bad))
        assertEquals(1, sent.size)
        assertTrue("com.example.bad" in sent.single().second)

        deliver(scanThatFound(bad, other))
        assertEquals(2, sent.size)
        assertFalse("com.example.bad" in sent.last().second)
        assertEquals(0, plannedRetries)
    }

    @Test
    fun `an ordinary scan sends nothing`() {
        setUp(Channel.DISCORD)

        deliver(scanThatFound())

        assertEquals(0, sent.size)
    }

    @Test
    fun `an alert that failed waits, and a retry sends it`() {
        setUp(Channel.DISCORD)
        listOf(SendResult.UNREACHABLE, SendResult.BUSY).forEachIndexed { index, failure ->
            answerFor = { failure }
            deliver(scanThatFound(bad))
            assertEquals(index + 1, plannedRetries)
        }
        assertEquals(AlertCounts(found = 1, waiting = 1), delivery().countsFor(Channel.DISCORD))
        assertTrue(runBlocking { delivery().sendWaiting() })

        answerFor = { SendResult.SENT }
        sent.clear()
        assertFalse(runBlocking { delivery().sendWaiting() })
        assertFalse(runBlocking { delivery().sendWaiting() })

        assertEquals(1, sent.size)
        assertEquals(AlertCounts(found = 1, waiting = 0), delivery().countsFor(Channel.DISCORD))
    }

    @Test
    fun `a channel that fails holds up no other one, and only it is retried`() {
        setUp(Channel.DISCORD, Channel.TELEGRAM)
        val failures = listOf(SendResult.UNREACHABLE, SendResult.BUSY, SendResult.REFUSED)
        Channel.entries.forEach { failing ->
            val working = Channel.entries.single { it != failing }
            failures.forEach { failure ->
                deliver(scanThatFound())
                sent.clear()
                answerFor = { if (it == failing) failure else SendResult.SENT }
                deliver(scanThatFound(bad))
                assertEquals(Channel.entries, sent.map { it.first })
                assertEquals(1, delivery().countsFor(failing).waiting)
                assertEquals(0, delivery().countsFor(working).waiting)

                sent.clear()
                answerFor = { SendResult.SENT }
                runBlocking { delivery().sendWaiting() }
                assertEquals(listOf(failing), sent.map { it.first })
            }
        }
    }

    @Test
    fun `starting one channel over leaves the other alone`() {
        setUp(Channel.DISCORD, Channel.TELEGRAM)
        deliver(scanThatFound(bad))
        sent.clear()

        runBlocking { delivery().startOver(Channel.TELEGRAM) }

        assertEquals(listOf(Channel.TELEGRAM), sent.map { it.first })
    }

    @Test
    fun `a refused alert is not retried soon, but the next scan sends it`() {
        setUp(Channel.DISCORD)
        answerFor = { SendResult.REFUSED }
        deliver(scanThatFound(bad))
        assertEquals(0, plannedRetries)
        assertFalse(runBlocking { delivery().sendWaiting() })

        answerFor = { SendResult.SENT }
        sent.clear()
        deliver(scanThatFound(bad))
        assertEquals(1, sent.size)
    }

    @Test
    fun `without a channel nothing is sent, and setting one up reports what is known`() {
        deliver(scanThatFound(bad))
        assertEquals(0, sent.size)
        assertEquals(0, plannedRetries)
        assertNull(delivery().sendTest(Channel.DISCORD))

        setUp(Channel.DISCORD)
        assertEquals(SendResult.SENT, runBlocking { delivery().startOver(Channel.DISCORD) })
        assertEquals(1, sent.size)
    }

    @Test
    fun `starting over sends again what was sent before, and plans a retry if that fails`() {
        setUp(Channel.DISCORD)
        deliver(scanThatFound(bad))

        answerFor = { SendResult.UNREACHABLE }
        assertEquals(SendResult.UNREACHABLE, runBlocking { delivery().startOver(Channel.DISCORD) })

        assertEquals(2, sent.size)
        assertEquals(1, plannedRetries)
        assertEquals(1, delivery().countsFor(Channel.DISCORD).waiting)
    }

    @Test
    fun `many findings are split, and only the part that failed waits`() {
        setUp(Channel.DISCORD)
        val findings = List(7) { finding("com.example.bad$it") }
        answerFor = { if (sent.size == 1) SendResult.SENT else SendResult.BUSY }

        deliver(scanThatFound(*findings.toTypedArray()))

        assertEquals(2, sent.size)
        assertEquals(AlertCounts(found = 7, waiting = 2), delivery().countsFor(Channel.DISCORD))
    }

    @Test
    fun `an alert goes out even if the queue cannot be saved`() {
        setUp(Channel.DISCORD)
        folder.newFolder("queue.json.new")
        val delivery = delivery()

        runBlocking { repeat(2) { delivery.deliver(scanThatFound(bad)) } }

        assertEquals(1, sent.size)
        assertTrue(errors.isNotEmpty())
    }

    @Test
    fun `two runs at the same time send it once`() {
        setUp(Channel.DISCORD)
        val isSending = CountDownLatch(1)
        val mayAnswer = CountDownLatch(1)
        answerFor = {
            isSending.countDown()
            mayAnswer.await(5, TimeUnit.SECONDS)
            SendResult.SENT
        }
        val delivery = delivery()

        runBlocking(Dispatchers.IO) {
            launch { delivery.deliver(scanThatFound(bad)) }
            isSending.await(5, TimeUnit.SECONDS)
            launch { delivery.sendWaiting() }
            mayAnswer.countDown()
        }

        assertEquals(1, sent.size)
    }

    @Test
    fun `both kinds of alert name the box`() {
        setUp(Channel.DISCORD)
        boxName = "Living room TV"

        delivery().sendTest(Channel.DISCORD)
        deliver(scanThatFound(bad))

        assertEquals(2, sent.count { "Box: Living room TV" in it.second })
    }

    private fun setUp(vararg channels: Channel) = channels.forEach { stores.getValue(it).save("made-up-secret-$it") }

    /** A new one each time, like after a restart of the app. */
    private fun delivery() = AlertDelivery(
        queue = AlertQueueStore(File(folder.root, "queue.json"), errors::add),
        secretStores = stores,
        send = { channel, secret, text ->
            assertEquals("made-up-secret-$channel", secret)
            sent += channel to text
            answerFor(channel)
        },
        texts = AlertText(englishTexts) { boxName },
        planRetry = { plannedRetries++ },
        recordError = errors::add,
    )

    private fun deliver(result: ScanResult) = runBlocking { delivery().deliver(result) }
}
