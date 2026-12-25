package app.tvguard.alerts

import app.tvguard.scan.Finding
import app.tvguard.scan.ScanResult
import app.tvguard.scan.ScanStatus
import app.tvguard.scan.mapObjects
import app.tvguard.scan.readStored
import app.tvguard.scan.toFinding
import app.tvguard.scan.toJson
import app.tvguard.scan.toJsonArray
import app.tvguard.scan.writeStored
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A finding, and the channels that confirmed an alert about it. */
data class QueuedAlert(val finding: Finding, val sentTo: Set<Channel> = emptySet())

/**
 * Keeps what the latest scans found and who was told, in [file]. What a channel was not told yet is waiting for it.
 * A change that cannot be written throws IOException, but still counts until the app closes.
 */
class AlertQueueStore(private val file: File, private val recordError: (Exception) -> Unit) {
    private var alerts: List<QueuedAlert>? = null

    @Synchronized
    fun read(): List<QueuedAlert> = alerts ?: load().also { alerts = it }

    fun waitingFor(channel: Channel): List<Finding> = read().filter { channel !in it.sentTo }.map { it.finding }

    /** After a complete scan, whatever it did not find is dropped. Any other scan may have missed something. */
    @Synchronized
    fun record(result: ScanResult) {
        val known = read()
        val foundNames = result.findings.map { it.installedPackage.name }
        val notFound = known.filterNot { it.finding.installedPackage.name in foundNames }
        val found = result.findings.map { finding ->
            known.find { it.finding.saysTheSameAs(finding) }?.copy(finding = finding) ?: QueuedAlert(finding)
        }
        change(if (result.status == ScanStatus.COMPLETE) found else notFound + found)
    }

    @Synchronized
    fun markSent(channel: Channel, findings: List<Finding>) = change(
        read().map { alert ->
            val isSent = findings.any { it.saysTheSameAs(alert.finding) }
            if (isSent) alert.copy(sentTo = alert.sentTo + channel) else alert
        },
    )

    /** Everything found is waiting for [channel] again. */
    @Synchronized
    fun forget(channel: Channel) = change(read().map { it.copy(sentTo = it.sentTo - channel) })

    private fun change(newAlerts: List<QueuedAlert>) {
        if (newAlerts == alerts) return
        alerts = newAlerts
        writeStored(file, FORMAT_VERSION, JSONObject().put(ALERTS_KEY, newAlerts.toJsonArray { it.toJson() }))
    }

    private fun load(): List<QueuedAlert> = readStored(file, FORMAT_VERSION, recordError) { content ->
        content.getJSONArray(ALERTS_KEY).mapObjects { it.toQueuedAlert() }
    }.orEmpty()

    private fun QueuedAlert.toJson() = JSONObject()
        .put(FINDING_KEY, finding.toJson())
        .put(SENT_TO_KEY, JSONArray(sentTo.map { it.name }))

    private fun JSONObject.toQueuedAlert(): QueuedAlert {
        val names = getJSONArray(SENT_TO_KEY)
        return QueuedAlert(
            finding = getJSONObject(FINDING_KEY).toFinding(),
            sentTo = List(names.length()) { Channel.valueOf(names.getString(it)) }.toSet(),
        )
    }

    // A newer malware list, or an update of the app, is not worth another alert.
    private fun Finding.saysTheSameAs(other: Finding) = installedPackage.name == other.installedPackage.name &&
        indicator.confidence == other.indicator.confidence &&
        indicator.families.toSet() == other.indicator.families.toSet()

    private companion object {
        const val FORMAT_VERSION = 1
        const val ALERTS_KEY = "alerts"
        const val FINDING_KEY = "finding"
        const val SENT_TO_KEY = "sentTo"
    }
}
