package app.tvguard.settings

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class SettingsStoreTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun `the daily scan is on by default`() {
        assertTrue(SettingsStore(context).isDailyScanOn)
    }

    @Test
    fun `the choice is still there in a new store`() {
        SettingsStore(context).isDailyScanOn = false
        assertFalse(SettingsStore(context).isDailyScanOn)

        SettingsStore(context).isDailyScanOn = true
        assertTrue(SettingsStore(context).isDailyScanOn)
    }

    @Test
    fun `follows the language of the box until the owner chooses one`() {
        assertEquals(AppLanguage.SAME_AS_BOX, SettingsStore(context).language)

        SettingsStore(context).language = AppLanguage.CHINESE
        assertEquals(AppLanguage.CHINESE, SettingsStore(context).language)
    }

    @Test
    fun `the box has no name until the owner gives it a short one`() {
        assertEquals("", SettingsStore(context).boxName)

        SettingsStore(context).boxName = "  Living room TV "
        assertEquals("Living room TV", SettingsStore(context).boxName)

        SettingsStore(context).boxName = "x".repeat(50)
        assertEquals(40, SettingsStore(context).boxName.length)
    }
}
