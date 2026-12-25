package app.tvguard.alerts

import android.content.res.Resources
import app.tvguard.settings.AppLanguage
import app.tvguard.settings.inLanguage
import org.robolectric.RuntimeEnvironment

/** The app's real texts. Works only in tests that run with Robolectric. */
fun textsIn(language: AppLanguage): () -> Resources = {
    RuntimeEnvironment.getApplication().inLanguage(language).resources
}

val englishTexts = textsIn(AppLanguage.ENGLISH)
