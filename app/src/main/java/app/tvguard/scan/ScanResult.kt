package app.tvguard.scan

import app.tvguard.device.InstalledPackage
import app.tvguard.threatdb.Confidence
import app.tvguard.threatdb.Indicator
import app.tvguard.threatdb.ThreatDatabase
import java.time.Instant

enum class ScanStatus { COMPLETE, INCOMPLETE, UNAVAILABLE }

enum class ScanProblem(val status: ScanStatus) {
    DATABASE_UNUSABLE(ScanStatus.UNAVAILABLE),
    INVENTORY_UNREADABLE(ScanStatus.UNAVAILABLE),
    INVENTORY_FILTERED(ScanStatus.INCOMPLETE),
}

enum class Verdict {
    SUSPICIOUS,
    NEEDS_REVIEW,
    UNAVAILABLE,
    INCOMPLETE,
    TEST_PASSED,
    TEST_FAILED,
    NO_KNOWN_THREATS,
}

data class Finding(val installedPackage: InstalledPackage, val indicator: Indicator) {
    val isFakeThreat get() = indicator.id == ThreatDatabase.TEST_INDICATOR_ID
    val isHighConfidence get() = indicator.confidence == Confidence.HIGH
}

data class ScanResult(
    val findings: List<Finding> = emptyList(),
    val problem: ScanProblem? = null,
    val inspectedPackageCount: Int = 0,
    val databaseVersion: Int? = null,
    val durationInMillis: Long = 0,
    val isTest: Boolean = false,
    val finishedAt: Instant? = null,
) {
    val status: ScanStatus get() = problem?.status ?: ScanStatus.COMPLETE

    /** The only place that decides what the owner is told. */
    val verdict: Verdict
        get() {
            val realFindings = findings.filterNot { it.isFakeThreat }
            return when {
                realFindings.any { it.isHighConfidence } -> Verdict.SUSPICIOUS
                realFindings.isNotEmpty() -> Verdict.NEEDS_REVIEW
                status == ScanStatus.UNAVAILABLE -> Verdict.UNAVAILABLE
                isTest && findings.isNotEmpty() -> Verdict.TEST_PASSED
                isTest -> Verdict.TEST_FAILED
                status == ScanStatus.INCOMPLETE -> Verdict.INCOMPLETE
                else -> Verdict.NO_KNOWN_THREATS
            }
        }
}
