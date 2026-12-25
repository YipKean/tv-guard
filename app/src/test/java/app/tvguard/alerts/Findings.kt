package app.tvguard.alerts

import app.tvguard.device.InstalledPackage
import app.tvguard.scan.Finding
import app.tvguard.scan.ScanProblem
import app.tvguard.scan.ScanResult
import app.tvguard.threatdb.Confidence
import app.tvguard.threatdb.Indicator
import app.tvguard.threatdb.Source

/** Made-up scan results for the alert tests. */
fun finding(
    name: String,
    confidence: Confidence = Confidence.HIGH,
    families: List<String> = listOf("Example"),
    appVersion: String = "1.0",
) = Finding(
    InstalledPackage(name, appVersion, isSystemApp = true, versionCode = 1),
    Indicator(
        id = "id-of-$name",
        packageName = name,
        families = families,
        confidence = confidence,
        note = null,
        sources = listOf(Source("example", "Example report", "https://example.com/report")),
    ),
)

fun scanThatFound(vararg findings: Finding, databaseVersion: Int = 1, problem: ScanProblem? = null) = ScanResult(
    findings = findings.toList(),
    problem = problem,
    inspectedPackageCount = 90,
    databaseVersion = databaseVersion,
)
