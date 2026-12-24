package app.tvguard.coordinator

import app.tvguard.threatdb.TestList
import app.tvguard.threatdb.ThreatDatabaseParser
import app.tvguard.threatdb.ThreatDatabaseStore
import app.tvguard.threatdb.ThreatDatabaseVerifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException

class UpdateCoordinatorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val now = Instant.parse("2026-12-25T10:00:00Z")
    private val recordedErrors = mutableListOf<Exception>()

    @Test
    fun `a newer list is kept and shown with the time`() {
        val state = stateAfter { TestList.signed(TestList.json(version = 2)) }

        assertEquals(UpdateStatus.UPDATED, state.status)
        assertEquals(2, state.database?.version)
        assertEquals(now, state.lastCheckedAt)
    }

    @Test
    fun `the same list counts as a successful check`() {
        val state = stateAfter { TestList.signed(TestList.json(version = 1)) }

        assertEquals(UpdateStatus.CURRENT, state.status)
        assertEquals(now, state.lastCheckedAt)
    }

    @Test
    fun `being offline keeps the list, does not count as a check, and is not an error`() {
        listOf(UnknownHostException(), SocketTimeoutException()).forEach { offline ->
            val state = stateAfter { throw offline }

            assertEquals(UpdateStatus.UNREACHABLE, state.status)
            assertEquals(1, state.database?.version)
            assertNull(state.lastCheckedAt)
        }
        assertTrue(recordedErrors.isEmpty())
    }

    @Test
    fun `a refused certificate is recorded, so it can be read on the box`() {
        assertEquals(UpdateStatus.UNREACHABLE, stateAfter { throw SSLHandshakeException("refused") }.status)
        assertEquals("refused", recordedErrors.single().message)
    }

    @Test
    fun `a badly signed list is rejected, recorded, and does not count as a check`() {
        val state = stateAfter { TestList.signed(TestList.json(version = 9), TestList.newKeys()) }

        assertEquals(UpdateStatus.REJECTED, state.status)
        assertEquals(1, state.database?.version)
        assertNull(state.lastCheckedAt)
        assertEquals(1, recordedErrors.size)
    }

    @Test
    fun `a second start while checking does not download twice, but a later one does`() {
        val downloads = AtomicInteger()
        val release = CountDownLatch(1)
        val coordinator = coordinator {
            downloads.incrementAndGet()
            release.await()
            TestList.signed(TestList.json(version = 1))
        }

        coordinator.startUpdate()
        coordinator.startUpdate()
        release.countDown()
        coordinator.awaitDone()
        assertEquals(1, downloads.get())

        val deadline = System.currentTimeMillis() + 5_000
        while (downloads.get() < 2 && System.currentTimeMillis() < deadline) {
            coordinator.startUpdate()
            Thread.sleep(5)
        }
        assertEquals(2, downloads.get())
    }

    private fun stateAfter(download: () -> ByteArray): UpdateState =
        coordinator(download).apply { startUpdate() }.awaitDone()

    private fun coordinator(download: () -> ByteArray) = UpdateCoordinator(
        download,
        ThreatDatabaseStore(
            folder.root,
            { ThreatDatabaseParser.parse(TestList.json(version = 1)) },
            ThreatDatabaseVerifier(TestList.keys.public),
            recordedErrors::add,
        ),
        recordedErrors::add,
        { now },
        CoroutineScope(Dispatchers.Default),
    )

    private fun UpdateCoordinator.awaitDone(): UpdateState = runBlocking {
        withTimeout(5_000) { state.first { it.status != UpdateStatus.CHECKING } }
    }
}
