package app.tvguard.coordinator

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.Operation
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import java.time.Duration

/** The job Android runs about once a day. What a daily scan does is passed in. */
class DailyScanWorker(context: Context, parameters: WorkerParameters, private val runDailyScan: suspend () -> Unit) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        runDailyScan()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        // runDailyScan records its own errors. A periodic job that fails still runs again the next day.
        Result.failure()
    }

    companion object {
        private const val WORK_NAME = "daily-scan"

        /** Safe to call every time the app opens: a job that is already waiting keeps its time. */
        fun schedule(context: Context): Operation {
            val request = PeriodicWorkRequestBuilder<DailyScanWorker>(Duration.ofHours(24)).build()
            return WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context): Operation = WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)

        fun factory(runDailyScan: suspend () -> Unit): WorkerFactory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker? {
                if (workerClassName != DailyScanWorker::class.java.name) return null
                return DailyScanWorker(appContext, workerParameters, runDailyScan)
            }
        }
    }
}
