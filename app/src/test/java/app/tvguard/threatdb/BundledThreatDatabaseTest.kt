package app.tvguard.threatdb

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class BundledThreatDatabaseTest {
    private val indicators =
        ThreatDatabaseParser.parse(File("src/main/assets/threat-db.json").readText()).indicatorsByPackageName

    @Test
    fun `has the reviewed names with the reviewed confidence`() {
        val expected = mapOf(
            "x.cpe" to Confidence.HIGH,
            "com.oemservice" to Confidence.HIGH,
            "com.abc.nexus" to Confidence.HIGH,
            "com.vs.grass" to Confidence.HIGH,
            "com.android.system.ntp" to Confidence.HIGH,
            "com.android.sso.auth.handler" to Confidence.HIGH,
            "com.ota.service" to Confidence.REVIEW,
            "com.newtv.cboxtv" to Confidence.REVIEW,
            "com.google.android.gms.stable" to Confidence.HIGH,
            "com.goog1e.apps" to Confidence.HIGH,
            "com.google.android.services" to Confidence.REVIEW,
            "com.adups.fota" to Confidence.REVIEW,
            "com.ftest" to Confidence.REVIEW,
            "com.www.intallapp" to Confidence.REVIEW,
            "com.android.systemsafe" to Confidence.HIGH,
            "com.shzhtxcz.txbox" to Confidence.REVIEW,
        )

        assertEquals(expected, indicators.mapValues { it.value.confidence })
    }

    @Test
    fun `does not list real Google packages`() {
        val realPackages = setOf("com.google.android.gms", "com.google.android.gsf", "com.android.vending")

        assertEquals(emptySet<String>(), indicators.keys intersect realPackages)
    }
}
