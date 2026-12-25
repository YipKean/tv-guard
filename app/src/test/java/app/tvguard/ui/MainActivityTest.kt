package app.tvguard.ui

import android.Manifest
import android.app.AlertDialog
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import app.tvguard.R
import app.tvguard.TestApp
import app.tvguard.coordinator.DailyScanWorker
import app.tvguard.coordinator.ScanState
import app.tvguard.coordinator.UpdateStatus
import app.tvguard.settings.AppLanguage
import app.tvguard.threatdb.TestList
import app.tvguard.threatdb.ThreatDatabaseParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Runs the real screen on a simulated TV with Android 11 and 12. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [30, 31], qualifiers = TV)
class MainActivityTest {
    private val app = RuntimeEnvironment.getApplication() as TestApp
    private lateinit var controller: ActivityController<MainActivity>
    private val activity get() = controller.get()
    private val bundledListText = ThreatDatabaseParser.parse(File("src/main/assets/threat-db.json").readText())
        .let { "Version ${it.version}, with ${it.indicatorsByPackageName.size} app names" }

    @Before
    fun openScreen() {
        // A box with a remote, where Android grants the permission at install. Robolectric defaults to neither.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        shadowOf(app).grantPermissions(Manifest.permission.QUERY_ALL_PACKAGES)
        // The daily scan does nothing here, so that it cannot disturb the scan a test starts.
        val workSettings = Configuration.Builder().setWorkerFactory(DailyScanWorker.factory {}).build()
        WorkManagerTestInitHelper.initializeTestWorkManager(app, workSettings)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        settle()
    }

    @After
    fun closeTestWorkManager() = WorkManagerTestInitHelper.closeWorkDatabase()

    @Test
    fun `opens with Scan now focused and claims nothing`() {
        assertTrue(view(R.id.scan_now).isFocused)
        assertEquals("Not scanned yet", text(R.id.status_heading))
        savePicture("not-scanned")
    }

    @Test
    fun `the remote reaches every control`() {
        listOf(R.id.mark_seen, R.id.last_error).forEach { view(it).visibility = View.VISIBLE }
        settle()
        val buttons = listOf(
            R.id.scan_now,
            R.id.mark_seen,
            R.id.daily_scan,
            R.id.set_up_alerts,
            R.id.settings,
            R.id.last_error,
            R.id.about,
        )

        buttons.zipWithNext { button, below -> assertEquals(below, view(button).focusSearch(View.FOCUS_DOWN).id) }
        buttons.forEach { assertEquals(R.id.result_panel, view(it).focusSearch(View.FOCUS_RIGHT).id) }
        assertTrue(view(R.id.result_panel).focusSearch(View.FOCUS_LEFT).id in buttons)
        buttons.forEach { id ->
            view(id).requestFocus()
            settle()
            val visiblePart = Rect().also { view(id).getLocalVisibleRect(it) }
            assertEquals("the focused button is cut off", view(id).height, visiblePart.height())
        }
        savePicture("all-buttons")
    }

    @Test
    fun `opens the alert setup and the settings`() {
        val screens = mapOf(
            R.id.set_up_alerts to AlertSetupActivity::class.java,
            R.id.settings to SettingsActivity::class.java,
        )
        screens.forEach { (button, screen) ->
            view(button).performClick()
            assertEquals(screen.name, shadowOf(activity).nextStartedActivity.component?.className)
        }
    }

    @Test
    fun `recommends alerts when it opens over an earlier result, and not again soon`() {
        press(R.id.scan_now)
        assertNull("over a new result", ShadowDialog.getLatestDialog())

        reopen()
        awaitOnScreen { ShadowDialog.getLatestDialog() != null }
        val dialog = latestDialog()
        assertTrue("We recommend" in dialog.findViewById<TextView>(android.R.id.message).text)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
        savePicture("reminder", checkNotNull(dialog.window))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        settle()
        assertFalse(dialog.isShowing)
        val opened = shadowOf(activity).nextStartedActivity.component?.className
        assertEquals(AlertSetupActivity::class.java.name, opened)

        ShadowDialog.reset()
        assertNoReminder()
    }

    @Test
    fun `does not recommend alerts over a finding, or to an owner who has them`() {
        install("com.ota.service", isSystemApp = true)
        press(R.id.scan_now)
        assertNoReminder()

        shadowOf(app.packageManager).deletePackage("com.ota.service")
        press(R.id.scan_now)
        app.telegramAlerts.saveTyped(listOf("123456:made-up", "987654321"))
        awaitTrue { app.telegramAlerts.state.value.isSetUp == true }
        assertNoReminder()
    }

