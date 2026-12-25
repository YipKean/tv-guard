package app.tvguard.device

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build

data class InstalledPackage(val name: String, val versionName: String?, val isSystemApp: Boolean, val versionCode: Long)

data class InventoryReading(val packages: List<InstalledPackage>, val ownPackageName: String, val isFiltered: Boolean)

class PackageInventory(private val context: Context) {
    fun read(): InventoryReading {
        val packages = context.packageManager.getInstalledPackages(0).map { packageInfo ->
            val flags = packageInfo.applicationInfo?.flags ?: 0
            InstalledPackage(
                name = packageInfo.packageName,
                versionName = packageInfo.versionName,
                isSystemApp = flags and ApplicationInfo.FLAG_SYSTEM != 0,
                versionCode = packageInfo.longVersionCode,
            )
        }
        return InventoryReading(packages, context.packageName, isFiltered = !canSeeAllPackages())
    }

    // Without this permission Android 11 and up silently leaves packages out of the list.
    private fun canSeeAllPackages(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
        context.checkSelfPermission(Manifest.permission.QUERY_ALL_PACKAGES) == PackageManager.PERMISSION_GRANTED
}
