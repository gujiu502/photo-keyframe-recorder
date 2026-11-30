package com.eva.recorderapp

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Old queued work can survive an APK upgrade. Keep its class as a local no-op; no upload path exists. */
class GitHubLectureBackup(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = Result.success()
}
