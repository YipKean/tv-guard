package app.tvguard.ui

import android.os.Bundle
import android.widget.TextView
import app.tvguard.BuildConfig
import app.tvguard.R

class AboutActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        findViewById<TextView>(R.id.about_version).text = getString(R.string.about_version, BuildConfig.VERSION_NAME)
    }
}
