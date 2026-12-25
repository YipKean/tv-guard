package app.tvguard.ui

import android.view.View
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import app.tvguard.R
import app.tvguard.TestApp
import kotlinx.coroutines.runBlocking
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
class AlertSetupActivityTest {
    private val app = RuntimeEnvironment.getApplication() as TestApp

    @Before
    fun useRemote() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)

    @Test
    fun `leads to the screen of each service`() {
        val screen = open()
        assertTrue(screen.view(R.id.discord_alerts).isFocused)
        assertEquals(R.id.telegram_alerts, screen.view(R.id.discord_alerts).focusSearch(View.FOCUS_DOWN).id)
        saveWindow("alert-setup", screen.get().window)

        val titles = mapOf(R.id.discord_alerts to "Discord alerts", R.id.telegram_alerts to "Telegram alerts")
        titles.forEach { (button, title) ->
            screen.view(button).performClick()
            val intent = shadowOf(screen.get()).nextStartedActivity
            val alertsScreen = Robolectric.buildActivity(AlertsActivity::class.java, intent).create().get()
            assertEquals(title, alertsScreen.findViewById<TextView>(R.id.alerts_title).text)
        }
    }

    @Test
    fun `says which service is set up, also after coming back`() {
        val screen = open()
        awaitOnScreen { screen.text(R.id.channel_status) == "Discord: not set up\nTelegram: not set up" }

        screen.pause().stop()
        app.telegramAlerts.saveTyped(listOf("123456:made-up", "987654321"))
        awaitTrue { runBlocking { app.telegramAlerts.isSetUp() } }
        screen.restart().start().resume()
        awaitOnScreen { screen.text(R.id.channel_status) == "Discord: not set up\nTelegram: set up" }
    }

    @Test
    fun `says that alerts need the daily scan`() {
        assertEquals(View.GONE, open().view(R.id.daily_scan_off).visibility)

        app.settingsStore.isDailyScanOn = false
        val screen = open()
        assertEquals(View.VISIBLE, screen.view(R.id.daily_scan_off).visibility)
        assertFalse(screen.view(R.id.alert_setup_panel).canScrollVertically(1))
        saveWindow("alert-setup-daily-off", screen.get().window)
    }

    @Test
    fun `whoever saw this screen is not reminded soon`() {
        assertTrue(runBlocking { app.alertReminder.isDue() })
        open()

        assertFalse(runBlocking { app.alertReminder.isDue() })
    }

    private fun open(): ActivityController<AlertSetupActivity> =
        Robolectric.buildActivity(AlertSetupActivity::class.java).setup().also { settle() }

    private fun ActivityController<AlertSetupActivity>.view(id: Int): View = get().findViewById(id)

    private fun ActivityController<AlertSetupActivity>.text(id: Int) = (view(id) as TextView).text.toString()
}
