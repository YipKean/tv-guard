package app.tvguard.coordinator

import app.tvguard.device.InventoryReading
import app.tvguard.scan.AppChange
import app.tvguard.scan.AppHistory
import app.tvguard.scan.AppHistoryStore
import app.tvguard.scan.ScanEngine
import app.tvguard.scan.ScanProblem
import app.tvguard.scan.ScanResult
import app.tvguard.scan.ScanResultStore
import app.tvguard.scan.ScanStatus
import app.tvguard.threatdb.ThreatDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant

sealed interface ScanState {
    data object NotScanned : ScanState

    data object Running : ScanState

    data class Finished(val result: ScanResult, val isSaved: Boolean = true) : ScanState
}

class ScanCoordinator(
    private val loadDatabase: () -> ThreatDatabase,
    private val readInventory: () -> InventoryReading,
    private val resultStore: ScanResultStore,
    private val historyStore: AppHistoryStore,
    private val sendAlerts: suspend (ScanResult) -> Unit,
    private val recordError: (Exception) -> Unit,
    private val currentTimeInMillis: () -> Long,
    private val now: () -> Instant,
    private val scope: CoroutineScope,
) {
    private val lock = Any()
    private var latestScan: Job? = null

    private val mutableState = MutableStateFlow<ScanState>(ScanState.NotScanned)
    val state: StateFlow<ScanState> = mutableState.asStateFlow()

    private val mutableHistory = MutableStateFlow(AppHistory(trackedSince = null, unseenChanges = emptyList()))
    val history: StateFlow<AppHistory> = mutableHistory.asStateFlow()

    init {
        scope.launch { showSaved() }
    }

    /** Returns the scan that is already running, if there is one. */
    fun startScan(): Job = start(isTest = false)

    /** Scans with a harmless extra entry that matches this app, to prove that a match is reported. */
    fun startTestScan(): Job = start(isTest = true)

    fun markSeen(changes: List<AppChange>): Job = scope.launch {
        attempt { updateHistory { markSeen(changes) } }
    }

    // A scan that started first is newer than anything saved.
    private fun showSaved() {
        attempt { updateHistory { read() } }
        val saved = resultStore.load() ?: return
        mutableState.compareAndSet(ScanState.NotScanned, ScanState.Finished(saved))
    }

    private fun start(isTest: Boolean): Job = synchronized(lock) {
        val runningScan = latestScan.takeIf { mutableState.value == ScanState.Running }
        if (runningScan != null) return runningScan
        mutableState.value = ScanState.Running
        scope.launch {
            val finished = if (isTest) runTest() else runAndSave()
            mutableState.value = finished
            // Last, because sending can be slow or fail, and the result must not wait for it.
            attempt { sendAlerts(finished.result) }
        }.also { latestScan = it }
    }

    private fun runTest(): ScanState.Finished {
        val startedAt = currentTimeInMillis()
        val (result, _) = runScan(isTest = true)
        return ScanState.Finished(result.finishedNow(startedAt).copy(isTest = true))
    }

    private fun runAndSave(): ScanState.Finished {
        val startedAt = currentTimeInMillis()
        val (rawResult, reading) = runScan(isTest = false)
        val result = rawResult.finishedNow(startedAt)
        val isSaved = attempt {
            // Only a complete list may be compared: a missing app would look removed.
            if (reading != null && result.status == ScanStatus.COMPLETE) {
                // The result's own time, so that the screen can tell which scan set the starting point.
                updateHistory { record(reading, checkNotNull(result.finishedAt)) }
            }
            // Last, so that a kept result always means its app list was compared too.
            resultStore.save(result)
        } != null
        return ScanState.Finished(result, isSaved)
    }

    // Locked, so that a slower, older update cannot replace a newer one on screen.
    private fun updateHistory(update: AppHistoryStore.() -> AppHistory) = synchronized(mutableHistory) {
        mutableHistory.value = historyStore.update()
    }

    private fun runScan(isTest: Boolean): Pair<ScanResult, InventoryReading?> {
        val database = attempt(loadDatabase) ?: return ScanResult(problem = ScanProblem.DATABASE_UNUSABLE) to null
        val reading = attempt(readInventory) ?: return ScanResult(problem = ScanProblem.INVENTORY_UNREADABLE) to null
        val usedDatabase = if (isTest) database.withTestIndicator(reading.ownPackageName) else database
        return ScanEngine.scan(reading, usedDatabase) to reading
    }

    private fun ScanResult.finishedNow(startedAt: Long) =
        copy(durationInMillis = currentTimeInMillis() - startedAt, finishedAt = now())

    private inline fun <T : Any> attempt(step: () -> T): T? = try {
        step()
    } catch (e: Exception) {
        recordError(e)
        null
    }
}
