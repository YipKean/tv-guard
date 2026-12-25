package app.tvguard.ui

import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import app.tvguard.R
import app.tvguard.TestApp
import app.tvguard.coordinator.ScanState
import app.tvguard.settings.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [30, 31], qualifiers = TV)
class SettingsActivityTest {
    private val app = RuntimeEnvironment.getApplication() as TestApp
    private lateinit var screen: ActivityController<SettingsActivity>

    @Before
    fun openScreen() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        screen = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        settle()
    }

    @Test
    fun `the remote reaches every button`() {
        val buttons = listOf(R.id.language, R.id.test_scan, R.id.settings_pages)

        assertTrue(view(R.id.language).isFocused)
        buttons.zipWithNext { button, below -> assertEquals(below, view(button).focusSearch(View.FOCUS_DOWN).id) }
        buttons.forEach { assertEquals(R.id.settings_panel, view(it).focusSearch(View.FOCUS_RIGHT).id) }
        assertFalse(view(R.id.settings_panel).canScrollVertically(1))
        saveWindow("settings", screen.get().window)
    }

    @Test
    fun `the language can be changed and changed back`() {
        assertTrue(text(R.id.language_status).startsWith("Now: Same as this box"))
        choose(AppLanguage.CHINESE, "settings-language")

        assertEquals("模拟威胁测试", text(R.id.test_scan))
        assertTrue(text(R.id.language_status).startsWith("当前：简体中文"))
        assertTrue(view(R.id.language).isFocused)
        assertFalse(view(R.id.settings_panel).canScrollVertically(1))
        saveWindow("settings-chinese", screen.get().window)

        choose(AppLanguage.ENGLISH, "settings-language-chinese")
        assertEquals("Test with fake threat", text(R.id.test_scan))
        assertEquals(AppLanguage.ENGLISH, app.settingsStore.language)
    }

    @Test
    fun `the fake threat test starts and leads back to the main screen`() {
        view(R.id.test_scan).performClick()

        assertTrue(screen.get().isFinishing)
        awaitTrue { (app.scanCoordinator.state.value as? ScanState.Finished)?.result?.isTest == true }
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

        val list = latestDialog().listView
        val expectedLabels = listOf(
            "Developer options\ncom.android.settings/.DevelopmentPage",
            "Settings\ncom.android.tv.settings/.MainSettings",
        )
        assertEquals(expectedLabels, (0 until list.count).map(list::getItemAtPosition))

        list.onWindowFocusChanged(true)
        list.requestFocus()
        list.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(1, list.selectedItemPosition)
        saveWindow("settings-pages", checkNotNull(latestDialog().window))

        shadowOf(list).performItemClick(0)
        settle()
        val opened = shadowOf(screen.get()).nextStartedActivity
        assertEquals(ComponentName("com.android.settings", "com.android.settings.DevelopmentPage"), opened.component)
        assertEquals(developerPage, opened.action)
    }

    @Test
    fun `says so when the box has no settings pages to open`() {
        view(R.id.settings_pages).performClick()
        settle()

        val message = latestDialog().findViewById<TextView>(android.R.id.message)
        assertEquals("Android reports no settings pages that TV Guard may open.", message.text)
    }

    private fun choose(language: AppLanguage, pictureName: String) {
        view(R.id.language).requestFocus()
        view(R.id.language).performClick()
        settle()
        val list = latestDialog().listView
        list.onWindowFocusChanged(true)
        list.requestFocus()
        saveWindow(pictureName, checkNotNull(latestDialog().window))
        shadowOf(list).performItemClick(language.ordinal)
        settle()
        assertFalse(latestDialog().isShowing)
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
        val packageManager = shadowOf(screen.get().packageManager)
        packageManager.addOrUpdateActivity(info)
        packageManager.addIntentFilterForActivity(ComponentName(app, app + page), IntentFilter(action))
    }

    // Read each time, because a change of language replaces the screen.
    private fun view(id: Int): View = screen.get().findViewById(id)

    private fun text(id: Int): String = (view(id) as TextView).text.toString()
}
