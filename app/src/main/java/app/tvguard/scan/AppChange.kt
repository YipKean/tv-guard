package app.tvguard.scan

import app.tvguard.device.InstalledPackage
import java.time.Instant

enum class AppChangeKind { INSTALLED, UPDATED, REMOVED }

data class AppChange(
    val kind: AppChangeKind,
    val packageName: String,
    val isSystemApp: Boolean,
    val oldVersion: String?,
    val newVersion: String?,
    val foundAt: Instant,
)

/** Compares two app lists. [ownPackageName] is left out. */
fun changesBetween(
    before: List<InstalledPackage>,
    after: List<InstalledPackage>,
    ownPackageName: String,
    foundAt: Instant,
): List<AppChange> {
    val oldByName = before.associateBy { it.name }
    val newByName = after.associateBy { it.name }
    return (oldByName.keys + newByName.keys - ownPackageName)
        .mapNotNull { changeOf(oldByName[it], newByName[it], foundAt) }
        .sortedWith(compareBy({ it.kind }, { it.packageName }))
}

private fun changeOf(old: InstalledPackage?, new: InstalledPackage?, foundAt: Instant): AppChange? {
    val latest = new ?: old ?: return null
    val kind = when {
        old == null -> AppChangeKind.INSTALLED
        new == null -> AppChangeKind.REMOVED
        old.versionCode != new.versionCode || old.versionName != new.versionName -> AppChangeKind.UPDATED
        else -> return null
    }
    return AppChange(kind, latest.name, latest.isSystemApp, old?.versionName, new?.versionName, foundAt)
}
