package app.tvguard.threatdb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class ThreatDatabaseDownloaderTest {
    private val body = "a list".toByteArray()

    @Test
    fun `downloads the file and says nothing about the box`() {
        val requestLines = serve("200 OK", body) { assertArrayEquals(body, it.download()) }

        assertEquals("GET /list HTTP/1.1", requestLines.first())
        assertEquals("User-Agent: TV-Guard", requestLines.single { it.startsWith("User-Agent") })
    }

    @Test
    fun `refuses an answer other than 200, including a redirect`() {
        listOf("404 Not Found", "500 Error", "302 Found\r\nLocation: https://example.com/").forEach { answer ->
            serve(answer, body) { assertThrows(IOException::class.java) { it.download() } }
        }
    }

    @Test
    fun `refuses a file that is too large`() {
        val limit = ThreatDatabaseDownloader.MAX_SIZE_IN_BYTES

        serve("200 OK", ByteArray(limit)) { assertEquals(limit, it.download().size) }
        serve("200 OK", ByteArray(limit + 1)) { assertThrows(IOException::class.java) { it.download() } }
    }

    /** Answers one request on this PC and returns the request's lines. */
    private fun serve(answer: String, body: ByteArray, use: (ThreatDatabaseDownloader) -> Unit): List<String> {
        val requestLines = mutableListOf<String>()
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val serving = thread {
                server.accept().use { client ->
                    val reader = client.getInputStream().bufferedReader()
                    generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.forEach(requestLines::add)
                    val head = "HTTP/1.1 $answer\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                    try {
                        client.getOutputStream().write(head.toByteArray() + body)
                    } catch (_: IOException) {
                        // The app hangs up early on a file it refuses.
                    }
                }
            }
            use(ThreatDatabaseDownloader("http://127.0.0.1:${server.localPort}/list"))
            serving.join(5_000)
        }
        return requestLines
    }
}
