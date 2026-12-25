package com.nexlock.agent.service

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nexlock.agent.data.storage.TokenManager
import java.util.concurrent.TimeUnit

/** Persists each Firebase wake-up until Android can run the command check. */
class CommandSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val deviceToken = TokenManager(applicationContext).getDeviceToken()
        if (deviceToken.isNullOrBlank()) return Result.success()

        return when {
            CommandSync.fetchExecuteAck(applicationContext, deviceToken) -> Result.success()
            runAttemptCount < MAX_ATTEMPTS - 1 -> Result.retry()
            else -> Result.failure()
        }
    }

    companion object {
        private const val MAX_ATTEMPTS = 3

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<CommandSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)

            // Earlier Android releases require a foreground notification for expedited work.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                request.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }

            // A later push may arrive after an active worker fetched its list. Keep that wake-up.
            WorkManager.getInstance(context).enqueue(request.build())
        }
    }
}
