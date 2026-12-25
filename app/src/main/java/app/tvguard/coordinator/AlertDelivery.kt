package app.tvguard.coordinator

import app.tvguard.alerts.AlertQueueStore
import app.tvguard.alerts.AlertText
import app.tvguard.alerts.Channel
import app.tvguard.alerts.MAX_FINDINGS_PER_ALERT
import app.tvguard.alerts.SecretStore
import app.tvguard.alerts.SendResult
import app.tvguard.scan.ScanResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How many findings the latest scans know, and how many of them a channel was not told about. */
data class AlertCounts(val found: Int = 0, val waiting: Int = 0)

/**
 * Sends each new finding once to every channel that is set up. A channel that fails holds up no other one, and its
 * findings keep waiting: for [planRetry] if it may work later, and for the next scan in any case.
 */
class AlertDelivery(
    private val queue: AlertQueueStore,
    private val secretStores: Map<Channel, SecretStore>,
    private val send: (channel: Channel, secret: String, text: String) -> SendResult,
    private val texts: AlertText,
    private val planRetry: () -> Unit,
    private val recordError: (Exception) -> Unit,
) {
    // One at a time, or two runs would both send what is waiting.
    private val lock = Mutex()

    suspend fun deliver(result: ScanResult) {
        attempt { queue.record(result) }
        if (sendWaiting()) attempt(planRetry)
    }

    /** True if something is still waiting and may work later. */
    suspend fun sendWaiting(): Boolean = lock.withLock {
        secretStores.keys.map(::sendWaitingTo).any { it?.canRetry == true }
    }

    /** Tells [channel] about everything found, even if it was told before. Null if there was nothing to send. */
    suspend fun startOver(channel: Channel): SendResult? {
        val result = lock.withLock {
            attempt { queue.forget(channel) }
            sendWaitingTo(channel)
        }
        if (result?.canRetry == true) attempt(planRetry)
        return result
    }

    /** Null if [channel] is not set up. */
    fun sendTest(channel: Channel): SendResult? =
        secretStores.getValue(channel).read()?.let { send(channel, it, texts.forTest()) }

    fun countsFor(channel: Channel) = AlertCounts(queue.read().size, queue.waitingFor(channel).size)

    private fun sendWaitingTo(channel: Channel): SendResult? {
        val waiting = queue.waitingFor(channel)
        if (waiting.isEmpty()) return null
        val secret = secretStores.getValue(channel).read() ?: return null
        waiting.chunked(MAX_FINDINGS_PER_ALERT).forEach { findings ->
            val result = send(channel, secret, texts.forFindings(findings))
            if (result != SendResult.SENT) return result
            attempt { queue.markSent(channel, findings) }
        }
        return SendResult.SENT
    }

    private fun attempt(step: () -> Unit) = try {
        step()
    } catch (e: Exception) {
        recordError(e)
    }
}
