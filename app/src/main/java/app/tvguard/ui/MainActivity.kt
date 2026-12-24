package app.tvguard.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.tvguard.BuildConfig
import app.tvguard.R
import app.tvguard.TvGuardApp
import app.tvguard.coordinator.ScanState
import app.tvguard.coordinator.UpdateState
import app.tvguard.coordinator.UpdateStatus
import app.tvguard.device.DeviceDetails
import app.tvguard.device.SettingsPage
import app.tvguard.scan.Finding
import app.tvguard.scan.ScanResult
import app.tvguard.threatdb.Confidence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class MainActivity : Activity() {
    private val app get() = application as TvGuardApp
    private var visibleScope: CoroutineScope? = null
    private val dateFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<View>(R.id.scan_now).setOnClickListener { app.scanCoordinator.startScan() }
        findViewById<View>(R.id.test_scan).apply {
            visibility = if (BuildConfig.DEBUG) View.VISIBLE else View.GONE
            setOnClickListener { app.scanCoordinator.startTestScan() }
        }
        if (BuildConfig.DEBUG) {
            findViewById<View>(R.id.settings_pages).apply {
                visibility = View.VISIBLE
                setOnClickListener { chooseSettingsPage() }
            }
        }
        findViewById<View>(R.id.last_error).setOnClickListener {
            startActivity(Intent(this, LastErrorActivity::class.java))
        }
        findViewById<TextView>(R.id.device_details).text = describe(DeviceDetails.read(this))
    }

    override fun onStart() {
        super.onStart()
        visibleScope = MainScope().apply {
            launch { app.scanCoordinator.state.collect(::show) }
            launch { app.updateCoordinator.state.collect(::showList) }
        }
        app.updateCoordinator.startUpdate()
    }

    override fun onStop() {
        visibleScope?.cancel()
        super.onStop()
    }

    private fun show(state: ScanState) {
        val statusText = statusTextFor(state)
        findViewById<View>(R.id.status_bar).setBackgroundColor(getColor(statusText.color))
        findViewById<TextView>(R.id.status_heading).setText(statusText.heading)
        findViewById<TextView>(R.id.status_message).setText(statusText.message)

        val result = (state as? ScanState.Finished)?.result
        showFacts(result)
        showFindings(result?.findings.orEmpty())
        showLastErrorButton()
    }

    private fun showList(state: UpdateState) {
        val listStatus = findViewById<TextView>(R.id.list_status)
        val database = state.database
        if (database == null) {
            val isChecking = state.status == UpdateStatus.CHECKING
            listStatus.setText(if (isChecking) R.string.main_list_checking else R.string.main_list_unreadable)
        } else {
            val nameCount = database.indicatorsByPackageName.size
            listStatus.text = listOf(
                resources.getQuantityString(R.plurals.main_list_version, nameCount, database.version, nameCount),
                getString(messageFor(state.status)),
                state.lastCheckedAt?.let {
                    getString(R.string.main_list_last_checked, dateFormat.format(Date.from(it)))
                }
                    ?: getString(R.string.main_list_never_checked),
            ).joinToString("\n")
        }
        showLastErrorButton()
    }

    private fun showFacts(result: ScanResult?) {
        val factsView = findViewById<TextView>(R.id.scan_facts)
        val databaseVersion = result?.databaseVersion
        factsView.visibility = if (databaseVersion == null) View.GONE else View.VISIBLE
        if (databaseVersion == null) return
        factsView.text = resources.getQuantityString(
            R.plurals.main_scan_facts,
            result.inspectedPackageCount,
            result.inspectedPackageCount,
            result.durationInMillis / MILLIS_PER_SECOND,
            databaseVersion,
        )
    }

    private fun showFindings(findings: List<Finding>) {
        val container = findViewById<ViewGroup>(R.id.findings)
        container.removeAllViews()
        findings.forEach { finding ->
            val card = layoutInflater.inflate(R.layout.item_finding, container, false)
            card.findViewById<TextView>(R.id.finding_package).text = finding.installedPackage.name
            card.findViewById<TextView>(R.id.finding_reason).text = reasonFor(finding)
            card.findViewById<TextView>(R.id.finding_evidence).text = evidenceFor(finding)
            container.addView(card)
        }
    }

    private fun showLastErrorButton() {
        val hasError = app.lastErrorStore.read() != null
        findViewById<View>(R.id.last_error).visibility = if (hasError) View.VISIBLE else View.GONE
    }

    private fun reasonFor(finding: Finding): String {
        val isHighConfidence = finding.indicator.confidence == Confidence.HIGH
        return getString(
            if (isHighConfidence) R.string.main_finding_high else R.string.main_finding_review,
            finding.indicator.families.joinToString(),
        )
    }

    private fun evidenceFor(finding: Finding): String {
        val installedPackage = finding.installedPackage
        val origin = getString(
            if (installedPackage.isSystemApp) R.string.main_finding_system_app else R.string.main_finding_user_app,
            installedPackage.versionName ?: getString(R.string.main_finding_unknown_version),
        )
        val reports = finding.indicator.sources.map { getString(R.string.main_finding_source, it.name, it.url) }
        return (listOfNotNull(finding.indicator.note, origin) + reports).joinToString("\n")
    }

    private fun chooseSettingsPage() {
        val pages = SettingsPage.readAll(this)
        val dialog = AlertDialog.Builder(this).setTitle(R.string.main_settings_pages_title)
        if (pages.isEmpty()) {
            dialog.setMessage(R.string.main_settings_pages_none)
        } else {
            dialog.setItems(pages.map(::labelFor).toTypedArray()) { _, index ->
                startActivity(Intent(pages[index].action).setComponent(pages[index].component))
            }
        }
        // The dialog's own highlight did not show which row the remote is on.
        dialog.show().listView?.setSelector(R.drawable.panel_border)
    }

    private fun labelFor(page: SettingsPage): String = getString(
        if (page.isForDevelopers) R.string.main_settings_pages_developer else R.string.main_settings_pages_general,
        page.component.flattenToShortString(),
    )

    private fun describe(details: DeviceDetails): String = listOf(
        getString(R.string.main_details_model, details.maker, details.model),
        getString(R.string.main_details_android, details.androidVersion, details.apiLevel),
        getString(R.string.main_details_security_patch, details.securityPatch),
        getString(R.string.main_details_build, details.buildId, details.buildType),
        getString(R.string.main_details_cpu, details.board, details.cpuTypes.joinToString()),
        getString(if (details.isAdbEnabled) R.string.main_details_adb_on else R.string.main_details_adb_off),
    ).joinToString("\n")

    private companion object {
        const val MILLIS_PER_SECOND = 1000.0
    }
}
