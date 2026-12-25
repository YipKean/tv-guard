package app.tvguard.alerts

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Sends to a small server on this PC, never to a real service. */
class AlertSenderTest {
    private val errors = mutableListOf<Exception>()

    @Test
    fun `posts the message and nothing about the box`() {
        val (result, request) = sendTo("200 OK")

        assertEquals(SendResult.SENT, result)
        assertEquals("POST /api/webhooks/1/made-up-token HTTP/1.1", request.lines().first())
        assertTrue("User-Agent: TV-Guard" in request.lines())
        assertEquals("hello", JSONObject(request.substringAfter("\r\n\r\n")).getString("text"))
        assertEquals(emptyList<Exception>(), errors)
    }

    @Test
    fun `tells a refused message from a busy server`() {
        val refused = listOf("401 Unauthorized", "404 Not Found", "302 Found\r\nLocation: https://example.com/")
        val busy = listOf("429 Too Many Requests", "500 Error", "503 Unavailable")

        refused.forEach { assertEquals(it, SendResult.REFUSED, sendTo(it).first) }
        busy.forEach { assertEquals(it, SendResult.BUSY, sendTo(it).first) }
        assertEquals(refused.size + busy.size, errors.size)
        assertNoSecretInErrors()
    }

    @Test
    fun `says when the service cannot be reached`() {
        val closedPort = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }

        assertEquals(SendResult.UNREACHABLE, AlertSender(errors::add).send(requestTo(closedPort)))
        assertEquals("Example could not be reached: ConnectException", errors.single().message)
        assertNoSecretInErrors()
    }

    private fun assertNoSecretInErrors() = errors.forEach { assertFalse("made-up-token" in it.stackTraceToString()) }

    private fun requestTo(port: Int) = AlertRequest(
        "Example",
        "http://127.0.0.1:$port/api/webhooks/1/made-up-token",
        JSONObject().put("text", "hello"),
    )

    /** Answers one request, and returns the result with the whole request. */
    private fun sendTo(answer: String): Pair<SendResult, String> {
        val request = StringBuilder()
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val serving = thread {
                server.accept().use { client ->
                    val input = client.getInputStream()
                    while (!isComplete(request)) request.append(input.read().toChar())
                    client.getOutputStream()
                        .write("HTTP/1.1 $answer\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                }
            }
            val result = AlertSender(errors::add).send(requestTo(server.localPort))
            serving.join(5_000)
            return result to request.toString()
        }
    }

    private fun isComplete(request: CharSequence): Boolean {
        val head = request.toString().substringBefore("\r\n\r\n", missingDelimiterValue = "")
        val size = head.lines().firstOrNull { it.startsWith("Content-Length: ") } ?: return false
        return request.length == head.length + 4 + size.substringAfter(": ").toInt()
    }
}