    @Test
    fun `a language chosen on another screen is used when this one comes back`() {
        press(R.id.scan_now)
        assertEquals("No known threats found", text(R.id.status_heading))
        app.settingsStore.language = AppLanguage.CHINESE
        app.alertReminder.postpone()

        reopen()
        assertEquals("未发现已知威胁", text(R.id.status_heading))
        assertTrue("扫描时间：20\\d\\d年".toRegex() in text(R.id.scan_facts))
        assertTrue(view(R.id.set_up_alerts).focusSearch(View.FOCUS_DOWN).id == R.id.settings)
        savePicture("chinese-no-known-threats")

        install("x.cpe", isSystemApp = true)
        press(R.id.scan_now)
        savePicture("chinese-known-malware")
        val aboutScreen = Robolectric.buildActivity(AboutActivity::class.java).setup().get()
        savePicture("chinese-about", aboutScreen.window)
    }

    @Test
    @Config(sdk = [30], qualifiers = "zh-rCN-$TV")
    fun `a box in Chinese starts in Chinese`() {
        assertEquals("还没有扫描", text(R.id.status_heading))
        savePicture("chinese-not-scanned")
    }

    @Test
    fun `the About page opens, scrolls to its end, and links to the public repository`() {
        view(R.id.about).performClick()
        assertEquals(AboutActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)

        val aboutScreen = Robolectric.buildActivity(AboutActivity::class.java).setup().get()
        savePicture("about", aboutScreen.window)
        val page = aboutScreen.findViewById<ViewGroup>(R.id.about_text)
        assertTrue(page.isFocused)
        repeat(5) {
            page.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            settle()
        }

        assertFalse("text is left below", page.canScrollVertically(1))
        assertTrue(app.getString(R.string.about_source).endsWith("https://github.com/YipKean/tv-guard"))
        savePicture("about-end", aboutScreen.window)
    }

    @Test
    fun `the down arrow scrolls a long result`() {
        listOf("x.cpe", "com.abc.nexus", "com.vs.grass").forEach { install(it, isSystemApp = true) }
        press(R.id.scan_now)
        val panel = view(R.id.result_panel).apply { requestFocus() }

        repeat(3) {
            panel.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
            settle()
        }

        assertTrue("scrolled to ${panel.scrollY}", panel.scrollY > 0)
        savePicture("result-panel-scrolled")
    }

    @Test
    fun `a crash can be read on the box and cleared`() {
        assertEquals(View.GONE, view(R.id.last_error).visibility)
        val crashHandler = checkNotNull(Thread.getDefaultUncaughtExceptionHandler())
        crashHandler.uncaughtException(Thread.currentThread(), IllegalStateException("example crash"))
        press(R.id.scan_now)
        assertEquals(View.VISIBLE, view(R.id.last_error).visibility)
        savePicture("last-error-button")

        val errorScreen = Robolectric.buildActivity(LastErrorActivity::class.java).setup().get()
        assertTrue("example crash" in errorScreen.findViewById<TextView>(R.id.error_text).text)
        savePicture("last-error", errorScreen.window)
        errorScreen.findViewById<View>(R.id.clear_error).performClick()
        assertTrue(errorScreen.isFinishing)
        assertNull(app.lastErrorStore.read())
    }

    @Test
    fun `an ordinary box shows no known threats`() {
        install("com.google.android.gms", isSystemApp = true)
        press(R.id.scan_now)

        assertEquals("No known threats found", text(R.id.status_heading))
        assertTrue(hasTick())
        assertEquals(0, findings().childCount)
        savePicture("no-known-threats")
    }

    @Test
    fun `a box that hides apps from us is never called clean`() {
        shadowOf(app).denyPermissions(Manifest.permission.QUERY_ALL_PACKAGES)
        press(R.id.scan_now)

        assertEquals("No matches, but the scan is incomplete", text(R.id.status_heading))
        assertFalse(hasTick())
        savePicture("incomplete")
    }

    @Test
    fun `an infected box shows the finding and its report`() {
        install("x.cpe", isSystemApp = true)
        install("com.newtv.cboxtv", isSystemApp = false)
        press(R.id.scan_now)

        assertEquals("Known malware name found", text(R.id.status_heading))
        assertEquals(2, findings().childCount)
        val firstCard = findings().getChildAt(0)
        assertEquals("x.cpe", firstCard.findViewById<TextView>(R.id.finding_package).text)
        assertTrue("cloud.google.com" in firstCard.findViewById<TextView>(R.id.finding_evidence).text)
        assertFalse(hasTick())
        savePicture("known-malware")
    }

