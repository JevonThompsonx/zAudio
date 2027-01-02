package com.jsquared.zaudio.data.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jsquared.zaudio.ZAudioApplication
import kotlinx.coroutines.delay

/**
 * Brings the app back after the system stopped it in the middle of a download. Starting the process is
 * enough: [DownloadManager] continues unfinished downloads when it is created.
 */
class DownloadResumeWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? ZAudioApplication ?: return Result.success()
        val manager = app.container.downloadManager
        // The system gives a worker ten minutes.
        repeat(MAX_SECONDS) {
            if (!manager.hasUnfinished()) return Result.success()
            delay(1_000)
        }
        return Result.retry()
    }

    companion object {
        private const val UNIQUE_NAME = "download-resume"
        private const val MAX_SECONDS = 9 * 60

        fun kick(context: Context) {
            val request = OneTimeWorkRequestBuilder<DownloadResumeWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}
