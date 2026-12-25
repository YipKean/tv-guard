package app.tvguard.coordinator

import android.app.Application
import app.tvguard.settings.SettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class AlertReminderTest {
    private var time = Instant.parse("2026-12-25T12:00:00Z")
    private var isAnyChannelSetUp = false
    private val settings = SettingsStore(RuntimeEnvironment.getApplication())

    @Test
    fun `comes back two weeks after the last one, also after a restart`() {
        assertTrue(isDue())
        reminder().postpone()
        assertFalse(isDue())

        time += Duration.ofDays(14) - Duration.ofSeconds(1)
        assertFalse(isDue())
        time += Duration.ofSeconds(1)
        assertTrue(isDue())
    }

    @Test
    fun `never comes once a channel is set up`() {
        isAnyChannelSetUp = true

        assertFalse(isDue())
    }

    @Test
    fun `a wrong clock does not silence it for good`() {
        val rightTime = time
        time = Instant.parse("2099-01-01T00:00:00Z")
        reminder().postpone()

        time = rightTime
        assertTrue(isDue())
        reminder().postpone()
        assertEquals(rightTime, settings.alertReminderAt)
    }

    private fun reminder() = AlertReminder(settings, { isAnyChannelSetUp }, { time })

    private fun isDue() = runBlocking { reminder().isDue() }
}
