package app.tvguard.ui

import app.tvguard.R
import app.tvguard.coordinator.ScanState
import app.tvguard.coordinator.UpdateStatus
import app.tvguard.scan.ScanProblem
import app.tvguard.scan.ScanResult
import app.tvguard.scan.Verdict

/** The heading, explanation and colour for each state, and a picture for the heading. All values are resource IDs. */
class StatusText(val heading: Int, val message: Int, val color: Int, val icon: Int = NO_ICON)

private const val NO_ICON = 0

fun statusTextFor(state: ScanState): StatusText = when (state) {
    ScanState.NotScanned ->
        StatusText(R.string.main_not_scanned_heading, R.string.main_not_scanned_message, R.color.status_neutral)

    ScanState.Running ->
        StatusText(R.string.main_running_heading, R.string.main_running_message, R.color.status_neutral)

    is ScanState.Finished -> statusTextFor(state.result)
}

fun messageFor(status: UpdateStatus): Int = when (status) {
    UpdateStatus.CHECKING -> R.string.main_list_checking
    UpdateStatus.CURRENT -> R.string.main_list_current
    UpdateStatus.UPDATED -> R.string.main_list_updated
    UpdateStatus.UNREACHABLE -> R.string.main_list_unreachable
    UpdateStatus.REJECTED -> R.string.main_list_rejected
}

private fun statusTextFor(result: ScanResult): StatusText = when (result.verdict) {
    Verdict.NO_KNOWN_THREATS ->
        StatusText(
            R.string.main_no_known_threats_heading,
            R.string.main_no_known_threats_message,
            R.color.status_ok,
            R.drawable.ic_tick,
        )

    Verdict.SUSPICIOUS ->
        StatusText(R.string.main_suspicious_heading, R.string.main_suspicious_message, R.color.status_danger)

    Verdict.NEEDS_REVIEW ->
        StatusText(R.string.main_needs_review_heading, R.string.main_needs_review_message, R.color.status_review)

    Verdict.INCOMPLETE ->
        StatusText(R.string.main_incomplete_heading, R.string.main_incomplete_message, R.color.status_review)

    Verdict.TEST_PASSED ->
        StatusText(R.string.main_test_passed_heading, R.string.main_test_passed_message, R.color.status_neutral)

    Verdict.TEST_FAILED ->
        StatusText(R.string.main_test_failed_heading, R.string.main_test_failed_message, R.color.status_danger)

    Verdict.UNAVAILABLE -> unavailableText(result.problem)
}

private fun unavailableText(problem: ScanProblem?): StatusText = if (problem == ScanProblem.DATABASE_UNUSABLE) {
    StatusText(
        R.string.main_database_unusable_heading,
        R.string.main_database_unusable_message,
        R.color.status_danger,
    )
} else {
    StatusText(
        R.string.main_inventory_unreadable_heading,
        R.string.main_inventory_unreadable_message,
        R.color.status_danger,
    )
}
