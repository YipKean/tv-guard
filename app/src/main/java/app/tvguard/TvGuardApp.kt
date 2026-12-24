package app.tvguard

import android.app.Application
import android.os.SystemClock
import android.util.Log
import app.tvguard.coordinator.ScanCoordinator
import app.tvguard.coordinator.UpdateCoordinator
import app.tvguard.device.PackageInventory
import app.tvguard.diagnostics.LastErrorStore
import app.tvguard.threatdb.ThreatDatabaseDownloader
import app.tvguard.threatdb.ThreatDatabaseParser
import app.tvguard.threatdb.ThreatDatabaseStore
import app.tvguard.threatdb.ThreatDatabaseVerifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.io.IOException
import java.security.PublicKey
import java.time.Instant

open class TvGuardApp : Application() {
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val lastErrorStore by lazy {
        LastErrorStore(File(filesDir, "last-error.txt"), BuildConfig.VERSION_NAME, Instant::now)
    }

    val scanCoordinator by lazy {
        ScanCoordinator(
            loadDatabase = threatDatabaseStore::load,
            readInventory = PackageInventory(this)::read,
            recordError = ::recordError,
            currentTimeInMillis = SystemClock::elapsedRealtime,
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

    // Screen tests replace these two, so that they never use the network or need the real private key.
    protected open fun downloadThreatDatabase(): ByteArray =
        ThreatDatabaseDownloader(THREAT_DATABASE_ADDRESS).download()

    protected open fun readSigningKey(): PublicKey =
        ThreatDatabaseVerifier.readPublicKey(readAsset("threat-db-key.pub"))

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
