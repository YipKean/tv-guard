package app.tvguard.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.tvguard.R
import app.tvguard.coordinator.DailyScanWorker
import app.tvguard.coordinator.ScanState
import app.tvguard.coordinator.UpdateState
import app.tvguard.coordinator.UpdateStatus
import app.tvguard.device.DeviceDetails
import app.tvguard.scan.AppChange
import app.tvguard.scan.AppChangeKind
import app.tvguard.scan.Finding
import app.tvguard.scan.ScanResult
import app.tvguard.scan.ScanStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.Instant
import java.util.Date

class MainActivity : LocalizedActivity() {
    private var visibleScope: CoroutineScope? = null
    private var shownChanges = emptyList<AppChange>()
    private val dateFormat by lazy {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, resources.configuration.locales[0])
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<View>(R.id.scan_now).setOnClickListener { app.scanCoordinator.startScan() }
        findViewById<View>(R.id.mark_seen).setOnClickListener {
            // Only what is on screen: the daily scan may just have found another one.
            val marking = app.scanCoordinator.markSeen(shownChanges)
            visibleScope?.launch {
                marking.join()
                showLastErrorButton()
            }
        }
        findViewById<View>(R.id.daily_scan).setOnClickListener {
            app.settingsStore.isDailyScanOn = !app.settingsStore.isDailyScanOn
            applyDailyScan()
        }
        applyDailyScan()
        findViewById<View>(R.id.set_up_alerts).setOnClickListener { open(AlertSetupActivity::class.java) }
        findViewById<View>(R.id.settings).setOnClickListener { open(SettingsActivity::class.java) }
        findViewById<View>(R.id.last_error).setOnClickListener { open(LastErrorActivity::class.java) }
        findViewById<View>(R.id.about).setOnClickListener { open(AboutActivity::class.java) }
        findViewById<TextView>(R.id.device_details).text = describe(DeviceDetails.read(this))
    }

    override fun onStart() {
        super.onStart()
        val openedAt = Instant.now()
        visibleScope = MainScope().apply {
            launch { app.scanCoordinator.state.collect(::show) }
            launch { app.scanCoordinator.history.collect { showChanges() } }
            launch { app.updateCoordinator.state.collect(::showList) }
            launch { recommendAlerts(openedAt) }
        }
        app.updateCoordinator.startUpdate()
    }

    override fun onStop() {
        visibleScope?.cancel()
        super.onStop()
    }

    private fun open(screen: Class<out LocalizedActivity>) = startActivity(Intent(this, screen))

    /** Only over an earlier result without findings. A new scan or a finding deserves the owner's whole attention. */
    private suspend fun recommendAlerts(openedAt: Instant) {
        val finished = app.scanCoordinator.state.filterIsInstance<ScanState.Finished>().first()
        // Compared by time, because a scan can be too fast for this to see it running.
        val isEarlier = finished.result.finishedAt?.isBefore(openedAt) == true
        if (!isEarlier || finished.result.findings.isNotEmpty() || !app.alertReminder.isDue()) return
        if (app.scanCoordinator.state.value != finished) return
        app.alertReminder.postpone()
        AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(R.string.main_reminder_title)
            .setMessage(R.string.main_reminder_message)
            .setPositiveButton(R.string.main_set_up_alerts) { _, _ -> open(AlertSetupActivity::class.java) }
            .setNegativeButton(R.string.main_reminder_later, null)
            .show()
    }

    private fun show(state: ScanState) {
        val statusText = statusTextFor(state)
        findViewById<View>(R.id.status_bar).setBackgroundColor(getColor(statusText.color))
        findViewById<TextView>(R.id.status_heading).apply {
            setText(statusText.heading)
            setCompoundDrawablesRelativeWithIntrinsicBounds(statusText.icon, 0, 0, 0)
        }
        findViewById<TextView>(R.id.status_message).setText(statusText.message)

        val finished = state as? ScanState.Finished
        showFacts(finished)
        showFindings(finished?.result?.findings.orEmpty())
        showChanges()
        showLastErrorButton()
    }

    private fun showChanges() {
        val history = app.scanCoordinator.history.value
        val changes = history.unseenChanges
        val finished = app.scanCoordinator.state.value as? ScanState.Finished
        val isComplete = finished?.result?.status == ScanStatus.COMPLETE
        val summary = when {
            changes.isNotEmpty() -> summaryOf(changes)

            history.trackedSince == null -> getString(R.string.main_changes_no_start)

            history.trackedSince == finished?.result?.finishedAt -> getString(R.string.main_changes_started)

            // Only a real scan that was compared and saved can support "No new changes".
            finished != null && isComplete && finished.isSaved && !finished.result.isTest ->
                getString(R.string.main_changes_none, format(history.trackedSince))

            else -> getString(R.string.main_changes_since, format(history.trackedSince))
        }
        val warning = when {
            finished == null -> null
            !isComplete -> getString(R.string.main_changes_not_compared)
            !finished.isSaved -> getString(R.string.main_changes_not_saved)
            else -> null
        }
        val paragraphs = listOfNotNull(warning, summary) + changes.asReversed().map(::describe)
        findViewById<TextView>(R.id.app_changes).text = paragraphs.joinToString("\n\n")

        shownChanges = changes

        val markSeen = findViewById<View>(R.id.mark_seen)
        if (changes.isEmpty() && markSeen.isFocused) findViewById<View>(R.id.scan_now).requestFocus()
        markSeen.visibility = if (changes.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun applyDailyScan() {
        val isOn = app.settingsStore.isDailyScanOn
        app.recordFailureOf(if (isOn) DailyScanWorker.schedule(this) else DailyScanWorker.cancel(this))
        findViewById<TextView>(R.id.daily_scan)
            .setText(if (isOn) R.string.main_daily_scan_on else R.string.main_daily_scan_off)
        findViewById<TextView>(R.id.daily_scan_status)
            .setText(if (isOn) R.string.main_daily_on else R.string.main_daily_off)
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
                state.lastCheckedAt?.let { getString(R.string.main_list_last_checked, format(it)) }
                    ?: getString(R.string.main_list_never_checked),
            ).joinToString("\n")
        }
        showLastErrorButton()
    }

    private fun showFacts(finished: ScanState.Finished?) {
        val facts = listOfNotNull(
            finished?.result?.let(::describeCheck),
            finished?.result?.finishedAt?.let { getString(R.string.main_scan_finished, format(it)) },
            if (finished?.isSaved == false) getString(R.string.main_scan_not_saved) else null,
        )
        findViewById<TextView>(R.id.scan_facts).apply {
            visibility = if (facts.isEmpty()) View.GONE else View.VISIBLE
            text = facts.joinToString("\n")
        }
    }

    private fun describeCheck(result: ScanResult): String? = result.databaseVersion?.let { databaseVersion ->
        resources.getQuantityString(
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

    private fun reasonFor(finding: Finding): String = getString(
        if (finding.isHighConfidence) R.string.main_finding_high else R.string.main_finding_review,
        finding.indicator.families.joinToString(),
    )

    private fun evidenceFor(finding: Finding): String {
        val installedPackage = finding.installedPackage
        val origin = getString(
            if (installedPackage.isSystemApp) R.string.main_finding_system_app else R.string.main_finding_user_app,
            installedPackage.versionName ?: getString(R.string.main_finding_unknown_version),
        )
        val reports = finding.indicator.sources.map { getString(R.string.main_finding_source, it.name, it.url) }
        return (listOfNotNull(finding.indicator.note, origin) + reports).joinToString("\n")
    }

    private fun summaryOf(changes: List<AppChange>): String {
        val counts = changes.groupingBy { it.kind }.eachCount()
        return getString(
            R.string.main_changes_summary,
            counts[AppChangeKind.INSTALLED] ?: 0,
            counts[AppChangeKind.UPDATED] ?: 0,
            counts[AppChangeKind.REMOVED] ?: 0,
        )
    }

    private fun describe(change: AppChange): String {
        val oldVersion = change.oldVersion ?: getString(R.string.main_finding_unknown_version)
        val newVersion = change.newVersion ?: getString(R.string.main_finding_unknown_version)
        val name = change.packageName
        val time = format(change.foundAt)
        return when (change.kind) {
            AppChangeKind.INSTALLED -> getString(R.string.main_change_installed, name, newVersion, time)

            AppChangeKind.UPDATED ->
                if (oldVersion == newVersion) {
                    getString(R.string.main_change_rebuilt, name, newVersion, time)
                } else {
                    getString(R.string.main_change_updated, name, newVersion, oldVersion, time)
                }

            AppChangeKind.REMOVED -> getString(R.string.main_change_removed, name, oldVersion, time)
        }
    }

    private fun format(time: Instant): String = dateFormat.format(Date.from(time))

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
