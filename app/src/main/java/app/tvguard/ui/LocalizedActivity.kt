package app.tvguard.ui

import android.app.Activity
import android.content.Context
import app.tvguard.TvGuardApp
import app.tvguard.settings.AppLanguage
import app.tvguard.settings.inLanguage

/** A screen in the language the owner chose. Every screen extends this. */
abstract class LocalizedActivity : Activity() {
    protected val app get() = application as TvGuardApp
    private lateinit var shownLanguage: AppLanguage

    override fun attachBaseContext(base: Context) {
        shownLanguage = (base.applicationContext as TvGuardApp).settingsStore.language
        super.attachBaseContext(base.inLanguage(shownLanguage))
    }

    override fun onStart() {
        super.onStart()
        // The owner may come back from the settings screen, where the language can change.
        if (app.settingsStore.language != shownLanguage) recreate()
    }
}
