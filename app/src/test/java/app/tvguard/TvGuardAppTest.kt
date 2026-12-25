package app.tvguard

import android.Manifest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import app.tvguard.alerts.Channel
import app.tvguard.alerts.SendResult
import app.tvguard.coordinator.AlertRetryWorker
import app.tvguard.coordinator.DailyScanWorker
import app.tvguard.coordinator.ScanState
import app.tvguard.coordinator.UpdateStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** The real app with its real key. The network is replaced by the file that boxes download, and alerts are kept. */
class PublishedListApp : TvGuardApp() {
    val sentAlerts: MutableList<String> = Collections.synchronizedList(mutableListOf())
    var answerToAlerts = SendResult.SENT
    private val alertKey = KeyGenerator.getInstance("AES").generateKey()

    override fun downloadThreatDatabase(): ByteArray = File("../threat-db/threat-db.signed").readBytes()

    override fun loadAlertKey(): SecretKey = alertKey

    override fun sendAlert(channel: Channel, secret: String, text: String): SendResult {
        sentAlerts += text
        return answerToAlerts
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = PublishedListApp::class, sdk = [30])
class TvGuardAppTest {
    @Test
    fun `accepts the published list`() {
        val coordinator = (RuntimeEnvironment.getApplication() as TvGuardApp).updateCoordinator
        coordinator.startUpdate()

        val state = runBlocking {
            withTimeout(10_000) { coordinator.state.first { it.status != UpdateStatus.CHECKING } }
        }
        assertEquals(UpdateStatus.CURRENT, state.status)
    }

    @Test
    fun `the scheduled job checks the list, scans, and saves the result`() {
        val app = RuntimeEnvironment.getApplication() as TvGuardApp
        shadowOf(app).grantPermissions(Manifest.permission.QUERY_ALL_PACKAGES)

        WorkManagerTestInitHelper.initializeTestWorkManager(app, app.workManagerConfiguration)
        DailyScanWorker.schedule(app)
        runBlocking { withTimeout(10_000) { app.scanCoordinator.state.first { it is ScanState.Finished } } }

        assertEquals(UpdateStatus.CURRENT, app.updateCoordinator.state.value.status)
        assertTrue((app.scanCoordinator.state.value as ScanState.Finished).isSaved)
        assertNotNull(app.scanCoordinator.history.value.trackedSince)
        WorkManagerTestInitHelper.closeWorkDatabase()
    }

    @Test
    fun `an alert that fails after a scan is sent by the planned retry`() {
        val app = RuntimeEnvironment.getApplication() as PublishedListApp
        shadowOf(app).grantPermissions(Manifest.permission.QUERY_ALL_PACKAGES)
        WorkManagerTestInitHelper.initializeTestWorkManager(app, app.workManagerConfiguration)
        app.telegramAlerts.saveTyped(listOf("123456:made-up", "987654321"))
        awaitTrue { app.telegramAlerts.state.value.isSetUp == true }

        app.answerToAlerts = SendResult.UNREACHABLE
        runBlocking { app.scanCoordinator.startTestScan().join() }
        val planned = { WorkManager.getInstance(app).getWorkInfosByTag(AlertRetryWorker::class.java.name).get() }
        awaitTrue { planned().size == 1 }
        assertEquals(1, app.sentAlerts.size)

        app.answerToAlerts = SendResult.SENT
        checkNotNull(WorkManagerTestInitHelper.getTestDriver(app)).setInitialDelayMet(planned().single().id)
        awaitTrue { planned().single().state == WorkInfo.State.SUCCEEDED }
        assertEquals(2, app.sentAlerts.size)
        assertTrue("fake threat" in app.sentAlerts.last())
        WorkManagerTestInitHelper.closeWorkDatabase()
    }

    private fun awaitTrue(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(5)
        assertTrue("timed out", condition())
    }

    @Test
    fun `storage that WorkManager cannot use is recorded instead of crashing the app`() {
        val app = RuntimeEnvironment.getApplication() as TvGuardApp

        val handler = checkNotNull(app.workManagerConfiguration.initializationExceptionHandler)
        handler.accept(IllegalStateException("example: storage is full"))

        assertTrue("storage is full" in checkNotNull(app.lastErrorStore.read()))
    }
}
