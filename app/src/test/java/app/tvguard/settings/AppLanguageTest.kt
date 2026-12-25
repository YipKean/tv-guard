package app.tvguard.settings

import android.app.Application
import android.content.res.Configuration
import android.os.LocaleList
import app.tvguard.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class AppLanguageTest {
    @Test
    fun `follows the box, and takes the first of its languages that TV Guard has`() {
        val expected = mapOf(
            "en-US" to ENGLISH,
            "en-GB" to ENGLISH,
            "zh-CN" to CHINESE,
            "zh-Hans-SG" to CHINESE,
            "zh-TW" to CHINESE,
            "zh-Hant-HK" to CHINESE,
            "ms-MY" to ENGLISH,
            "ms-MY,zh-CN,en-US" to CHINESE,
            "ms-MY,en-US,zh-CN" to ENGLISH,
        )
        expected.forEach { (boxLanguages, text) ->
            assertEquals(boxLanguages, text, scanButton(boxLanguages, AppLanguage.SAME_AS_BOX))
        }
    }

    @Test
    fun `a choice wins over the box`() {
        assertEquals(CHINESE, scanButton("en-US", AppLanguage.CHINESE))
        assertEquals(ENGLISH, scanButton("zh-CN", AppLanguage.ENGLISH))
    }

    @Test
    fun `keeps the region of the box, which decides how dates look`() {
        val context = boxWith("en-GB").inLanguage(AppLanguage.SAME_AS_BOX)

        assertEquals("en-GB", context.resources.configuration.locales[0].toLanguageTag())
    }

    private fun scanButton(boxLanguages: String, choice: AppLanguage): String =
        boxWith(boxLanguages).inLanguage(choice).getString(R.string.main_scan_now)

    private fun boxWith(languages: String) = RuntimeEnvironment.getApplication().createConfigurationContext(
        Configuration().apply { setLocales(LocaleList.forLanguageTags(languages)) },
    )

    private companion object {
        const val ENGLISH = "Scan now"
        const val CHINESE = "立即扫描"
    }
}
