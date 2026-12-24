package app.tvguard.diagnostics

import java.io.File
import java.time.Instant

/** Keeps the newest error in a file, because the test box has no adb to read logs with. */
class LastErrorStore(private val file: File, private val appVersion: String, private val now: () -> Instant) {
    fun record(error: Throwable) {
        file.writeText("TV Guard $appVersion, ${now()}\n\n${error.stackTraceToString()}")
    }

    fun read(): String? = if (file.exists()) file.readText() else null

    fun clear() {
        file.delete()
    }
}
