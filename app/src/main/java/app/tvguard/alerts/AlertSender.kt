package app.tvguard.alerts

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** [canRetry] means that the same request may work later. */
enum class SendResult(val canRetry: Boolean = false) {
    SENT,
    REFUSED,
    BUSY(canRetry = true),
    UNREACHABLE(canRetry = true),
}

/** Sends one message and never throws. Android's own errors can contain the address, so none of them is passed on. */
class AlertSender(private val recordError: (Exception) -> Unit) {
    fun send(request: AlertRequest): SendResult {
        val answer = try {
            post(request.address, request.message.toString().toByteArray())
        } catch (e: Exception) {
            recordError(IOException("${request.serviceName} could not be reached: ${e.javaClass.simpleName}"))
            return SendResult.UNREACHABLE
        }
        if (answer == HttpURLConnection.HTTP_OK) return SendResult.SENT
        recordError(IOException("${request.serviceName} answered $answer"))
        return if (answer == TOO_MANY_REQUESTS || answer >= SERVER_ERRORS) SendResult.BUSY else SendResult.REFUSED
    }

    private fun post(address: String, message: ByteArray): Int {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_IN_MILLIS
            connection.readTimeout = TIMEOUT_IN_MILLIS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(message.size)
            connection.setRequestProperty("Content-Type", "application/json")
            // Android's default value names the model and build of the box.
            connection.setRequestProperty("User-Agent", "TV-Guard")
            connection.outputStream.use { it.write(message) }
            return connection.responseCode
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_IN_MILLIS = 15_000
        const val TOO_MANY_REQUESTS = 429
        const val SERVER_ERRORS = 500
    }
}
