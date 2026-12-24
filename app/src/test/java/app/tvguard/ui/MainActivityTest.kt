package app.tvguard.ui

import android.Manifest
import android.app.AlertDialog
import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import app.tvguard.R
import app.tvguard.TestApp
import app.tvguard.coordinator.ScanState
import app.tvguard.coordinator.UpdateStatus
import app.tvguard.threatdb.TestList
import app.tvguard.threatdb.ThreatDatabaseParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Runs the real screen on a simulated 1080p TV with Android 11 and 12. Pictures go to app/build/screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [30, 31], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class MainActivityTest {
    private val app = RuntimeEnvironment.getApplication() as TestApp
    private lateinit var activity: MainActivity
    private val bundledListText = ThreatDatabaseParser.parse(File("src/main/assets/threat-db.json").readText())
        .let { "Version ${it.version}, with ${it.indicatorsByPackageName.size} app names" }

    @Before
    fun openScreen() {
        // A box with a remote, where Android grants the permission at install. Robolectric defaults to neither.
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        shadowOf(app).grantPermissions(Manifest.permission.QUERY_ALL_PACKAGES)
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
    }

    @Test
    fun `opens with Scan now focused and claims nothing`() {
        assertTrue(view(R.id.scan_now).isFocused)
        assertEquals("Not scanned yet", text(R.id.status_heading))
        savePicture("not-scanned")
    }

    @Test
    fun `the remote reaches every control`() {
        val scanNow = view(R.id.scan_now)

        assertEquals(R.id.test_scan, scanNow.focusSearch(View.FOCUS_DOWN).id)
        assertEquals(R.id.settings_pages, view(R.id.test_scan).focusSearch(View.FOCUS_DOWN).id)
        assertEquals(R.id.result_panel, scanNow.focusSearch(View.FOCUS_RIGHT).id)
        assertEquals(R.id.settings_pages, view(R.id.result_panel).focusSearch(View.FOCUS_LEFT).id)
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
        assertEquals(0, findings().childCount)
        savePicture("no-known-threats")
    }

    @Test
    fun `a box that hides apps from us is never called clean`() {
        shadowOf(app).denyPermissions(Manifest.permission.QUERY_ALL_PACKAGES)
        press(R.id.scan_now)

        assertEquals("No matches, but the scan is incomplete", text(R.id.status_heading))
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
        press(R.id.test_scan)
        assertEquals("Test passed: fake threat found", text(R.id.status_heading))
        savePicture("test-passed")

        press(R.id.scan_now)
        assertEquals("No known threats found", text(R.id.status_heading))
    }

    @Test
    fun `lists the settings pages that came with the box and opens the chosen one`() {
        val developerPage = Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
        installPage("com.android.settings", ".DevelopmentPage", developerPage)
        installPage("com.android.settings", ".PrivatePage", developerPage, isExported = false)
        installPage("com.example.fake", ".DevelopmentPage", developerPage, isSystemApp = false)
        installPage("com.android.tv.settings", ".MainSettings", Settings.ACTION_SETTINGS)
        view(R.id.settings_pages).performClick()
        settle()

        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        val labels = (0 until dialog.listView.count).map { dialog.listView.getItemAtPosition(it) }
        val expectedLabels = listOf(
            "Developer options\ncom.android.settings/.DevelopmentPage",
            "Settings\ncom.android.tv.settings/.MainSettings",
        )
        assertEquals(expectedLabels, labels)

        dialog.listView.onWindowFocusChanged(true)
        dialog.listView.requestFocus()
        dialog.listView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(1, dialog.listView.selectedItemPosition)
        savePicture("settings-pages", checkNotNull(dialog.window))

        shadowOf(dialog.listView).performItemClick(0)
        settle()
        val opened = shadowOf(activity).nextStartedActivity
        assertEquals(ComponentName("com.android.settings", "com.android.settings.DevelopmentPage"), opened.component)
        assertEquals(developerPage, opened.action)
    }

    @Test
    fun `says so when the box has no settings pages to open`() {
        view(R.id.settings_pages).performClick()
        settle()

        val message = ShadowDialog.getLatestDialog().findViewById<TextView>(android.R.id.message)
        assertEquals("Android reports no settings pages that TV Guard may open.", message.text)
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
        assertTrue("Press Scan now" in text(R.id.list_status))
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
    fun `asks for no permission except seeing installed packages and downloading the list`() {
        val flags = PackageManager.GET_PERMISSIONS
        val requested = app.packageManager.getPackageInfo(app.packageName, flags).requestedPermissions

        val expected = setOf("android.permission.QUERY_ALL_PACKAGES", "android.permission.INTERNET")
        assertEquals(expected, requested.orEmpty().toSet())
    }

    private fun install(name: String, isSystemApp: Boolean) {
        val packageInfo = PackageInfo().apply {
            packageName = name
            versionName = "1.0"
            applicationInfo = ApplicationInfo().apply {
                packageName = name
                flags = if (isSystemApp) ApplicationInfo.FLAG_SYSTEM else 0
            }
        }
        shadowOf(app.packageManager).installPackage(packageInfo)
    }

    private fun installPage(
        app: String,
        page: String,
        action: String,
        isExported: Boolean = true,
        isSystemApp: Boolean = true,
    ) {
        val info = ActivityInfo().apply {
            packageName = app
            name = app + page
            exported = isExported
            applicationInfo = ApplicationInfo().apply {
                packageName = app
                flags = if (isSystemApp) ApplicationInfo.FLAG_SYSTEM else 0
            }
        }
        val packageManager = shadowOf(activity.packageManager)
        packageManager.addOrUpdateActivity(info)
        packageManager.addIntentFilterForActivity(ComponentName(app, app + page), IntentFilter(action))
    }

    private fun press(buttonId: Int) {
        view(buttonId).performClick()
        val deadline = System.currentTimeMillis() + 5_000
        while (app.scanCoordinator.state.value !is ScanState.Finished && System.currentTimeMillis() < deadline) {
            Thread.sleep(5)
        }
        settle()
    }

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

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun view(id: Int): View = activity.findViewById(id)

    private fun text(id: Int): String = activity.findViewById<TextView>(id).text.toString()

    private fun findings(): ViewGroup = activity.findViewById(R.id.findings)

    private fun savePicture(name: String, window: Window = activity.window) {
        settle()
        val screen = window.decorView
        val picture = Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888)
        screen.draw(Canvas(picture))
        val file = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
