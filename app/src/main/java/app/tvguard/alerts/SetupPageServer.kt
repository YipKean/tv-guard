package app.tvguard.alerts

import app.tvguard.R
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Serves [form] to browsers on the home network, with just enough HTTP for one small page. */
class SetupPageServer(address: InetAddress, private val form: SetupForm, private val pages: SetupPage) : Closeable {
    private class Request(val method: String, val path: String, val query: String, val body: String)

    private class Response(val status: String, val page: String)

    private val serverSocket = ServerSocket(ANY_FREE_PORT, MAX_WAITING_VISITORS, address)
    val port: Int get() = serverSocket.localPort

    /** Blocks until [close]. A page that is being answered at that moment is still sent. */
    fun serve() {
        // Browsers open spare connections and leave them silent, so one visitor must not hold up the next.
        val visitors = ThreadPoolExecutor(
            MAX_VISITORS,
            MAX_VISITORS,
            0,
            TimeUnit.SECONDS,
            ArrayBlockingQueue(MAX_WAITING_VISITORS),
        )
        try {
            while (true) {
                val connection = serverSocket.accept()
                try {
                    visitors.execute { answer(connection) }
                } catch (_: RejectedExecutionException) {
                    connection.close()
                }
            }
        } catch (e: SocketException) {
            if (!serverSocket.isClosed) throw e
        } finally {
            visitors.shutdown()
        }
    }

    override fun close() = serverSocket.close()

    private fun answer(connection: Socket) {
        try {
            connection.use {
                val request = read(it) ?: return
                it.getOutputStream().write(bytesOf(responseTo(request)))
            }
        } catch (_: IOException) {
            // The visitor left, or never said anything. Nothing was lost, and there is nobody to tell.
        }
    }

    private fun responseTo(request: Request): Response = when {
        request.path == "/" && request.method == "GET" ->
            Response("200 OK", pages.form(fieldsIn(request.query)["code"].orEmpty()))

        request.path == "/" && request.method == "POST" -> submit(fieldsIn(request.body))

        else -> Response("404 Not Found", pages.message(R.string.phone_not_found))
    }

    private fun submit(fields: Map<String, String>): Response {
        val code = fields["code"].orEmpty()
        val answer = form.submit(code, form.channel.fieldNames.map { fields[it].orEmpty() })
        val message = answer.messageFor(form.channel)
        val page = if (answer.canRetry) pages.form(code, message) else pages.message(message)
        return Response(answer.status, page)
    }

    /** Null if the visitor sends too much, takes too long, or does not speak HTTP. */
    private fun read(connection: Socket): Request? {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(MAX_READ_TIME_IN_MILLIS)
        val received = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_SIZE)
        while (received.size() <= MAX_REQUEST_SIZE_IN_BYTES) {
            val timeLeft = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
            if (timeLeft <= 0) return null
            connection.soTimeout = timeLeft.toInt()
            val count = connection.getInputStream().read(buffer)
            if (count < 0) return null
            received.write(buffer, 0, count)
            requestIn(received.toString("ISO-8859-1"))?.let { return it }
        }
        return null
    }

    /** Null until all of it has arrived. */
    private fun requestIn(text: String): Request? {
        val head = text.substringBefore(END_OF_HEAD, missingDelimiterValue = "")
        val firstLine = head.substringBefore("\r\n").split(' ')
        if (firstLine.size != WORDS_IN_FIRST_LINE) return null

        val body = text.substringAfter(END_OF_HEAD)
        val bodySize = CONTENT_LENGTH.find(head)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        if (body.length < bodySize) return null

        val (method, target) = firstLine
        return Request(method, target.substringBefore('?'), target.substringAfter('?', ""), body.take(bodySize))
    }

    private fun fieldsIn(text: String): Map<String, String> = text.split('&').associate {
        decode(it.substringBefore('=')) to decode(it.substringAfter('=', ""))
    }

    // Text with a damaged escape counts as empty, so it is refused like any other wrong value.
    private fun decode(text: String): String = try {
        URLDecoder.decode(text, "UTF-8")
    } catch (_: IllegalArgumentException) {
        ""
    }

    private fun bytesOf(response: Response): ByteArray {
        val page = response.page.toByteArray()
        val head = listOf(
            "HTTP/1.1 ${response.status}",
            "Content-Type: text/html; charset=utf-8",
            "Content-Length: ${page.size}",
            "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; " +
                "base-uri 'none'; frame-ancestors 'none'",
            "Cache-Control: no-store",
            "Referrer-Policy: no-referrer",
            "Connection: close",
        )
        return (head.joinToString("\r\n") + END_OF_HEAD).toByteArray() + page
    }

    private companion object {
        const val ANY_FREE_PORT = 0
        const val MAX_VISITORS = 4
        const val MAX_WAITING_VISITORS = 16
        const val MAX_READ_TIME_IN_MILLIS = 5_000L
        const val MAX_REQUEST_SIZE_IN_BYTES = 8 * 1024
        const val BUFFER_SIZE = 1024
        const val WORDS_IN_FIRST_LINE = 3
        const val END_OF_HEAD = "\r\n\r\n"
        val CONTENT_LENGTH =
            Regex("^content-length:[ \\t]*([0-9]+)", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    }
}
