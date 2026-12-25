package app.tvguard.alerts

import android.app.Application
import app.tvguard.settings.AppLanguage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class SetupPageServerTest {
    private val stored = mutableListOf<String>()
    private val form = SetupForm(Channel.DISCORD, "123456") { stored.add(it) }
    private val server =
        SetupPageServer(InetAddress.getLoopbackAddress(), form, SetupPage(Channel.DISCORD, englishTexts))
    private val serving = thread { server.serve() }
    private val address = "http://127.0.0.1:${server.port}"

    @After
    fun stop() {
        server.close()
        serving.join(5_000)
        assertFalse("the server is still running", serving.isAlive)
    }

    @Test
    fun `fills in the code from the QR code without saying whether it is right`() {
        val (status, page) = PhoneBrowser.open("$address/?code=123456")
        val (_, pageForWrongCode) = PhoneBrowser.open("$address/?code=654321")

        assertEquals(200, status)
        assertTrue("value=\"123456\"" in page)
        assertEquals(page, pageForWrongCode.replace("654321", "123456"))
        assertNull(form.end.value)
    }

    @Test
    fun `writes nothing but a code back into the page`() {
        val (_, page) = PhoneBrowser.open("$address/?code=%22%3E%3Cscript%3Ealert(1)%3C/script%3E")
        assertFalse("script" in page)

        val (status, answer) = PhoneBrowser.send(address, "123456", "https://example.com/made-up-token")
        assertEquals(400, status)
        assertFalse("made-up-token" in answer)
        assertTrue("value=\"123456\"" in answer)
    }

    @Test
    fun `saves what the phone sends`() {
        val (status, page) = PhoneBrowser.send(address, "123 456", " $WEBHOOK ")

        assertEquals(200, status)
        assertTrue("Saved" in page)
        assertFalse("made-up-token" in page)
        assertEquals(listOf(WEBHOOK), stored)
    }

    @Test
    fun `refuses wrong codes and closes after five`() {
        repeat(4) { assertTrue("not right" in PhoneBrowser.send(address, "000000", WEBHOOK).second) }

        assertTrue("closed" in PhoneBrowser.send(address, "000000", WEBHOOK).second)
        assertEquals(403, PhoneBrowser.send(address, "123456", WEBHOOK).first)
        assertEquals(emptyList<String>(), stored)
    }

    @Test
    fun `a damaged request does not stop it`() {
        assertEquals(403, PhoneBrowser.sendRaw(address, "webhook=%zz&code=%").first)
        assertEquals(403, PhoneBrowser.sendRaw(address, "").first)
        assertNull(answerTo("nonsense\r\n\r\n"))
        assertNull(answerTo("GET / HTTP/1.1\r\nX: ${"x".repeat(10_000)}\r\n\r\n"))

        assertEquals(200, PhoneBrowser.open(address).first)
    }

    @Test
    fun `the Telegram page asks for a token and a chat ID, and repeats neither`() {
        val telegramForm = SetupForm(Channel.TELEGRAM, "123456") { stored.add(it) }
        val pages = SetupPage(Channel.TELEGRAM, englishTexts)
        SetupPageServer(InetAddress.getLoopbackAddress(), telegramForm, pages).use { telegramServer ->
            thread { telegramServer.serve() }
            val telegramAddress = "http://127.0.0.1:${telegramServer.port}"

            val (_, page) = PhoneBrowser.open("$telegramAddress/?code=123456")
            Channel.TELEGRAM.fieldNames.forEach { assertTrue(it, "name=\"$it\"" in page) }
            assertTrue("BotFather" in page && "Discord" !in page)

            val (status, answer) = PhoneBrowser.sendRaw(telegramAddress, "token=987654&chat=made-up-chat&code=123456")
            assertEquals(400, status)
            assertTrue("not a bot token" in answer)
            assertFalse("987654" in answer || "made-up-chat" in answer)

            val fields = "chat=-100123&token=123456%3Amade-up&code=123456"
            assertEquals(200, PhoneBrowser.sendRaw(telegramAddress, fields).first)
            assertEquals(listOf("123456:made-up -100123"), stored)
        }
    }

    @Test
    fun `the page says its language, and keeps the example and the link whole`() {
        listOf(AppLanguage.ENGLISH to "en", AppLanguage.CHINESE to "zh-CN").forEach { (language, tag) ->
            val page = SetupPage(Channel.TELEGRAM, textsIn(language)).form(givenCode = "")

            assertTrue("<html lang=\"$tag\">" in page)
            assertTrue("<code>\"chat\":{\"id\":</code>" in page)
            assertTrue("<a href=\"https://t.me/BotFather\">" in page)
            assertEquals(5, page.split("<li>").size - 1)
            // To look at in a browser, like the pictures of the screens.
            File("build/screenshots/phone-$tag.html").apply { parentFile?.mkdirs() }.writeText(page)
        }
    }

    @Test
    fun `has only one page`() {
        assertEquals(404, PhoneBrowser.open("$address/favicon.ico").first)
        assertEquals(404, PhoneBrowser.open("$address/../discord-webhook.json").first)
    }

    @Test
    fun `silent visitors do not hold up the owner`() {
        val silentVisitors = List(3) { Socket(InetAddress.getLoopbackAddress(), server.port) }

        val startedAt = System.nanoTime()
        assertEquals(200, PhoneBrowser.open(address).first)
        assertTrue("waited for the silent ones", System.nanoTime() - startedAt < 2_000_000_000)
        silentVisitors.forEach { it.close() }
    }

    @Test
    fun `cannot be reached after it is closed`() {
        server.close()

        assertThrows(IOException::class.java) { PhoneBrowser.open(address) }
    }

    /** Null if the server hangs up without an answer. */
    private fun answerTo(request: String): String? = Socket(InetAddress.getLoopbackAddress(), server.port).use {
        try {
            it.getOutputStream().write(request.toByteArray())
            it.shutdownOutput()
            it.getInputStream().bufferedReader().readLine()
        } catch (_: IOException) {
            null
        }
    }

    private companion object {
        const val WEBHOOK = "https://discord.com/api/webhooks/1/made-up-token"
    }
}
