package app.tvguard.threatdb

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class ThreatDatabaseDownloader(private val address: String) {
    fun download(): ByteArray {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_IN_MILLIS
            connection.readTimeout = TIMEOUT_IN_MILLIS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            // Android's default value names the model and build of the box.
            connection.setRequestProperty("User-Agent", "TV-Guard")

            val answer = connection.responseCode
            if (answer != HttpURLConnection.HTTP_OK) throw IOException("The update server answered $answer")
            return connection.inputStream.use(::readLimited)
        } finally {
            connection.disconnect()
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return output.toByteArray()
            output.write(buffer, 0, count)
            if (output.size() >
                MAX_SIZE_IN_BYTES
            ) {
                throw IOException("The update is larger than $MAX_SIZE_IN_BYTES bytes")
            }
        }
    }

    companion object {
        const val MAX_SIZE_IN_BYTES = 1024 * 1024
        private const val BUFFER_SIZE = 8 * 1024
        private const val TIMEOUT_IN_MILLIS = 15_000
    }
}
