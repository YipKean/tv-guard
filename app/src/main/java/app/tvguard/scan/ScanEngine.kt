package app.tvguard.scan

import app.tvguard.device.InventoryReading
import app.tvguard.threatdb.ThreatDatabase

object ScanEngine {
    fun scan(reading: InventoryReading, database: ThreatDatabase): ScanResult {
        val findings = reading.packages.mapNotNull { installedPackage ->
            database.indicatorsByPackageName[installedPackage.name]?.let { Finding(installedPackage, it) }
        }
        return ScanResult(
            findings = findings.sortedWith(compareBy({ it.indicator.confidence }, { it.installedPackage.name })),
            problem = findProblem(reading),
            inspectedPackageCount = reading.packages.size,
            databaseVersion = database.version,
        )
    }

    private fun findProblem(reading: InventoryReading): ScanProblem? = when {
        // This app is always installed, so a list without it is broken.
        reading.packages.none { it.name == reading.ownPackageName } -> ScanProblem.INVENTORY_UNREADABLE

        reading.isFiltered -> ScanProblem.INVENTORY_FILTERED

        else -> null
    }
}
