package app.tvguard.scan

import app.tvguard.device.InstalledPackage
import app.tvguard.device.InventoryReading
import app.tvguard.threatdb.Confidence
import app.tvguard.threatdb.Indicator
import app.tvguard.threatdb.ThreatDatabase
import org.junit.Assert.assertEquals
import org.junit.Test

class ScanEngineTest {
    private val database = ThreatDatabase(
        version = 3,
        indicatorsByPackageName = listOf(
            indicator("org.example.bad", Confidence.HIGH),
            indicator("org.example.shared", Confidence.REVIEW),
        ).associateBy { it.packageName },
    )

    @Test
    fun `no match in a full list is the only clean verdict`() {
        val result = ScanEngine.scan(reading("org.example.fine"), database)

        assertEquals(Verdict.NO_KNOWN_THREATS, result.verdict)
        assertEquals(ScanStatus.COMPLETE, result.status)
        assertEquals(2, result.inspectedPackageCount)
        assertEquals(3, result.databaseVersion)
    }

    @Test
    fun `reports a known package with its evidence`() {
        val result = ScanEngine.scan(reading("org.example.bad"), database)

        assertEquals(Verdict.SUSPICIOUS, result.verdict)
        assertEquals("org.example.bad", result.findings.single().installedPackage.name)
        assertEquals("id org.example.bad", result.findings.single().indicator.id)
    }

    @Test
    fun `similar names do not match`() {
        val lookalikes = arrayOf("org.example.bad2", "org.example", "org.example.bad.plugin", "ORG.example.bad")

        assertEquals(Verdict.NO_KNOWN_THREATS, ScanEngine.scan(reading(*lookalikes), database).verdict)
    }

    @Test
    fun `a shared name alone needs review`() {
        assertEquals(Verdict.NEEDS_REVIEW, ScanEngine.scan(reading("org.example.shared"), database).verdict)
    }

    @Test
    fun `high confidence comes first and decides the verdict`() {
        val result = ScanEngine.scan(reading("org.example.shared", "org.example.bad"), database)

        assertEquals(Verdict.SUSPICIOUS, result.verdict)
        assertEquals(listOf("org.example.bad", "org.example.shared"), result.findings.map { it.installedPackage.name })
    }

    @Test
    fun `an empty list is never clean`() {
        val result = ScanEngine.scan(InventoryReading(emptyList(), OWN_PACKAGE, isFiltered = false), database)

        assertEquals(Verdict.UNAVAILABLE, result.verdict)
        assertEquals(ScanProblem.INVENTORY_UNREADABLE, result.problem)
    }

    @Test
    fun `a list without this app is never clean`() {
        val packages = listOf(installed("org.example.fine"))

        assertEquals(
            Verdict.UNAVAILABLE,
            ScanEngine.scan(InventoryReading(packages, OWN_PACKAGE, isFiltered = false), database).verdict,
        )
    }

    @Test
    fun `a filtered list is incomplete, but its findings still count`() {
        val clean = reading("org.example.fine").copy(isFiltered = true)
        val infected = reading("org.example.bad").copy(isFiltered = true)

        assertEquals(Verdict.INCOMPLETE, ScanEngine.scan(clean, database).verdict)
        assertEquals(Verdict.SUSPICIOUS, ScanEngine.scan(infected, database).verdict)
        assertEquals(ScanStatus.INCOMPLETE, ScanEngine.scan(infected, database).status)
    }

    @Test
    fun `a test scan passes only when the fake threat is found`() {
        val testDatabase = database.withTestIndicator(OWN_PACKAGE)

        assertEquals(Verdict.TEST_PASSED, ScanEngine.scan(reading(), testDatabase).copy(isTest = true).verdict)
        assertEquals(Verdict.TEST_FAILED, ScanEngine.scan(reading(), database).copy(isTest = true).verdict)
    }

    @Test
    fun `a test scan never hides a real finding`() {
        val result = ScanEngine.scan(reading("org.example.bad"), database.withTestIndicator(OWN_PACKAGE))

        assertEquals(Verdict.SUSPICIOUS, result.copy(isTest = true).verdict)
    }

    private fun reading(vararg names: String) =
        InventoryReading((names.toList() + OWN_PACKAGE).map(::installed), OWN_PACKAGE, isFiltered = false)

    private fun installed(name: String) =
        InstalledPackage(name, versionName = "1.0", isSystemApp = false, versionCode = 1)

    private fun indicator(name: String, confidence: Confidence) =
        Indicator("id $name", name, listOf("Example"), confidence, note = null, sources = emptyList())

    private companion object {
        const val OWN_PACKAGE = "app.tvguard"
    }
}
