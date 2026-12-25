package app.tvguard.coordinator

import android.app.Application
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

// A plain Application, so that nothing in the real app can start a real WorkManager here.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class AlertRetryWorkerTest {
    private val context = RuntimeEnvironment.getApplication()
    private var isWorthRetrying = false
    private val factory = AlertRetryWorker.factory { isWorthRetrying }

    @Before
    fun startTestWorkManager() {
        val configuration = Configuration.Builder()
            .setExecutor(SynchronousExecutor())
            .setWorkerFactory(factory)
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, configuration)
    }

    @After
    fun closeTestWorkManager() = WorkManagerTestInitHelper.closeWorkDatabase()

    @Test
    fun `planning twice leaves one job, which waits first and asks for no network`() {
        AlertRetryWorker.schedule(context)
        AlertRetryWorker.schedule(context)

        val job = jobs().single { it.state == WorkInfo.State.ENQUEUED }
        assertEquals(15 * 60 * 1_000L, job.initialDelayMillis)
        assertEquals(Constraints.NONE, job.constraints)
    }

    @Test
    fun `stops when nothing is left to retry`() {
        assertEquals(ListenableWorker.Result.success(), runAttempt(0))
    }

    @Test
    fun `tries again a limited number of times`() {
        isWorthRetrying = true

        (0..5).forEach { assertEquals("attempt $it", ListenableWorker.Result.retry(), runAttempt(it)) }
        assertEquals(ListenableWorker.Result.failure(), runAttempt(6))
    }

    @Test
    fun `a planned retry runs after its wait, and a failed one is planned again`() {
        isWorthRetrying = true
        AlertRetryWorker.schedule(context)
        val id = jobs().single().id

        checkNotNull(WorkManagerTestInitHelper.getTestDriver(context)).setInitialDelayMet(id)

        // The job leaves the test's own executor to send, so it ends a moment later.
        val deadline = System.currentTimeMillis() + 5_000
        while (jobs().single().runAttemptCount == 0 && System.currentTimeMillis() < deadline) Thread.sleep(5)
        assertEquals(1, jobs().single().runAttemptCount)
        assertTrue(jobs().single().state in setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING))
    }

    private fun jobs(): List<WorkInfo> =
        WorkManager.getInstance(context).getWorkInfosByTag(AlertRetryWorker::class.java.name).get()

    private fun runAttempt(attempt: Int): ListenableWorker.Result = runBlocking {
        TestListenableWorkerBuilder<AlertRetryWorker>(context)
            .setWorkerFactory(factory)
            .setRunAttemptCount(attempt)
            .build()
            .doWork()
    }
}
