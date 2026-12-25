package app.tvguard.coordinator

import app.tvguard.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

/** Decides when to recommend alerts to an owner who has not set up any. */
class AlertReminder(
    private val settings: SettingsStore,
    private val isAnyChannelSetUp: () -> Boolean,
    private val now: () -> Instant,
) {
    suspend fun isDue(): Boolean {
        val latest = settings.alertReminderAt
        // In both directions, because a box can start with a wrong clock.
        val isRecent = latest != null && Duration.between(latest, now()).abs() < TIME_BETWEEN_REMINDERS
        return !isRecent && !withContext(Dispatchers.IO) { isAnyChannelSetUp() }
    }

    /** Call this when the owner was just told about alerts. */
    fun postpone() {
        settings.alertReminderAt = now()
    }

    companion object {
        val TIME_BETWEEN_REMINDERS: Duration = Duration.ofDays(14)
    }
}
