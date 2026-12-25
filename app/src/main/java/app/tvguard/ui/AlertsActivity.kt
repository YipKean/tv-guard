package app.tvguard.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import app.tvguard.R
import app.tvguard.coordinator.AlertCounts
import app.tvguard.coordinator.AlertNotice
import app.tvguard.coordinator.AlertState
import app.tvguard.coordinator.PhonePage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AlertsActivity : LocalizedActivity() {
    private val texts by lazy { ChannelScreen.valueOf(checkNotNull(intent.getStringExtra(CHANNEL_EXTRA))) }
    private val serviceName by lazy { getString(texts.serviceName) }
    private val alerts get() = texts.alertsOf(app)
    private var visibleScope: CoroutineScope? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alerts)
        findViewById<TextView>(R.id.alerts_title).setText(texts.title)
        findViewById<TextView>(R.id.alerts_steps).text = getString(R.string.alerts_steps, serviceName)
        findViewById<TextView>(R.id.type_values).setText(texts.type)
        findViewById<TextView>(R.id.remove_channel).text = getString(R.string.alerts_remove, serviceName)
        findViewById<View>(R.id.send_test).setOnClickListener { alerts.sendTest() }
        findViewById<View>(R.id.send_again).setOnClickListener { alerts.sendAgain() }
        findViewById<View>(R.id.box_name).setOnClickListener { askForBoxName() }
        findViewById<View>(R.id.new_code).setOnClickListener { alerts.startPhonePage() }
        findViewById<View>(R.id.type_values).setOnClickListener { askForValues() }
        findViewById<View>(R.id.remove_channel).setOnClickListener { alerts.remove() }
    }

    override fun onStart() {
        super.onStart()
        visibleScope = MainScope().apply { launch { alerts.state.collect(::show) } }
        alerts.open()
    }

    override fun onStop() {
        visibleScope?.cancel()
        alerts.close()
        super.onStop()
    }

    private fun show(state: AlertState) {
        val isSetUp = state.isSetUp
        val phonePage = state.phonePage
        val heading = when {
            isSetUp == null -> null
            !isSetUp -> R.string.alerts_heading_new
            phonePage != null -> R.string.alerts_heading_replace
            else -> R.string.alerts_heading_done
        }
        findViewById<TextView>(R.id.alerts_heading).text = heading?.let { getString(it, serviceName) }
        showOrHide(R.id.alerts_notice, state.notice?.let { getString(messageFor(it), serviceName) })
        val isDone = isSetUp == true && phonePage == null
        showOrHide(R.id.alerts_message, if (isDone) describe(state.counts) else null)
        showPhonePage(phonePage)
        showButtons(state)
    }

    private fun describe(counts: AlertCounts): String {
        val boxName = app.settingsStore.boxName
        return listOfNotNull(
            if (counts.waiting == 0) {
                null
            } else {
                resources.getQuantityString(R.plurals.alerts_waiting, counts.waiting, counts.waiting)
            },
            getString(R.string.alerts_message_done, serviceName),
            if (boxName.isEmpty()) getString(R.string.alerts_unnamed) else getString(R.string.alerts_named, boxName),
        ).joinToString("\n\n")
    }

    private fun showPhonePage(page: PhonePage?) {
        findViewById<View>(R.id.phone_page).visibility = visibleIf(page != null)
        if (page == null) return
        findViewById<ImageView>(R.id.qr_code).apply { setImageBitmap(qrCodeOf(page.link, layoutParams.width)) }
        findViewById<TextView>(R.id.page_address).text = page.address
        findViewById<TextView>(R.id.page_code).text = page.code.chunked(DIGITS_PER_GROUP).joinToString(" ")
    }

    private fun showButtons(state: AlertState) {
        val isSetUp = state.isSetUp
        val isPageOpen = state.phonePage != null
        val focusedId = currentFocus?.id
        findViewById<TextView>(R.id.new_code)
            .setText(if (isSetUp == true) R.string.alerts_replace else R.string.alerts_new_code)
        val visibility = linkedMapOf(
            R.id.send_test to (isSetUp == true && !isPageOpen),
            R.id.send_again to (isSetUp == true && !isPageOpen && state.counts.found > 0),
            R.id.box_name to (isSetUp == true && !isPageOpen),
            R.id.new_code to (isSetUp != null && !isPageOpen),
            R.id.type_values to (isPageOpen || isSetUp == false),
            R.id.remove_channel to (isSetUp == true),
        )
        visibility.forEach { (id, isVisible) -> findViewById<View>(id).visibility = visibleIf(isVisible) }

        // A hidden button loses the remote's focus, and Android may then pick the text panel.
        val nextFocus = visibility.keys.firstOrNull { visibility[it] == true } ?: return
        if (visibility[focusedId] != true &&
            focusedId != R.id.alerts_panel
        ) {
            findViewById<View>(nextFocus).requestFocus()
        }
    }

    private fun askForBoxName() {
        val dialog = AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(R.string.alerts_name_title)
            .setMessage(R.string.alerts_name_message)
            .setView(R.layout.dialog_box_name)
            .setPositiveButton(R.string.alerts_type_save) { dialog, _ ->
                app.settingsStore.boxName = (dialog as AlertDialog).textIn(R.id.box_name_field)
                show(alerts.state.value)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        // Appended, so that typing continues after the old name.
        dialog.findViewById<TextView>(R.id.box_name_field).append(app.settingsStore.boxName)
    }

    private fun askForValues() {
        val dialog = AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(texts.typeTitle)
            .setMessage(texts.typeMessage)
            .setView(texts.typeLayout)
            .setPositiveButton(R.string.alerts_type_save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        // Set here, because the dialog's own listener would also close it after a typing mistake.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (alerts.saveTyped(texts.typeFields.map { dialog.textIn(it) })) {
                dialog.dismiss()
            } else {
                dialog.setMessage(getString(texts.typeWrong))
            }
        }
    }

    private fun AlertDialog.textIn(field: Int) = findViewById<TextView>(field).text.toString()

    private fun showOrHide(id: Int, text: String?) = findViewById<TextView>(id).let {
        it.visibility = visibleIf(text != null)
        it.text = text
    }

    private fun visibleIf(isVisible: Boolean) = if (isVisible) View.VISIBLE else View.GONE

    private fun messageFor(notice: AlertNotice): Int = when (notice) {
        AlertNotice.SAVED -> R.string.alerts_saved
        AlertNotice.NOT_STORED -> R.string.alerts_not_stored
        AlertNotice.REMOVED -> texts.removed
        AlertNotice.NOT_REMOVED -> R.string.alerts_not_removed
        AlertNotice.PAGE_UNAVAILABLE -> R.string.alerts_page_unavailable
        AlertNotice.TIME_UP -> R.string.alerts_time_up
        AlertNotice.TOO_MANY_WRONG_CODES -> R.string.alerts_too_many_wrong_codes
        AlertNotice.SENDING -> R.string.alerts_sending
        AlertNotice.SENT -> R.string.alerts_sent
        AlertNotice.REFUSED -> texts.refused
        AlertNotice.BUSY -> R.string.alerts_busy
        AlertNotice.UNREACHABLE -> R.string.alerts_unreachable
    }

    companion object {
        private const val CHANNEL_EXTRA = "channel"
        private const val DIGITS_PER_GROUP = 3

        fun intentFor(context: Context, channel: ChannelScreen): Intent =
            Intent(context, AlertsActivity::class.java).putExtra(CHANNEL_EXTRA, channel.name)
    }
}
