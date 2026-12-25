package app.tvguard

import android.app.Application
import android.content.res.Resources
import android.os.SystemClock
import android.util.Log
import androidx.work.Configuration
import androidx.work.DelegatingWorkerFactory
import androidx.work.Operation
import androidx.work.await
import app.tvguard.alerts.AlertKey
import app.tvguard.alerts.AlertQueueStore
import app.tvguard.alerts.AlertSender
import app.tvguard.alerts.AlertText
import app.tvguard.alerts.Channel
import app.tvguard.alerts.SecretStore
import app.tvguard.alerts.SendResult
import app.tvguard.alerts.SetupPage
import app.tvguard.coordinator.AlertCoordinator
import app.tvguard.coordinator.AlertDelivery
import app.tvguard.coordinator.AlertReminder
import app.tvguard.coordinator.AlertRetryWorker
import app.tvguard.coordinator.DailyScanWorker
import app.tvguard.coordinator.ScanCoordinator
import app.tvguard.coordinator.UpdateCoordinator
import app.tvguard.coordinator.runDailyScan
import app.tvguard.device.LocalAddress
import app.tvguard.device.PackageInventory
import app.tvguard.diagnostics.LastErrorStore
import app.tvguard.scan.AppHistoryStore
import app.tvguard.scan.ScanResultStore
import app.tvguard.settings.SettingsStore
import app.tvguard.settings.inLanguage
import app.tvguard.threatdb.ThreatDatabaseDownloader
import app.tvguard.threatdb.ThreatDatabaseParser
import app.tvguard.threatdb.ThreatDatabaseStore
import app.tvguard.threatdb.ThreatDatabaseVerifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.security.PublicKey
import java.time.Instant
import javax.crypto.SecretKey

open class TvGuardApp :
    Application(),
    Configuration.Provider {
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val lastErrorStore by lazy {
        LastErrorStore(File(filesDir, "last-error.txt"), BuildConfig.VERSION_NAME, Instant::now)
    }

    val settingsStore by lazy { SettingsStore(this) }

    val scanCoordinator by lazy {
        ScanCoordinator(
            loadDatabase = threatDatabaseStore::load,
            readInventory = PackageInventory(this)::read,
            resultStore = ScanResultStore(File(filesDir, "scan-result.json"), ::recordError),
            historyStore = AppHistoryStore(File(filesDir, "app-history.json"), ::recordError),
            sendAlerts = alertDelivery::deliver,
            recordError = ::recordError,
            currentTimeInMillis = SystemClock::elapsedRealtime,
            now = Instant::now,
            scope = backgroundScope,
        )
    }

    val updateCoordinator by lazy {
        UpdateCoordinator(
            download = ::downloadThreatDatabase,
            store = threatDatabaseStore,
            recordError = ::recordError,
            now = Instant::now,
            scope = backgroundScope,
        )
    }

    val discordAlerts by lazy { alertCoordinatorFor(Channel.DISCORD) }

    val telegramAlerts by lazy { alertCoordinatorFor(Channel.TELEGRAM) }

    private val alertSecretStores by lazy {
        Channel.entries.associateWith { SecretStore(File(filesDir, it.fileName), ::loadAlertKey, ::recordError) }
    }

    private val alertDelivery by lazy {
        AlertDelivery(
            queue = AlertQueueStore(File(filesDir, "alert-queue.json"), ::recordError),
            secretStores = alertSecretStores,
            send = ::sendAlert,
            texts = AlertText(::readResources, settingsStore::boxName),
            planRetry = { recordFailureOf(AlertRetryWorker.schedule(this)) },
            recordError = ::recordError,
        )
    }

    val alertReminder by lazy {
        AlertReminder(
            settings = settingsStore,
            isAnyChannelSetUp = { alertSecretStores.values.any { it.read() != null } },
            now = Instant::now,
        )
    }

    /** For texts outside a screen. Read each time, because the owner can change the language. */
    private fun readResources(): Resources = inLanguage(settingsStore.language).resources

    private fun alertCoordinatorFor(channel: Channel) = AlertCoordinator(
        channel = channel,
        secretStore = alertSecretStores.getValue(channel),
        delivery = alertDelivery,
        phonePages = SetupPage(channel, ::readResources),
        readLocalAddress = ::readLocalAddress,
        recordError = ::recordError,
        scope = backgroundScope,
    )

    /** Android asks for this when a job is due, even if no screen was opened. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory())
            // Without this, WorkManager crashes the app when the storage is full, and no scan is possible.
            .setInitializationExceptionHandler { recordError(it) }
            .build()

    private fun workerFactory() = DelegatingWorkerFactory().apply {
        addFactory(DailyScanWorker.factory { runDailyScan(updateCoordinator, scanCoordinator) })
        addFactory(AlertRetryWorker.factory(alertDelivery::sendWaiting))
    }

    /** WorkManager plans and cancels in the background and reports a failure only to whoever waits for it. */
    fun recordFailureOf(operation: Operation) {
        backgroundScope.launch {
            try {
                operation.await()
            } catch (e: Exception) {
                recordError(e)
            }
        }
    }

    private val threatDatabaseStore by lazy {
        ThreatDatabaseStore(
            folder = filesDir,
            readBundled = { ThreatDatabaseParser.parse(readAsset("threat-db.json")) },
            verifier = ThreatDatabaseVerifier(readSigningKey()),
            recordError = ::recordError,
        )
    }

    override fun onCreate() {
        super.onCreate()
        val systemHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            recordError(error)
            systemHandler?.uncaughtException(thread, error)
        }
    }

    // Screen tests replace these, so that they never use the network, the real private key, or Android's key store.
    protected open fun downloadThreatDatabase(): ByteArray =
        ThreatDatabaseDownloader(THREAT_DATABASE_ADDRESS).download()

    protected open fun readSigningKey(): PublicKey =
        ThreatDatabaseVerifier.readPublicKey(readAsset("threat-db-key.pub"))

    protected open fun loadAlertKey(): SecretKey = AlertKey.load()

    protected open fun readLocalAddress(): InetAddress? = LocalAddress.read()

    protected open fun sendAlert(channel: Channel, secret: String, text: String): SendResult =
        AlertSender(::recordError).send(channel.requestFor(secret, text))

    private fun readAsset(name: String): String = assets.open(name).bufferedReader().use { it.readText() }

    private fun recordError(error: Throwable) {
        Log.e(LOG_TAG, "Recorded as the last error", error)
        try {
            lastErrorStore.record(error)
        } catch (e: IOException) {
            Log.e(LOG_TAG, "Could not save the last error", e)
        }
    }

    private companion object {
        const val LOG_TAG = "TvGuard"
        const val THREAT_DATABASE_ADDRESS =
            "https://raw.githubusercontent.com/YipKean/tv-guard/main/threat-db/threat-db.signed"
    }
}
