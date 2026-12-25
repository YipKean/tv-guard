package app.tvguard.coordinator

/** The update goes first, so the scan uses the newest list. A failed update does not stop the scan. */
suspend fun runDailyScan(updateCoordinator: UpdateCoordinator, scanCoordinator: ScanCoordinator) {
    updateCoordinator.startUpdate().join()
    scanCoordinator.startScan().join()
}
