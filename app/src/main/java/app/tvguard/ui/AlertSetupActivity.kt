package app.tvguard.ui

import android.os.Bundle
import android.view.View
import android.widget.TextView
import app.tvguard.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Says what alerts are for, which services are set up, and leads to the screen of each one. */
class AlertSetupActivity : LocalizedActivity() {
    private var visibleScope: CoroutineScope? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alert_setup)
        val buttons =
            mapOf(R.id.discord_alerts to ChannelScreen.DISCORD, R.id.telegram_alerts to ChannelScreen.TELEGRAM)
        buttons.forEach { (id, channel) ->
            findViewById<View>(id).setOnClickListener { startActivity(AlertsActivity.intentFor(this, channel)) }
        }
        findViewById<View>(R.id.daily_scan_off).visibility =
            if (app.settingsStore.isDailyScanOn) View.GONE else View.VISIBLE
        // Whoever reads this screen needs no reminder soon.
        app.alertReminder.postpone()
    }

    override fun onStart() {
        super.onStart()
        visibleScope = MainScope().apply { launch { showWhatIsSetUp() } }
    }

    override fun onStop() {
        visibleScope?.cancel()
        super.onStop()
    }

    private suspend fun showWhatIsSetUp() {
        val lines = ChannelScreen.entries.map {
            val status = if (it.alertsOf(app).isSetUp()) R.string.alert_setup_done else R.string.alert_setup_missing
            getString(status, getString(it.serviceName))
        }
        findViewById<TextView>(R.id.channel_status).text = lines.joinToString("\n")
    }
}
