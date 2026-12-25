package app.tvguard.alerts

import android.app.Application
import app.tvguard.device.InstalledPackage
import app.tvguard.scan.Finding
import app.tvguard.settings.AppLanguage
import app.tvguard.threatdb.Confidence
import app.tvguard.threatdb.ThreatDatabase
import app.tvguard.threatdb.ThreatDatabaseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class AlertTextTest {
    @Test
    fun `names the app, the malware, the report, and the box`() {
        val findings = listOf(finding("com.example.bad"), finding("com.example.shared", Confidence.REVIEW))

        assertEquals(
            """
            TV Guard: known malware name found
            Box: Living room TV

            com.example.bad
            Known malware name: Example
            Report: https://example.com/report

            com.example.shared
            Needs review: Example
            Report: https://example.com/report

            Disconnect the box from your network, then read the report. A factory reset may not remove malware that is part of the firmware.
            """.trimIndent(),
            textFor(findings, "Living room TV"),
        )
    }

    @Test
    fun `a shared name alone is not called malware, and a box without a name has no line for it`() {
        val text = textFor(listOf(finding("com.example.shared", Confidence.REVIEW)), boxName = "")

        assertEquals("TV Guard: an app needs review", text.lines().first())
        assertTrue("does not prove an infection" in text)
        assertTrue("Box:" !in text)
    }

    @Test
    fun `the fake threat is called a test, unless there is a real finding too`() {
        val database = ThreatDatabase(1, emptyMap()).withTestIndicator("app.tvguard")
        val fake = Finding(
            InstalledPackage("app.tvguard", "1.0", isSystemApp = false, versionCode = 1),
            database.indicatorsByPackageName.getValue("app.tvguard"),
        )

        assertEquals("TV Guard test: fake threat found", textFor(listOf(fake), "").lines().first())
        assertTrue("This is only a test." in textFor(listOf(fake), ""))
        assertEquals(
            "TV Guard: known malware name found",
            textFor(listOf(fake, finding("com.example.bad")), "").lines().first(),
        )
    }

    @Test
    fun `the longest alert the real list can cause fits in a Discord message`() {
        val list = ThreatDatabaseParser.parse(File("src/main/assets/threat-db.json").readText())
        val findings = list.indicatorsByPackageName.values.map {
            Finding(InstalledPackage(it.packageName, "1.0", isSystemApp = true, versionCode = 1), it)
        }
        val longest = findings.sortedByDescending { textFor(listOf(it), "").length }.take(MAX_FINDINGS_PER_ALERT)

        AppLanguage.entries.forEach {
            val length = textFor(longest, "x".repeat(40), it).length
            assertTrue("$length characters", length <= 2_000)
        }
    }

    @Test
    fun `an alert can be in Chinese`() {
        assertEquals(
            """
            TV Guard：发现与恶意软件同名的应用
            盒子：客厅电视

            com.example.bad
            与已知恶意软件同名：Example
            报告：https://example.com/report

            请先给盒子断网，再看报告。如果恶意软件藏在固件里，恢复出厂设置也不一定能清掉。
            """.trimIndent(),
            textFor(listOf(finding("com.example.bad")), "客厅电视", AppLanguage.CHINESE),
        )
    }

    private fun textFor(findings: List<Finding>, boxName: String, language: AppLanguage = AppLanguage.ENGLISH) =
        AlertText(textsIn(language)) { boxName }.forFindings(findings)
}