    @Test
    fun `a shared name asks for review`() {
        install("com.ota.service", isSystemApp = true)
        press(R.id.scan_now)

        assertEquals("An app needs review", text(R.id.status_heading))
        savePicture("needs-review")
    }

    @Test
    fun `the fake threat test passes and the next scan is real`() {
        press(R.id.scan_now)
        runTestScan()
        assertEquals("Test passed: fake threat found", text(R.id.status_heading))
        assertFalse(hasTick())
        savePicture("test-passed")

        press(R.id.scan_now)
        assertEquals("No known threats found", text(R.id.status_heading))
    }

    @Test
    fun `an infected box alerts once, and the fake threat alert says it is a test`() {
        app.discordAlerts.saveTyped(listOf("https://discord.com/api/webhooks/1/made-up-token"))
        awaitTrue { app.discordAlerts.state.value.isSetUp == true }
        install("x.cpe", isSystemApp = true)
        install("com.example.private", isSystemApp = false)

        repeat(2) { runBlocking { app.scanCoordinator.startScan().join() } }
        val alert = app.sentAlerts.single().text
        assertTrue("x.cpe" in alert)
        assertFalse("com.example.private" in alert)

        shadowOf(app.packageManager).deletePackage("x.cpe")
        runBlocking { app.scanCoordinator.startTestScan().join() }
        assertEquals("TV Guard test: fake threat found", app.sentAlerts.last().text.lines().first())
        assertEquals(2, app.sentAlerts.size)
    }

    @Test
    fun `shows that the list could not be checked while offline`() {
        checkList()

        val lines = text(R.id.list_status).lines()
        assertEquals(bundledListText, lines[0])
        assertEquals("Could not check for a newer version. Scans still work with this one.", lines[1])
        assertEquals("Last successful check: never", lines[2])
        assertEquals(View.GONE, view(R.id.last_error).visibility)
    }

    @Test
    fun `a downloaded list is used by the next scan`() {
        install("com.example.new", isSystemApp = false)
        press(R.id.scan_now)
        assertEquals("No known threats found", text(R.id.status_heading))

        checkList { TestList.signed(TestList.json(version = 1000, "com.example.new")) }
        assertEquals("Version 1000, with 1 app name", text(R.id.list_status).lines()[0])
        assertTrue("A newer version was just downloaded" in text(R.id.list_status))
        savePicture("list-updated")

        press(R.id.scan_now)
        assertEquals("Known malware name found", text(R.id.status_heading))
        assertTrue("Malware list version 1000" in text(R.id.scan_facts))
    }

    @Test
    fun `a forged list is refused and can be read on the box`() {
        checkList { TestList.signed(TestList.json(version = 1000), TestList.newKeys()) }

        assertEquals(bundledListText, text(R.id.list_status).lines()[0])
        assertTrue("kept this one" in text(R.id.list_status))
        assertEquals(View.VISIBLE, view(R.id.last_error).visibility)
        savePicture("list-rejected")
    }

    @Test
    fun `lists app changes until they are marked as seen`() {
        install("com.example.old", isSystemApp = false)
        install("com.example.updated", isSystemApp = true)
        press(R.id.scan_now)
        assertTrue("This scan set the starting point" in text(R.id.app_changes))
        press(R.id.scan_now)
        assertTrue("No new changes" in text(R.id.app_changes))
        assertEquals(View.GONE, view(R.id.mark_seen).visibility)

        shadowOf(app.packageManager).deletePackage("com.example.old")
        install("com.example.updated", isSystemApp = true, version = "2.0")
        install("com.example.new", isSystemApp = false)
        press(R.id.scan_now)
        assertEquals("No known threats found", text(R.id.status_heading))
        assertTrue("New: 1. Updated: 1. Removed: 1." in text(R.id.app_changes))
        assertTrue("New app: com.example.new\nVersion 1.0" in text(R.id.app_changes))
        assertTrue("Updated: com.example.updated\nVersion 2.0, before 1.0" in text(R.id.app_changes))
        assertTrue("Removed: com.example.old\nIt was version 1.0" in text(R.id.app_changes))
        savePicture("app-changes")

        view(R.id.mark_seen).requestFocus()
        view(R.id.mark_seen).performClick()
        awaitOnScreen { "No new changes" in text(R.id.app_changes) }
        assertEquals(View.GONE, view(R.id.mark_seen).visibility)
        assertTrue(view(R.id.scan_now).isFocused)
    }

