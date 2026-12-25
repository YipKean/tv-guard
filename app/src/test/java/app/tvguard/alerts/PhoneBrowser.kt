package app.tvguard.alerts

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** What a phone's browser does with the setup page. Returns the status and the page. */
object PhoneBrowser {
    fun open(address: String): Pair<Int, String> = answerOf(connect(address))

    fun send(address: String, code: String, webhook: String): Pair<Int, String> =
        sendRaw(address, "webhook=${URLEncoder.encode(webhook, "UTF-8")}&code=${URLEncoder.encode(code, "UTF-8")}")

    fun sendRaw(address: String, body: String): Pair<Int, String> {
        val connection = connect(address).apply { doOutput = true }
        connection.outputStream.use { it.write(body.toByteArray()) }
        return answerOf(connection)
    }

    private fun connect(address: String) = (URL(address).openConnection() as HttpURLConnection).apply {
        connectTimeout = 2_000
        readTimeout = 8_000
    }

    private fun answerOf(connection: HttpURLConnection): Pair<Int, String> {
        val status = connection.responseCode
        val page = if (status < 400) connection.inputStream else connection.errorStream
        return status to page.bufferedReader().use { it.readText() }
    }
}
