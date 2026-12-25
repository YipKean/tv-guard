package app.tvguard.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import app.tvguard.BuildConfig
import app.tvguard.R
import app.tvguard.device.SettingsPage
import app.tvguard.settings.AppLanguage

class SettingsActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        findViewById<View>(R.id.language).setOnClickListener { chooseLanguage() }
        findViewById<TextView>(R.id.language_status).text =
            getString(R.string.settings_language_status, getString(nameOf(app.settingsStore.language)))

        if (!BuildConfig.DEBUG) return
        listOf(R.id.test_scan, R.id.settings_pages, R.id.debug_help).forEach {
            findViewById<View>(it).visibility = View.VISIBLE
        }
        findViewById<View>(R.id.test_scan).setOnClickListener {
            app.scanCoordinator.startTestScan()
            // The main screen shows the result.
            finish()
        }
        findViewById<View>(R.id.settings_pages).setOnClickListener { chooseSettingsPage() }
    }

    private fun chooseLanguage() {
        val languages = AppLanguage.entries
        val names = languages.map { getString(nameOf(it)) }.toTypedArray()
        AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(R.string.settings_language)
            .setSingleChoiceItems(names, languages.indexOf(app.settingsStore.language)) { dialog, index ->
                dialog.dismiss()
                app.settingsStore.language = languages[index]
                recreate()
            }
            .show()
            .showFocusedRow()
    }

    private fun nameOf(language: AppLanguage): Int = when (language) {
        AppLanguage.SAME_AS_BOX -> R.string.settings_language_same_as_box
        AppLanguage.ENGLISH -> R.string.settings_language_english
        AppLanguage.CHINESE -> R.string.settings_language_chinese
    }

    private fun chooseSettingsPage() {
        val pages = SettingsPage.readAll(this)
        val dialog = AlertDialog.Builder(this, R.style.DialogTheme).setTitle(R.string.settings_pages_title)
        if (pages.isEmpty()) {
            dialog.setMessage(R.string.settings_pages_none)
        } else {
            dialog.setItems(pages.map(::labelFor).toTypedArray()) { _, index ->
                startActivity(Intent(pages[index].action).setComponent(pages[index].component))
            }
        }
        dialog.show().showFocusedRow()
    }

    private fun labelFor(page: SettingsPage): String = getString(
        if (page.isForDevelopers) R.string.settings_pages_developer else R.string.settings_pages_general,
        page.component.flattenToShortString(),
    )

    // The dialog's own highlight did not show which row the remote is on.
    private fun AlertDialog.showFocusedRow() = listView?.setSelector(R.drawable.panel_border)
}
