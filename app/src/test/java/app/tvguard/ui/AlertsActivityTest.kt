package app.tvguard.ui

import android.app.AlertDialog
import android.graphics.drawable.BitmapDrawable
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.Window
import android.widget.ImageView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import app.tvguard.R
import app.tvguard.TestApp
import app.tvguard.alerts.PhoneBrowser
import app.tvguard.alerts.SendResult
import app.tvguard.coordinator.AlertNotice
import app.tvguard.coordinator.PhonePage
import app.tvguard.settings.AppLanguage
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.IOException

/** Runs the real alerts screen with a real phone page on this PC. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [30, 31], qualifiers = TV)
class AlertsActivityTest {
    private val app = RuntimeEnvironment.getApplication() as TestApp
    private lateinit var screen: ActivityController<AlertsActivity>
    private val alerts get() = app.discordAlerts.state.value

    @Before
    fun openScreen() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        screen = open(ChannelScreen.DISCORD)
    }

    @After
    fun closeScreen() {
        if (!screen.get().isDestroyed) screen.pause().stop().destroy()
        awaitTrue { alerts.phonePage == null && app.telegramAlerts.state.value.phonePage == null }
    }

    @Test
    fun `shows a QR code that opens the page with its code`() {
        val page = awaitPage()

        assertEquals("Set up Discord alerts", text(R.id.alerts_heading))
        assertEquals(page.address, text(R.id.page_address))
        assertEquals(page.code, text(R.id.page_code).replace(" ", ""))
        assertEquals("${page.address}/?code=${page.code}", readQrCode())
        assertTrue(view(R.id.type_values).isFocused)
        assertEquals(View.GONE, view(R.id.send_test).visibility)
        savePicture("alerts-setup")
    }

    @Test
    fun `the longest address fits on one line, and the whole page without scrolling`() {
        awaitPage()
        (view(R.id.page_address) as TextView).text = "http://192.168.100.200:65535"
        settle()

        assertEquals(1, (view(R.id.page_address) as TextView).lineCount)
        assertFalse(view(R.id.alerts_panel).canScrollVertically(1))
    }

    @Test
    fun `after the phone sends a webhook, a test alert can be sent`() {
        val page = awaitPage()
        PhoneBrowser.send(page.address, page.code, WEBHOOK)
        awaitTrue { alerts.notice == AlertNotice.SAVED }

        assertEquals("Discord is set up", text(R.id.alerts_heading))
        assertEquals(View.GONE, view(R.id.phone_page).visibility)
        assertTrue(view(R.id.send_test).isFocused)
        savePicture("alerts-saved")

        view(R.id.send_test).performClick()
        awaitTrue { alerts.notice == AlertNotice.SENT }
        assertEquals("Discord accepted the alert. Look for it there.", text(R.id.alerts_notice))
        assertEquals(WEBHOOK, app.sentAlerts.single().secret)
        savePicture("alerts-test-sent")
    }

    @Test
    fun `the remote reaches every button`() {
        setUp()
        val buttons = listOf(R.id.send_test, R.id.box_name, R.id.new_code, R.id.remove_channel)

        buttons.zipWithNext { button, below -> assertEquals(below, view(button).focusSearch(View.FOCUS_DOWN).id) }
        buttons.forEach { assertEquals(R.id.alerts_panel, view(it).focusSearch(View.FOCUS_RIGHT).id) }
        assertEquals("Set up again", text(R.id.new_code))
    }

    @Test
    fun `Discord can be set up again and removed`() {
        setUp()
        view(R.id.new_code).performClick()
        awaitPage()
        assertEquals("Set up Discord again", text(R.id.alerts_heading))
        assertFalse(view(R.id.alerts_panel).canScrollVertically(1))
        savePicture("alerts-replace")

        view(R.id.remove_channel).performClick()
        awaitTrue { alerts.notice == AlertNotice.REMOVED }
        assertEquals("Set up Discord alerts", text(R.id.alerts_heading))
        assertEquals("Show a new code", text(R.id.new_code))
        assertTrue(view(R.id.new_code).isFocused)
        savePicture("alerts-removed")
    }

    @Test
    fun `the webhook can be typed, and a mistake keeps the text`() {
        awaitPage()
        view(R.id.type_values).performClick()
        settle()
        val dialog = latestDialog()
        val field = dialog.findViewById<TextView>(R.id.webhook_field)
        savePicture("alerts-type", checkNotNull(dialog.window))

        field.text = "https://discord.com/api/webhooks/1"
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        settle()
        assertTrue(dialog.isShowing)
        assertTrue("not a Discord" in dialog.findViewById<TextView>(android.R.id.message).text)
        assertTrue("the typed text is not hidden", field.transformationMethod is PasswordTransformationMethod)
        assertEquals(app.getColor(R.color.text_primary), field.currentTextColor)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus()
        savePicture("alerts-type-wrong", checkNotNull(dialog.window))

        field.text = WEBHOOK
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        awaitTrue { alerts.notice == AlertNotice.SAVED }
        assertFalse(dialog.isShowing)
    }

    @Test
    fun `the box can be given a name`() {
        setUp()
        assertTrue("no name" in text(R.id.alerts_message))

        view(R.id.box_name).performClick()
        settle()
        val dialog = latestDialog()
        dialog.findViewById<TextView>(R.id.box_name_field).text = "Living room TV"
        savePicture("alerts-name", checkNotNull(dialog.window))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        settle()

        assertEquals("Living room TV", app.settingsStore.boxName)
        assertTrue("Alerts call this box: Living room TV" in text(R.id.alerts_message))
        view(R.id.send_test).performClick()
        awaitTrue { alerts.notice == AlertNotice.SENT }
        assertTrue("Box: Living room TV" in app.sentAlerts.single().text)
    }

    @Test
    fun `an alert that is waiting is shown, and can be sent again`() {
        app.answerToAlerts = SendResult.REFUSED
        runBlocking { app.scanCoordinator.startTestScan().join() }
        setUp()
        awaitTrue { app.sentAlerts.size == 1 && alerts.counts.waiting == 1 }
        assertTrue("1 match could not be reported" in text(R.id.alerts_message))
        assertFalse(view(R.id.alerts_panel).canScrollVertically(1))
        savePicture("alerts-waiting")

        app.answerToAlerts = SendResult.SENT
        view(R.id.send_again).performClick()
        awaitTrue { alerts.notice == AlertNotice.SENT }
        assertFalse("could not be reported" in text(R.id.alerts_message))
        assertTrue("fake threat found" in app.sentAlerts.last().text)
    }

    @Test
    fun `leaving the screen stops the page`() {
        val page = awaitPage()
        screen.pause().stop()
        awaitTrue { alerts.phonePage == null }

        assertThrows(IOException::class.java) { PhoneBrowser.open(page.address) }
    }

    @Test
    fun `says so without a network`() {
        awaitPage()
        app.localAddress = null
        app.discordAlerts.startPhonePage()
        awaitTrue { alerts.notice == AlertNotice.PAGE_UNAVAILABLE }

        assertTrue("home network" in text(R.id.alerts_notice))
        assertTrue(view(R.id.new_code).isFocused)
        savePicture("alerts-no-network")
    }

    @Test
    fun `Telegram is set up from the phone, and kept apart from Discord`() {
        setUp()
        closeScreen()
        screen = open(ChannelScreen.TELEGRAM)
        awaitTrue { app.telegramAlerts.state.value.phonePage != null }
        val page = checkNotNull(app.telegramAlerts.state.value.phonePage)
        assertEquals("Telegram alerts", text(R.id.alerts_title))
        assertEquals("Set up Telegram alerts", text(R.id.alerts_heading))
        assertTrue("connect Telegram" in text(R.id.alerts_steps))
        assertFalse(view(R.id.alerts_panel).canScrollVertically(1))
        savePicture("telegram-setup")

        PhoneBrowser.sendRaw(page.address, "token=123456%3Amade-up&chat=987654321&code=${page.code}")
        awaitTrue { app.telegramAlerts.state.value.notice == AlertNotice.SAVED }
        assertEquals("Telegram is set up", text(R.id.alerts_heading))
        assertEquals("Remove Telegram", text(R.id.remove_channel))

        view(R.id.send_test).performClick()
        awaitTrue { app.telegramAlerts.state.value.notice == AlertNotice.SENT }
        assertEquals("Telegram accepted the alert. Look for it there.", text(R.id.alerts_notice))
        assertEquals("123456:made-up 987654321", app.sentAlerts.single().secret)
        savePicture("telegram-sent")

        app.answerToAlerts = SendResult.REFUSED
        view(R.id.send_test).performClick()
        awaitTrue { app.telegramAlerts.state.value.notice == AlertNotice.REFUSED }
        assertFalse(view(R.id.alerts_panel).canScrollVertically(1))
        savePicture("telegram-refused")
    }

    @Test
    fun `in Chinese, the screen, the phone page, and the alert are Chinese, and all fit`() {
        app.settingsStore.language = AppLanguage.CHINESE
        closeScreen()
        ChannelScreen.entries.forEach {
            screen = open(it)
            val state = it.alertsOf(app).state
            awaitTrue { state.value.phonePage != null }
            assertFalse(view(R.id.alerts_panel).canScrollVertically(1))
            savePicture("chinese-${it.name.lowercase()}-setup")
            val page = checkNotNull(state.value.phonePage)
            assertTrue("电视上的验证码" in PhoneBrowser.open(page.address).second)
            if (it == ChannelScreen.DISCORD) closeScreen()
        }
        app.telegramAlerts.saveTyped(listOf("123456:made-up", "987654321"))
        awaitTrue { app.telegramAlerts.state.value.notice == AlertNotice.SAVED }
        view(R.id.send_test).performClick()
        awaitTrue { app.telegramAlerts.state.value.notice == AlertNotice.SENT }
        assertEquals("TV Guard 测试提醒", app.sentAlerts.single().text.lines().first())
        assertFalse(view(R.id.alerts_panel).canScrollVertically(1))
        savePicture("chinese-telegram-sent")
    }

    @Test
    fun `the token and chat ID can be typed`() {
        closeScreen()
        screen = open(ChannelScreen.TELEGRAM)
        awaitTrue { app.telegramAlerts.state.value.phonePage != null }
        view(R.id.type_values).performClick()
        settle()
        val dialog = latestDialog()
        val token = dialog.findViewById<TextView>(R.id.token_field)
        val chat = dialog.findViewById<TextView>(R.id.chat_field)
        savePicture("telegram-type", checkNotNull(dialog.window))

        token.text = "123456:made-up"
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        settle()
        assertTrue(dialog.isShowing)
        assertTrue("not a bot token" in dialog.findViewById<TextView>(android.R.id.message).text)
        assertTrue("the token is not hidden", token.transformationMethod is PasswordTransformationMethod)
        assertEquals(R.id.chat_field, token.focusSearch(View.FOCUS_DOWN).id)
        listOf(token, chat).forEach { assertEquals(app.getColor(R.color.text_secondary), it.currentHintTextColor) }

        chat.text = "-1001234567890"
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        awaitTrue { app.telegramAlerts.state.value.notice == AlertNotice.SAVED }
        assertFalse(dialog.isShowing)
    }

    private fun open(channel: ChannelScreen): ActivityController<AlertsActivity> =
        Robolectric.buildActivity(AlertsActivity::class.java, AlertsActivity.intentFor(app, channel)).setup()

    private fun setUp() {
        awaitPage()
        app.discordAlerts.saveTyped(listOf(WEBHOOK))
        awaitTrue { alerts.notice == AlertNotice.SAVED }
    }

    private fun awaitPage(): PhonePage {
        awaitTrue { alerts.phonePage != null }
        return checkNotNull(alerts.phonePage)
    }

    private fun readQrCode(): String {
        val picture = (view(R.id.qr_code) as ImageView).drawable as BitmapDrawable
        val bitmap = picture.bitmap
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    }

    private fun view(id: Int): View = screen.get().findViewById(id)

    private fun text(id: Int): String = (view(id) as TextView).text.toString()

    private fun savePicture(name: String, window: Window = screen.get().window) = saveWindow(name, window)

    private companion object {
        const val WEBHOOK = "https://discord.com/api/webhooks/1234567890/made-up-token"
    }
}
