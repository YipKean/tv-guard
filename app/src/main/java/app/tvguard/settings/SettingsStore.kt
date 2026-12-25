package app.tvguard.settings

import android.content.Context
import java.time.Instant

/** The owner's choices. Every preference key lives here. */
class SettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var isDailyScanOn: Boolean
        get() = preferences.getBoolean(DAILY_SCAN_KEY, true)
        set(isOn) = preferences.edit().putBoolean(DAILY_SCAN_KEY, isOn).apply()

    /** What alerts call this box. Empty until the owner chooses a name. */
    var boxName: String
        get() = preferences.getString(BOX_NAME_KEY, null).orEmpty()
        set(name) = preferences.edit().putString(BOX_NAME_KEY, name.trim().take(MAX_BOX_NAME_LENGTH)).apply()

    var language: AppLanguage
        get() {
            val name = preferences.getString(LANGUAGE_KEY, null)
            return AppLanguage.entries.firstOrNull { it.name == name } ?: AppLanguage.SAME_AS_BOX
        }
        set(language) = preferences.edit().putString(LANGUAGE_KEY, language.name).apply()

    /** When the owner was last told that alerts exist. Null if never. */
    var alertReminderAt: Instant?
        get() = if (REMINDER_KEY in preferences) Instant.ofEpochMilli(preferences.getLong(REMINDER_KEY, 0)) else null
        set(time) = preferences.edit().putLong(REMINDER_KEY, checkNotNull(time).toEpochMilli()).apply()

    private companion object {
        const val DAILY_SCAN_KEY = "daily_scan_on"
        const val BOX_NAME_KEY = "box_name"
        const val LANGUAGE_KEY = "language"
        const val REMINDER_KEY = "alert_reminder_at"
        const val MAX_BOX_NAME_LENGTH = 40
    }
}
