package app.tvguard.device

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings

/** A settings screen that came with the box, including one that the maker's own menus leave out. */
data class SettingsPage(val action: String, val component: ComponentName) {
    val isForDevelopers get() = action == Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS

    companion object {
        fun readAll(context: Context): List<SettingsPage> =
            listOf(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, Settings.ACTION_SETTINGS).flatMap { action ->
                context.packageManager.queryIntentActivities(Intent(action), PackageManager.MATCH_SYSTEM_ONLY)
                    .map { it.activityInfo }
                    .filter { it.exported && it.permission == null }
                    .map { SettingsPage(action, ComponentName(it.packageName, it.name)) }
            }
    }
}
