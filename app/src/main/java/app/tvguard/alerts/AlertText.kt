package app.tvguard.alerts

import android.content.res.Resources
import app.tvguard.R
import app.tvguard.scan.Finding

/** So many findings fit in one Discord message, which holds 2,000 characters. Telegram allows more. */
const val MAX_FINDINGS_PER_ALERT = 5

/** Says what the result screen says, and nothing else about the box than the name the owner gave it. */
class AlertText(private val readResources: () -> Resources, private val readBoxName: () -> String) {
    fun forTest(): String = with(readResources()) {
        paragraphs(heading(R.string.message_test_title), getString(R.string.message_test))
    }

    fun forFindings(findings: List<Finding>): String {
        val realFindings = findings.filterNot { it.isFakeThreat }
        val (title, advice) = when {
            realFindings.any { it.isHighConfidence } -> R.string.message_high_title to R.string.message_high
            realFindings.isNotEmpty() -> R.string.message_review_title to R.string.message_review
            else -> R.string.message_fake_title to R.string.message_fake
        }
        return with(readResources()) {
            paragraphs(heading(title), *findings.map { describe(it) }.toTypedArray(), getString(advice))
        }
    }

    private fun Resources.describe(finding: Finding): String = listOfNotNull(
        finding.installedPackage.name,
        getString(
            if (finding.isHighConfidence) R.string.main_finding_high else R.string.main_finding_review,
            finding.indicator.families.joinToString(),
        ),
        finding.indicator.sources.firstOrNull()?.let { getString(R.string.message_report, it.url) },
    ).joinToString("\n")

    private fun Resources.heading(title: Int): String {
        val boxName = readBoxName()
        return if (boxName.isEmpty()) {
            getString(title)
        } else {
            getString(title) + "\n" +
                getString(R.string.message_box, boxName)
        }
    }

    private fun paragraphs(vararg texts: String) = texts.joinToString("\n\n")
}
