package app.tvguard.coordinator

import app.tvguard.device.InstalledPackage
import app.tvguard.device.InventoryReading
import app.tvguard.scan.AppChangeKind
import app.tvguard.scan.AppHistoryStore
import app.tvguard.scan.ScanProblem
import app.tvguard.scan.ScanResult
import app.tvguard.scan.ScanResultStore
import app.tvguard.scan.Verdict
import app.tvguard.threatdb.InvalidThreatDatabaseException
import app.tvguard.threatdb.ThreatDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class ScanCoordinatorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val ownPackage = installed("app.tvguard")
    private val cleanReading = InventoryReading(listOf(ownPackage), ownPackage.name, isFiltered = false)
    private val emptyDatabase = ThreatDatabase(version = 1, indicatorsByPackageName = emptyMap())
    private val recordedErrors = Collections.synchronizedList(mutableListOf<Exception>())
    private val time = Instant.parse("2026-12-25T08:00:00Z")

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

    @Test
    fun `the last result and its time are shown again after a restart`() {
        val result = coordinator().finishedAfter { startScan() }

        assertEquals(time, result.finishedAt)
        assertEquals(result, coordinator().awaitFinished())
    }

    @Test
    fun `a test scan is not kept and does not set the starting point`() {
        coordinator().finishedAfter { startTestScan() }

        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `changes found by a scan stay until they are marked as seen`() {
        coordinator().finishedAfter { startScan() }
        val withNewApp = cleanReading.copy(packages = cleanReading.packages + installed("com.example.new"))
        coordinator(readInventory = { withNewApp }).finishedAfter { startScan() }

        val restarted = coordinator(readInventory = { withNewApp })
        restarted.finishedAfter { startScan() }
        val change = restarted.history.value.unseenChanges.single()
        assertEquals(AppChangeKind.INSTALLED, change.kind)
        assertEquals("com.example.new", change.packageName)

        runBlocking { restarted.markSeen(listOf(change)).join() }
        assertTrue(restarted.history.value.unseenChanges.isEmpty())
    }

    @Test
    fun `an incomplete scan does not report hidden apps as removed`() {
        val fullReading = cleanReading.copy(packages = cleanReading.packages + installed("com.example.other"))
        coordinator(readInventory = { fullReading }).finishedAfter { startScan() }

        val coordinator = coordinator(readInventory = { cleanReading.copy(isFiltered = true) })
        assertEquals(Verdict.INCOMPLETE, coordinator.finishedAfter { startScan() }.verdict)
        assertTrue(coordinator.history.value.unseenChanges.isEmpty())
    }

    @Test
    fun `a result that cannot be saved is still shown, and says so`() {
        val blockedFolder = folder.newFile("not-a-folder")
        val coordinator = coordinator(storage = blockedFolder)

        assertEquals(Verdict.NO_KNOWN_THREATS, coordinator.finishedAfter { startScan() }.verdict)
        assertFalse((coordinator.state.value as ScanState.Finished).isSaved)
        assertTrue(recordedErrors.isNotEmpty())
        assertNull(coordinator.history.value.trackedSince)
    }

    @Test
    fun `a scan that could not be saved is not mistaken for a saved one after a restart`() {
        val firstResult = coordinator().finishedAfter { startScan() }
        val withNewApp = cleanReading.copy(packages = cleanReading.packages + installed("com.example.new"))

        listOf("history.json.new", "result.json.new").forEach { blockedFile ->
            // A folder where the temporary file goes makes the write fail.
            val blocker = folder.newFolder(blockedFile)
            val coordinator = coordinator(readInventory = { withNewApp })
            coordinator.finishedAfter { startScan() }

            assertFalse((coordinator.state.value as ScanState.Finished).isSaved)
            assertEquals(firstResult, coordinator().awaitFinished())
            blocker.delete()
        }

        val recovered = coordinator(readInventory = { withNewApp })
        recovered.finishedAfter { startScan() }
        assertEquals("com.example.new", recovered.history.value.unseenChanges.single().packageName)
    }

    @Test
    fun `alerts go out after the result is shown, and their failure changes nothing`() {
        lateinit var coordinator: ScanCoordinator
        var stateWhileSending: ScanState? = null
        coordinator = coordinator(
            sendAlerts = {
                stateWhileSending = coordinator.state.value
                error("sending failed")
            },
        )

        val result = coordinator.finishedAfter { startScan() }

        assertEquals(ScanState.Finished(result), stateWhileSending)
        assertEquals(ScanState.Finished(result), coordinator.state.value)
        assertEquals(Verdict.NO_KNOWN_THREATS, result.verdict)
        assertEquals("sending failed", recordedErrors.single().message)
    }

    private fun installed(name: String) =
        InstalledPackage(name, versionName = "1.0", isSystemApp = false, versionCode = 1)

    private fun coordinator(
        loadDatabase: () -> ThreatDatabase = { emptyDatabase },
        readInventory: () -> InventoryReading = { cleanReading },
        storage: File = folder.root,
        sendAlerts: suspend (ScanResult) -> Unit = {},
    ) = ScanCoordinator(
        loadDatabase = loadDatabase,
        readInventory = readInventory,
        resultStore = ScanResultStore(File(storage, "result.json"), recordedErrors::add),
        historyStore = AppHistoryStore(File(storage, "history.json"), recordedErrors::add),
        sendAlerts = sendAlerts,
        recordError = recordedErrors::add,
        currentTimeInMillis = { 0 },
        now = { time },
        scope = CoroutineScope(Dispatchers.Default),
    )

    private fun ScanCoordinator.finishedAfter(start: ScanCoordinator.() -> Job): ScanResult {
        runBlocking { start().join() }
        return awaitFinished()
    }

    private fun ScanCoordinator.awaitFinished(): ScanResult = runBlocking {
        withTimeout(5_000) { state.first { it is ScanState.Finished } as ScanState.Finished }.result
    }
}
