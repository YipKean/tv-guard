package app.tvguard.alerts

import app.tvguard.R
import org.json.JSONArray
import org.json.JSONObject

private val DISCORD_WEBHOOK = Regex("https://discord\\.com/api/webhooks/[0-9]+/[A-Za-z0-9_-]+")

// Telegram only says what a token looks like. These characters cannot change the rest of the address.
private val BOT_TOKEN = Regex("[0-9]+:[A-Za-z0-9_-]+")

// Groups have negative numbers. Public channel names are left out, because anyone could read the alerts there.
private val CHAT_ID = Regex("-?[0-9]{1,16}")

/** One HTTPS request that posts [message] to [address]. The address is a secret. */
class AlertRequest(val serviceName: String, val address: String, val message: JSONObject)

/**
 * Where alerts can go, and everything that differs between the services. The constants' names are stored in files.
 * What the owner enters for [fieldNames] is kept as one secret text. [formatMessage] is a resource ID.
 */
enum class Channel(
    val serviceName: String,
    val fileName: String,
    val fieldNames: List<String>,
    val formatMessage: Int,
) {
    DISCORD(
        serviceName = "Discord",
        fileName = "discord-webhook.json",
        fieldNames = listOf("webhook"),
        formatMessage = R.string.alerts_discord_type_wrong,
    ) {
        override fun secretIn(values: List<String>): String? = values.single().trim().takeIf(DISCORD_WEBHOOK::matches)

        // Without wait=true, Discord does not say when a message was not saved.
        // No mentions allowed, so that no text can ping the people in the channel.
        override fun requestFor(secret: String, text: String) = AlertRequest(
            serviceName,
            "$secret?wait=true",
            JSONObject()
                .put("content", text)
                .put("allowed_mentions", JSONObject().put("parse", JSONArray())),
        )
    },
    TELEGRAM(
        serviceName = "Telegram",
        fileName = "telegram-bot.json",
        fieldNames = listOf("token", "chat"),
        formatMessage = R.string.alerts_telegram_type_wrong,
    ) {
        override fun secretIn(values: List<String>): String? {
            val (token, chatId) = values.map(String::trim)
            return if (BOT_TOKEN.matches(token) && CHAT_ID.matches(chatId)) "$token $chatId" else null
        }

        // Without a parse mode, Telegram shows the text exactly as it is.
        override fun requestFor(secret: String, text: String): AlertRequest {
            val (token, chatId) = secret.split(' ')
            return AlertRequest(
                serviceName,
                "https://api.telegram.org/bot$token/sendMessage",
                JSONObject().put("chat_id", chatId.toLong()).put("text", text),
            )
        }
    }, ;

    /** The secret in what the owner typed or pasted, or null if it is anything else. */
    abstract fun secretIn(values: List<String>): String?

    abstract fun requestFor(secret: String, text: String): AlertRequest
}
