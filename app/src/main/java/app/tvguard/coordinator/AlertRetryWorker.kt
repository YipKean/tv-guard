package app.tvguard.coordinator

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration

/** Tries again to send the alerts that are waiting. [sendWaiting] says whether another try may help. */
class AlertRetryWorker(
    context: Context,
    parameters: WorkerParameters,
    private val sendWaiting: suspend () -> Boolean,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val isWorthRetrying = withContext(Dispatchers.IO) { sendWaiting() }
        return when {
            !isWorthRetrying -> Result.success()

            runAttemptCount + 1 < MAX_ATTEMPTS -> Result.retry()

            // The next scan sends them again.
            else -> Result.failure()
        }
    }

    companion object {
        /** With the waits below, the last attempt is about 18 hours after the first one failed. */
        const val MAX_ATTEMPTS = 7
        private const val WORK_NAME = "alert-retry"
        private val FIRST_WAIT = Duration.ofMinutes(15)

        // Doubles after each attempt, up to WorkManager's limit of 5 hours.
        private val NEXT_WAIT = Duration.ofMinutes(30)

        /**
         * Starts counting again if a retry is already planned. It does not ask for a network: Android then wants one
         * that reached Google's test address, which a blocked address would prevent forever.
         */
        fun schedule(context: Context): Operation {
            val request = OneTimeWorkRequestBuilder<AlertRetryWorker>()
                .setInitialDelay(FIRST_WAIT)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, NEXT_WAIT)
                .build()
            return WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun factory(sendWaiting: suspend () -> Boolean): WorkerFactory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker? {
                if (workerClassName != AlertRetryWorker::class.java.name) return null
                return AlertRetryWorker(appContext, workerParameters, sendWaiting)
            }
        }
    }
}
