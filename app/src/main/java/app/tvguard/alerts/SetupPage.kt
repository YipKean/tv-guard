package app.tvguard.alerts

import android.content.res.Resources
import app.tvguard.R

/** The pages the phone sees. Of everything a phone sends, only a six-digit code is ever written back into one. */
class SetupPage(private val channel: Channel, private val readResources: () -> Resources) {
    /** Resource IDs. [labels] belong to the channel's field names, in the same order. */
    private class Guide(val steps: Int, val help: Int, val labels: List<Int>, val risk: Int)

    /** [problem] is a resource ID. */
    fun form(givenCode: String, problem: Int? = null): String = with(readResources()) {
        val guide = GUIDES.getValue(channel)
        val steps = getStringArray(guide.steps).joinToString("\n") { "<li>$it</li>" }
        val fields = channel.fieldNames.zip(guide.labels) { name, label ->
            """
            <label for="$name">${getString(label)}</label>
            <input id="$name" name="$name" maxlength="300" required
                autocapitalize="off" autocorrect="off" spellcheck="false">
            """
        }
        page(
            """
            <ol>$steps</ol>
            <p class="note">${getString(guide.help)}</p>
            ${problem?.let { "<p class=\"problem\" role=\"alert\">${getString(it)}</p>" }.orEmpty()}
            <form method="post" action="/" autocomplete="off">
            ${fields.joinToString("")}
            <label for="code">${getString(R.string.phone_code)}</label>
            <input id="code" name="code" inputmode="numeric" maxlength="7" required
                value="${givenCode.takeIf(CODE::matches).orEmpty()}">
            <button>${getString(R.string.phone_send)}</button>
            </form>
            <p class="note">${getString(R.string.phone_warning)} ${getString(guide.risk)}</p>
            """,
        )
    }

    /** [text] is a resource ID. */
    fun message(text: Int): String = with(readResources()) { page("<p role=\"status\">${getString(text)}</p>") }

    private fun Resources.page(content: String): String = """
        <!DOCTYPE html>
        <html lang="${configuration.locales[0].toLanguageTag()}">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>TV Guard: ${getString(R.string.phone_title, channel.serviceName)}</title>
        <style>
        :root { color-scheme: dark; }
        body { margin: 0 auto; padding: 24px 20px; max-width: 32rem; box-sizing: border-box;
            background: #101418; color: #F2F5F7; font: 17px/1.5 system-ui, sans-serif; }
        h1 { margin: 0 0 12px; font-size: 24px; line-height: 1.25; }
        label { display: block; margin: 20px 0 6px; font-weight: 600; }
        input, button { width: 100%; box-sizing: border-box; min-height: 52px; padding: 12px 14px;
            border: 1px solid #8FA3B5; border-radius: 8px; font: inherit; }
        input { background: #1F262D; color: #F2F5F7; }
        button { margin-top: 24px; border-color: #F2F5F7; background: #F2F5F7; color: #101418; font-weight: 600; }
        :focus-visible { outline: 3px solid #7FD6A2; outline-offset: 2px; }
        .problem { color: #FF8A80; font-weight: 600; overflow-wrap: anywhere; }
        a { color: #F2F5F7; }
        code { color: #F2F5F7; font-size: 15px; overflow-wrap: anywhere; }
        ol { margin: 0; padding-left: 24px; }
        li { margin-bottom: 8px; padding-left: 4px; }
        .note { color: #B8C2CB; font-size: 15px; }
        form + .note { margin-top: 28px; }
        </style>
        </head>
        <body>
        <h1>${getString(R.string.phone_title, channel.serviceName)}</h1>
        $content
        </body>
        </html>
    """.trimIndent()

    private companion object {
        val CODE = Regex("[0-9]{6}")

        val GUIDES = mapOf(
            Channel.DISCORD to Guide(
                steps = R.array.phone_discord_steps,
                help = R.string.phone_discord_help,
                labels = listOf(R.string.alerts_discord_webhook),
                risk = R.string.phone_discord_risk,
            ),
            Channel.TELEGRAM to Guide(
                steps = R.array.phone_telegram_steps,
                help = R.string.phone_telegram_help,
                labels = listOf(R.string.alerts_telegram_token, R.string.alerts_telegram_chat),
                risk = R.string.phone_telegram_risk,
            ),
        )
    }
}
