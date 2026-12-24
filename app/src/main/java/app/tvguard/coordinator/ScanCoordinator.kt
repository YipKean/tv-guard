package app.tvguard.coordinator

import app.tvguard.device.InventoryReading
import app.tvguard.scan.ScanEngine
import app.tvguard.scan.ScanProblem
import app.tvguard.scan.ScanResult
import app.tvguard.threatdb.ThreatDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch

sealed interface ScanState {
    data object NotScanned : ScanState

    data object Running : ScanState

    data class Finished(val result: ScanResult) : ScanState
}

class ScanCoordinator(
    private val loadDatabase: () -> ThreatDatabase,
    private val readInventory: () -> InventoryReading,
    private val recordError: (Exception) -> Unit,
    private val currentTimeInMillis: () -> Long,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow<ScanState>(ScanState.NotScanned)
    val state: StateFlow<ScanState> = mutableState.asStateFlow()

    fun startScan() = start(isTest = false)

    /** Scans with a harmless extra entry that matches this app, to prove that a match is reported. */
    fun startTestScan() = start(isTest = true)

    private fun start(isTest: Boolean) {
        if (mutableState.getAndUpdate { ScanState.Running } == ScanState.Running) return
        scope.launch {
            val startedAt = currentTimeInMillis()
            val result = runScan(isTest)
            mutableState.value = ScanState.Finished(
                result.copy(isTest = isTest, durationInMillis = currentTimeInMillis() - startedAt),
            )
        }
    }

    private fun runScan(isTest: Boolean): ScanResult {
        val database = attempt(loadDatabase) ?: return ScanResult(problem = ScanProblem.DATABASE_UNUSABLE)
        val reading = attempt(readInventory) ?: return ScanResult(problem = ScanProblem.INVENTORY_UNREADABLE)
        return ScanEngine.scan(reading, if (isTest) database.withTestIndicator(reading.ownPackageName) else database)
    }

    private fun <T : Any> attempt(step: () -> T): T? = try {
        step()
    } catch (e: Exception) {
        recordError(e)
        null
    }
}