    @Test
    fun `does not claim there are no changes after an incomplete scan`() {
        press(R.id.scan_now)
        shadowOf(app).denyPermissions(Manifest.permission.QUERY_ALL_PACKAGES)
        press(R.id.scan_now)

        assertTrue("The last scan was not complete" in text(R.id.app_changes))
        assertTrue("No new changes" !in text(R.id.app_changes))
        savePicture("changes-not-compared")
    }

    @Test
    fun `says when a scan could not be saved, and does not claim there are no changes`() {
        press(R.id.scan_now)
        // A folder where the temporary file goes makes the write fail, as full storage would.
        File(app.filesDir, "app-history.json.new").mkdirs()
        install("com.example.new", isSystemApp = false)
        press(R.id.scan_now)

        assertTrue("This result could not be saved" in text(R.id.scan_facts))
        assertTrue("changes may be missing" in text(R.id.app_changes))
        assertTrue("No new changes" !in text(R.id.app_changes))
        assertEquals(View.VISIBLE, view(R.id.last_error).visibility)
        savePicture("not-saved")
    }

    @Test
    fun `a test scan does not claim there are no changes`() {
        press(R.id.scan_now)
        runTestScan()

        assertTrue("No new changes" !in text(R.id.app_changes))
    }

    @Test
    fun `the daily scan can be switched off and on`() {
        assertEquals("Daily scan: on", text(R.id.daily_scan))
        assertEquals(1, dailyScansPlanned())

        view(R.id.daily_scan).performClick()
        assertEquals("Daily scan: off", text(R.id.daily_scan))
        assertEquals("Off. TV Guard scans only when you press Scan now.", text(R.id.daily_scan_status))
        assertEquals(0, dailyScansPlanned())

        view(R.id.daily_scan).performClick()
        assertEquals(1, dailyScansPlanned())
    }

    @Test
    fun `asks for no permission beyond the ones in Architecture`() {
        val flags = PackageManager.GET_PERMISSIONS
        val requested = app.packageManager.getPackageInfo(app.packageName, flags).requestedPermissions

        val expected = setOf(
            "android.permission.QUERY_ALL_PACKAGES",
            "android.permission.INTERNET",
            // The rest come with WorkManager, which runs the daily scan.
            "android.permission.WAKE_LOCK",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
        )
        assertEquals(expected, requested.orEmpty().toSet())
    }

    private fun install(name: String, isSystemApp: Boolean, version: String = "1.0") {
        val packageInfo = PackageInfo().apply {
            packageName = name
            versionName = version
            applicationInfo = ApplicationInfo().apply {
                packageName = name
                flags = if (isSystemApp) ApplicationInfo.FLAG_SYSTEM else 0
            }
        }
        shadowOf(app.packageManager).installPackage(packageInfo)
    }

    /** Leaves the screen and comes back, as with the remote's Home button. */
    private fun reopen() {
        controller.pause().stop().restart().start().resume()
        settle()
    }

    private fun assertNoReminder() {
        reopen()
        // The check reads files in the background.
        repeat(20) {
            Thread.sleep(10)
            settle()
        }
        assertNull(ShadowDialog.getLatestDialog())
    }

    /** The settings screen has the button for this. */
    private fun runTestScan() {
        runBlocking { app.scanCoordinator.startTestScan().join() }
        settle()
    }

    private fun hasTick() = view(R.id.status_heading).let {
        it as TextView
    }.compoundDrawablesRelative.any { it != null }

    private fun press(buttonId: Int) {
        view(buttonId).performClick()
        awaitTrue { app.scanCoordinator.state.value is ScanState.Finished }
    }

    private fun dailyScansPlanned(): Int =
        WorkManager.getInstance(app).getWorkInfosByTag(DailyScanWorker::class.java.name)
            .get().count { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }

    private fun checkList(download: () -> ByteArray = app.download) {
        app.download = download
        awaitListCheck()
        app.updateCoordinator.startUpdate()
        awaitListCheck()
    }

    private fun awaitListCheck() {
        val deadline = System.currentTimeMillis() + 5_000
        do {
            Thread.sleep(50)
        } while (app.updateCoordinator.state.value.status == UpdateStatus.CHECKING &&
            System.currentTimeMillis() < deadline
        )
        settle()
    }

    private fun view(id: Int): View = activity.findViewById(id)

    private fun text(id: Int): String = activity.findViewById<TextView>(id).text.toString()

    private fun findings(): ViewGroup = activity.findViewById(R.id.findings)

    private fun savePicture(name: String, window: Window = activity.window) = saveWindow(name, window)
}
