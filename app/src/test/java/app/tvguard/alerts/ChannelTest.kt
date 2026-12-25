package app.tvguard.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelTest {
    @Test
    fun `accepts a webhook URL, also with spaces around it`() {
        val webhook = "https://discord.com/api/webhooks/1234567890/made-up_Token"

        assertEquals(webhook, Channel.DISCORD.secretIn(listOf(webhook)))
        assertEquals(webhook, Channel.DISCORD.secretIn(listOf("  $webhook\n")))
    }

    @Test
    fun `refuses everything else as a webhook URL`() {
        listOf(
            "",
            "http://discord.com/api/webhooks/1/token",
            "https://discord.com.example.com/api/webhooks/1/token",
            "https://example.com/https://discord.com/api/webhooks/1/token",
            "https://discord.com@example.com/api/webhooks/1/token",
            "https://discordXcom/api/webhooks/1/token",
            "https://discord.com/api/webhooks/1",
            "https://discord.com/api/webhooks/name/token",
            "https://discord.com/api/webhooks/1/token/../../users",
            "https://discord.com/api/webhooks/1/token?wait=false",
            "https://discord.com/api/webhooks/1/token\nhttps://example.com",
        ).forEach { assertNull(it, Channel.DISCORD.secretIn(listOf(it))) }
    }

    @Test
    fun `accepts a bot token with the number of a chat or group`() {
        listOf("987654321", "-1001234567890").forEach {
            assertEquals("$TOKEN $it", Channel.TELEGRAM.secretIn(listOf(" $TOKEN\n", " $it ")))
        }
    }

    @Test
    fun `refuses everything else as a token or chat ID`() {
        val wrongTokens = listOf(
            "",
            "123456",
            "123456:",
            ":ABC-DEF",
            "bot$TOKEN",
            "$TOKEN/getMe?",
            "123456:ABC DEF",
            "123456:ABC/../DEF",
            "https://api.telegram.org/bot$TOKEN",
        )
        val wrongChats = listOf("", "-", "@publicchannel", "12 34", "12a", "1.5", "12345678901234567", "1\n2")

        wrongTokens.forEach { assertNull(it, Channel.TELEGRAM.secretIn(listOf(it, "987654321"))) }
        wrongChats.forEach { assertNull(it, Channel.TELEGRAM.secretIn(listOf(TOKEN, it))) }
        assertNull("swapped", Channel.TELEGRAM.secretIn(listOf("987654321", TOKEN)))
    }

    @Test
    fun `a Telegram message is plain text for one chat`() {
        val secret = checkNotNull(Channel.TELEGRAM.secretIn(listOf(TOKEN, "-1001234567890")))
        val request = Channel.TELEGRAM.requestFor(secret, "com.example_bad *app* <b>")

        assertEquals("https://api.telegram.org/bot$TOKEN/sendMessage", request.address)
        assertEquals(setOf("chat_id", "text"), request.message.keys().asSequence().toSet())
        assertEquals(-1001234567890L, request.message.get("chat_id"))
        assertEquals("com.example_bad *app* <b>", request.message.getString("text"))
    }

    @Test
    fun `a Discord message asks for confirmation and pings nobody`() {
        val request = Channel.DISCORD.requestFor("https://discord.com/api/webhooks/1/made-up-token", "hello @everyone")

        assertEquals("https://discord.com/api/webhooks/1/made-up-token?wait=true", request.address)
        assertEquals("hello @everyone", request.message.getString("content"))
        assertEquals(0, request.message.getJSONObject("allowed_mentions").getJSONArray("parse").length())
    }

    private companion object {
        const val TOKEN = "123456:made-up_TOKEN"
    }
}
