package app.tvguard.coordinator

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.Constraints
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Duration

/** Stands for any worker that the factory does not know. */
class OtherWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result = Result.success()
}

// A plain Application, so that nothing in the real app can start a real WorkManager here.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30])
class DailyScanWorkerTest {
    private val context = RuntimeEnvironment.getApplication()
    private var runs = 0
    private var failure: Exception? = null
    private val factory = DailyScanWorker.factory {
        runs++
        failure?.let { throw it }
    }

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
    fun `scheduling twice leaves one job, which has run once`() {
        DailyScanWorker.schedule(context)
        val first = jobs().single()
        DailyScanWorker.schedule(context)

        assertEquals(first.id, jobs().single().id)
        assertEquals(1, runs)
    }

    @Test
    fun `the job repeats every 24 hours and waits for nothing`() {
        DailyScanWorker.schedule(context)

        val job = jobs().single()
        assertEquals(Duration.ofHours(24).toMillis(), job.periodicityInfo?.repeatIntervalMillis)
        assertEquals(Constraints.NONE, job.constraints)
    }

    @Test
    fun `cancelling ends the job, and scheduling again starts a new one`() {
        DailyScanWorker.schedule(context)
        val first = jobs().single()

        DailyScanWorker.cancel(context)
        assertEquals(WorkInfo.State.CANCELLED, jobs().single().state)

        DailyScanWorker.schedule(context)
        val second = jobs().single { it.id != first.id }
        assertEquals(WorkInfo.State.ENQUEUED, second.state)
    }

    @Test
    fun `a run does one daily scan and succeeds`() {
        assertEquals(ListenableWorker.Result.success(), runWorkerDirectly())
        assertEquals(1, runs)
    }

    @Test
    fun `a failed run reports failure`() {
        failure = IllegalStateException("example failure")

        assertEquals(ListenableWorker.Result.failure(), runWorkerDirectly())
    }

    @Test
    fun `a failed run does not stop the next day's run`() {
        failure = IllegalStateException("example failure")
        DailyScanWorker.schedule(context)
        val job = jobs().single()
        assertEquals(WorkInfo.State.ENQUEUED, job.state)

        checkNotNull(WorkManagerTestInitHelper.getTestDriver(context)).setPeriodDelayMet(job.id)

        assertEquals(2, runs)
        assertEquals(WorkInfo.State.ENQUEUED, jobs().single().state)
    }

    @Test
    fun `a cancelled run stays cancelled`() {
        failure = CancellationException("stopped")

        assertThrows(CancellationException::class.java) { runWorkerDirectly() }
    }

    @Test
    fun `the factory leaves other workers to WorkManager`() {
        val worker = TestListenableWorkerBuilder<OtherWorker>(context).setWorkerFactory(factory).build()

        assertEquals(OtherWorker::class.java, worker.javaClass)
    }

    private fun jobs(): List<WorkInfo> =
        WorkManager.getInstance(context).getWorkInfosByTag(DailyScanWorker::class.java.name).get()

    private fun runWorkerDirectly(): ListenableWorker.Result = runBlocking {
        TestListenableWorkerBuilder<DailyScanWorker>(context).setWorkerFactory(factory).build().doWork()
    }
}
