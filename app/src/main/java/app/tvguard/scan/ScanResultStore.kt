package app.tvguard.scan

import org.json.JSONObject
import java.io.File
import java.time.Instant

/** Keeps the newest real scan result in [file]. */
class ScanResultStore(private val file: File, private val recordError: (Exception) -> Unit) {
    /** Throws IOException if it cannot be written, and the old result stays. */
    @Synchronized
    fun save(result: ScanResult) {
        // A fake threat must never come back as a real result.
        require(!result.isTest) { "A test scan is not saved" }
        writeStored(file, FORMAT_VERSION, result.toJson())
    }

    /** Null if nothing was saved, or the file is damaged. */
    @Synchronized
    fun load(): ScanResult? = readStored(file, FORMAT_VERSION, recordError) { it.toScanResult() }

    private fun ScanResult.toJson() = JSONObject()
        .put("findings", findings.toJsonArray { it.toJson() })
        .put("problem", problem?.name)
        .put("inspectedPackageCount", inspectedPackageCount)
        .put("databaseVersion", databaseVersion)
        .put("durationInMillis", durationInMillis)
        .put("finishedAt", finishedAt?.toString())

    private fun JSONObject.toScanResult() = ScanResult(
        findings = getJSONArray("findings").mapObjects { it.toFinding() },
        problem = textOrNull("problem")?.let { ScanProblem.valueOf(it) },
        inspectedPackageCount = getInt("inspectedPackageCount"),
        databaseVersion = if (isNull("databaseVersion")) null else getInt("databaseVersion"),
        durationInMillis = getLong("durationInMillis"),
        finishedAt = textOrNull("finishedAt")?.let { Instant.parse(it) },
    )

    private companion object {
        const val FORMAT_VERSION = 1
    }
}
