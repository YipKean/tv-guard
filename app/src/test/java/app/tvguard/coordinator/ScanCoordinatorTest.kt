package app.tvguard.coordinator

import app.tvguard.device.InstalledPackage
import app.tvguard.device.InventoryReading
import app.tvguard.scan.ScanProblem
import app.tvguard.scan.ScanResult
import app.tvguard.scan.Verdict
import app.tvguard.threatdb.InvalidThreatDatabaseException
import app.tvguard.threatdb.ThreatDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class ScanCoordinatorTest {
    private val ownPackage = InstalledPackage("app.tvguard", versionName = "1.0", isSystemApp = false)
    private val cleanReading = InventoryReading(listOf(ownPackage), ownPackage.name, isFiltered = false)
    private val emptyDatabase = ThreatDatabase(version = 1, indicatorsByPackageName = emptyMap())
    private val recordedErrors = mutableListOf<Exception>()

    @Test
    fun `nothing is claimed before the first scan`() {
        assertEquals(ScanState.NotScanned, coordinator().state.value)
    }

    @Test
    fun `an unusable database makes the scan unavailable and is recorded`() {
        val coordinator = coordinator(loadDatabase = { throw InvalidThreatDatabaseException("broken") })

        val result = coordinator.finishedAfter { startScan() }

        assertEquals(Verdict.UNAVAILABLE, result.verdict)
        assertEquals(ScanProblem.DATABASE_UNUSABLE, result.problem)
        assertEquals("broken", recordedErrors.single().message)
    }

    @Test
    fun `a failing package list makes the scan unavailable and is recorded`() {
        val coordinator = coordinator(readInventory = { throw SecurityException("refused") })

        val result = coordinator.finishedAfter { startScan() }

        assertEquals(Verdict.UNAVAILABLE, result.verdict)
        assertEquals(ScanProblem.INVENTORY_UNREADABLE, result.problem)
        assertEquals("refused", recordedErrors.single().message)
    }

    @Test
    fun `the fake threat does not stay in the next real scan`() {
        val coordinator = coordinator()

        assertEquals(Verdict.TEST_PASSED, coordinator.finishedAfter { startTestScan() }.verdict)
        assertEquals(Verdict.NO_KNOWN_THREATS, coordinator.finishedAfter { startScan() }.verdict)
    }

    @Test
    fun `a second start while scanning does not scan twice`() {
        val inventoryReads = AtomicInteger()
        val release = CountDownLatch(1)
        val coordinator = coordinator(
            readInventory = {
                inventoryReads.incrementAndGet()
                release.await()
                cleanReading
            },
        )

        coordinator.startScan()
        coordinator.startScan()
        coordinator.startTestScan()
        assertEquals(ScanState.Running, coordinator.state.value)
        release.countDown()

        assertEquals(Verdict.NO_KNOWN_THREATS, coordinator.awaitFinished().verdict)
        assertEquals(1, inventoryReads.get())
    }

    private fun coordinator(
        loadDatabase: () -> ThreatDatabase = { emptyDatabase },
        readInventory: () -> InventoryReading = { cleanReading },
    ) = ScanCoordinator(loadDatabase, readInventory, recordedErrors::add, { 0 }, CoroutineScope(Dispatchers.Default))

    private fun ScanCoordinator.finishedAfter(start: ScanCoordinator.() -> Unit): ScanResult {
        start()
        return awaitFinished()
    }

    private fun ScanCoordinator.awaitFinished(): ScanResult = runBlocking {
        withTimeout(5_000) { state.first { it is ScanState.Finished } as ScanState.Finished }.result
    }
}
