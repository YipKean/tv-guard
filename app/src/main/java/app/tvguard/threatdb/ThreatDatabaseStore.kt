package app.tvguard.threatdb

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant

/** Chooses between the list inside the app and the newest accepted download, which it keeps in [folder]. */
class ThreatDatabaseStore(
    private val folder: File,
    private val readBundled: () -> ThreatDatabase,
    private val verifier: ThreatDatabaseVerifier,
    private val recordError: (Exception) -> Unit,
) {
    private val downloadedFile = File(folder, "threat-db.signed")
    private val checkMarker = File(folder, "threat-db-checked")

    @Synchronized
    fun load(): ThreatDatabase {
        val bundled = readBundled()
        val downloaded = readDownloaded()
        return if (downloaded != null && downloaded.version > bundled.version) downloaded else bundled
    }

    /** Returns true if [signedFile] holds a newer list, which is then kept. Throws if it must not be trusted. */
    @Synchronized
    fun accept(signedFile: ByteArray): Boolean {
        val offered = verifier.open(signedFile)
        val current = load()
        if (offered == current) return false
        if (offered.version <= current.version) {
            throw InvalidThreatDatabaseException(
                "The downloaded list, version ${offered.version}, is not newer than version ${current.version} in use",
            )
        }

        // Written beside the current file, then swapped, so a power cut never leaves half a list.
        val newFile = File(folder, "${downloadedFile.name}.new")
        newFile.writeBytes(signedFile)
        Files.move(
            newFile.toPath(),
            downloadedFile.toPath(),
            StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING,
        )
        return true
    }

    fun recordCheck(time: Instant) {
        checkMarker.createNewFile()
        checkMarker.setLastModified(time.toEpochMilli())
    }

    fun lastCheckedAt(): Instant? = if (checkMarker.exists()) Instant.ofEpochMilli(checkMarker.lastModified()) else null

    // Checked again on every read: a damaged file falls back to the list inside the app.
    private fun readDownloaded(): ThreatDatabase? {
        if (!downloadedFile.exists()) return null
        return try {
            verifier.open(downloadedFile.readBytes())
        } catch (e: Exception) {
            recordError(e)
            null
        }
    }
}
