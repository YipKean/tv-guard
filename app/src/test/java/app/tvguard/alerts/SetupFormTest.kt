package app.tvguard.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetupFormTest {
    private val stored = mutableListOf<String>()
    private val form = SetupForm(Channel.DISCORD, "012345") { stored.add(it) }

    @Test
    fun `saves a webhook sent with the right code, also with the space the TV shows`() {
        assertEquals(SetupAnswer.SAVED, form.submit("012 345", listOf(WEBHOOK)))

        assertEquals(listOf(WEBHOOK), stored)
        assertEquals(SetupEnd.SAVED, form.end.value)
    }

    @Test
    fun `a used code does not work again`() {
        form.submit("012345", listOf(WEBHOOK))

        assertEquals(SetupAnswer.CLOSED, form.submit("012345", listOf("$WEBHOOK-other")))
        assertEquals(listOf(WEBHOOK), stored)
    }

    @Test
    fun `five wrong codes end it, and then the right one is refused too`() {
        repeat(4) { assertEquals(SetupAnswer.WRONG_CODE, form.submit("12345", listOf(WEBHOOK))) }
        assertNull(form.end.value)
        assertEquals(SetupAnswer.CLOSED, form.submit("", listOf(WEBHOOK)))

        assertEquals(SetupEnd.TOO_MANY_WRONG_CODES, form.end.value)
        assertEquals(SetupAnswer.CLOSED, form.submit("012345", listOf(WEBHOOK)))
        assertEquals(emptyList<String>(), stored)
    }

    @Test
    fun `a wrong URL can be corrected with the same code`() {
        assertEquals(SetupAnswer.WRONG_FORMAT, form.submit("012345", listOf("https://example.com/")))
        assertNull(form.end.value)

        assertEquals(SetupAnswer.SAVED, form.submit("012345", listOf(WEBHOOK)))
    }

    @Test
    fun `a wrong code is not told whether the URL was right`() {
        assertEquals(SetupAnswer.WRONG_CODE, form.submit("999999", listOf("https://example.com/")))
    }

    @Test
    fun `says when the box could not store it`() {
        val failingForm = SetupForm(Channel.DISCORD, "012345") { false }

        assertEquals(SetupAnswer.NOT_STORED, failingForm.submit("012345", listOf(WEBHOOK)))
        assertEquals(SetupEnd.NOT_STORED, failingForm.end.value)
    }

    @Test
    fun `saves a bot token and a chat ID together, or not at all`() {
        val telegramForm = SetupForm(Channel.TELEGRAM, "012345") { stored.add(it) }

        assertEquals(SetupAnswer.WRONG_FORMAT, telegramForm.submit("012345", listOf("123456:made-up", "")))
        assertEquals(emptyList<String>(), stored)

        assertEquals(SetupAnswer.SAVED, telegramForm.submit("012345", listOf("123456:made-up", "987654321")))
        assertEquals(listOf("123456:made-up 987654321"), stored)
    }

    @Test
    fun `nothing is accepted after it is closed, and closing keeps the first reason`() {
        form.close()
        assertEquals(SetupAnswer.CLOSED, form.submit("012345", listOf(WEBHOOK)))
        assertEquals(emptyList<String>(), stored)

        val savedForm = SetupForm(Channel.DISCORD, "012345") { true }.apply { submit("012345", listOf(WEBHOOK)) }
        savedForm.close()
        assertEquals(SetupEnd.SAVED, savedForm.end.value)
    }

    private companion object {
        const val WEBHOOK = "https://discord.com/api/webhooks/1/made-up-token"
    }
}
