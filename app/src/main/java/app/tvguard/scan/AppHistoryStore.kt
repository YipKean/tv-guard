package app.tvguard.scan

import app.tvguard.device.InstalledPackage
import app.tvguard.device.InventoryReading
import org.json.JSONObject
import java.io.File
import java.time.Instant

/** trackedSince is when the starting point was set, or null if there is none yet. */
data class AppHistory(val trackedSince: Instant?, val unseenChanges: List<AppChange>)

/**
 * Keeps the app list of the last complete reading and the changes the owner has not seen, together in [file].
 * [record] and [markSeen] throw IOException if it cannot be written, and the old file stays.
 */
class AppHistoryStore(private val file: File, private val recordError: (Exception) -> Unit) {
    private data class Saved(
        val trackedSince: Instant,
        val apps: List<InstalledPackage>,
        val unseenChanges: List<AppChange>,
    )

    @Synchronized
    fun read(): AppHistory = load()?.toHistory() ?: NO_HISTORY

    @Synchronized
    fun record(reading: InventoryReading, time: Instant): AppHistory {
        // A partial list would show the missing apps as removed. This app is always installed, as in ScanEngine.
        if (reading.isFiltered || reading.packages.none { it.name == reading.ownPackageName }) return read()

        val previous = load() ?: return write(Saved(time, reading.packages, unseenChanges = emptyList()))
        val found = changesBetween(previous.apps, reading.packages, reading.ownPackageName, time)
        val unseen = (previous.unseenChanges + found).takeLast(MAX_UNSEEN_CHANGES)
        return write(previous.copy(apps = reading.packages, unseenChanges = unseen))
    }

    /** Removes only [changes], so one found while the owner was reading stays. */
    @Synchronized
    fun markSeen(changes: List<AppChange>): AppHistory {
        val saved = load() ?: return NO_HISTORY
        return write(saved.copy(unseenChanges = saved.unseenChanges - changes.toSet()))
    }

    private fun Saved.toHistory() = AppHistory(trackedSince, unseenChanges)

    private fun load(): Saved? = readStored(file, FORMAT_VERSION, recordError) { content ->
        Saved(
            trackedSince = Instant.parse(content.getString("trackedSince")),
            apps = content.getJSONArray("apps").mapObjects { it.toInstalledPackage() },
            unseenChanges = content.getJSONArray("unseenChanges").mapObjects { it.toAppChange() },
        )
    }

    private fun write(saved: Saved): AppHistory {
        val content = JSONObject()
            .put("trackedSince", saved.trackedSince.toString())
            .put("apps", saved.apps.toJsonArray { it.toJson() })
            .put("unseenChanges", saved.unseenChanges.toJsonArray { it.toJson() })
        writeStored(file, FORMAT_VERSION, content)
        return saved.toHistory()
    }

    // The time is kept as text to the last digit: markSeen only removes a change that is exactly equal.
    private fun AppChange.toJson() = JSONObject()
        .put("kind", kind.name)
        .put("packageName", packageName)
        .put("isSystemApp", isSystemApp)
        .put("oldVersion", oldVersion)
        .put("newVersion", newVersion)
        .put("foundAt", foundAt.toString())

    private fun JSONObject.toAppChange() = AppChange(
        kind = AppChangeKind.valueOf(getString("kind")),
        packageName = getString("packageName"),
        isSystemApp = getBoolean("isSystemApp"),
        oldVersion = textOrNull("oldVersion"),
        newVersion = textOrNull("newVersion"),
        foundAt = Instant.parse(getString("foundAt")),
    )

    companion object {
        const val MAX_UNSEEN_CHANGES = 500
        private const val FORMAT_VERSION = 1
        private val NO_HISTORY = AppHistory(trackedSince = null, unseenChanges = emptyList())
    }
}
