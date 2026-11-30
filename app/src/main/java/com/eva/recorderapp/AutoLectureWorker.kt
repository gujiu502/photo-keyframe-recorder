package com.eva.recorderapp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.hilt.work.HiltWorker
import androidx.work.*
import com.eva.database.LectureVideoExporter
import com.eva.database.SessionStore
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Only sessions created after this version first runs; do not process existing history. */
internal class NewLectureJobs(private val context: Context) {
    val prefs = context.getSharedPreferences("new_lecture_jobs", Context.MODE_PRIVATE)
    val cutoff: Long = synchronized(NewLectureJobs::class.java) {
        prefs.getLong("cutoff", 0L).takeIf { it > 0 } ?: System.currentTimeMillis().also {
            check(prefs.edit().putLong("cutoff", it).commit())
        }
    }
    fun enqueueVideo(id: String) {
        if (prefs.getBoolean("video_$id", false)) return
        WorkManager.getInstance(context).enqueueUniqueWork("local-video-$id", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<AutoLectureWorker>().setInputData(workDataOf("id" to id)).build())
    }
}

@HiltWorker
class AutoLectureWorker @AssistedInject constructor(@Assisted context: Context, @Assisted params: WorkerParameters,
    private val sessions: SessionStore, private val exporter: LectureVideoExporter) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString("id") ?: return@withContext Result.failure()
        val jobs = NewLectureJobs(applicationContext)
        val session = sessions.dao.session(id) ?: return@withContext Result.success()
        if (session.startedAt < jobs.cutoff || session.status != "COMPLETE" || jobs.prefs.getBoolean("video_$id", false)) return@withContext Result.success()
        if (sessions.activeId.value != null) return@withContext Result.retry()
        val recordingId = session.recordingId ?: return@withContext Result.failure()
        val source = session.exportUri?.let(Uri::parse) ?: return@withContext Result.failure()
        val resolver = applicationContext.contentResolver
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val course = session.courseName.replace(Regex("[^\\p{L}\\p{N} _-]"), "_").take(45).ifBlank { "未分類" }
        val relative = "Movies/課程錄音/$course/"
        val name = "lecture-$id.mp4"
        var destination: Uri? = null
        jobs.prefs.edit().putString("status", "正在背景儲存 MP4；原始音訊已保存").apply()
        try {
            setForeground(lectureForeground(applicationContext, id, true))
            // A previous successful publication may have preceded the preferences transaction.
            val existing = resolver.query(collection, arrayOf(MediaStore.Video.Media._ID),
                "${MediaStore.Video.Media.DISPLAY_NAME}=? AND ${MediaStore.Video.Media.RELATIVE_PATH}=? AND ${MediaStore.Video.Media.IS_PENDING}=0",
                arrayOf(name, relative), null)?.use { it.moveToFirst() } == true
            if (!existing) {
                val target = requireNotNull(resolver.insert(collection, ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, name)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, relative)
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }))
                destination = target
                exporter.export(target, source, recordingId, session.fileName ?: "錄音")
                check(resolver.update(target, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null) == 1)
                destination = null
            }
            jobs.prefs.edit().putBoolean("video_$id", true).remove("video_error_$id").putString("status", "MP4 已儲存至 Movies/課程錄音").commit()
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            jobs.prefs.edit().putBoolean("video_error_$id", true).putString("status", "MP4 匯出未完成，原始音訊已保存，可從錄音列表手動匯出").apply()
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        } finally {
            destination?.let { uri -> runCatching { resolver.delete(uri, null, null) } }
        }
    }
}

internal fun lectureForeground(context: Context, id: String, video: Boolean): ForegroundInfo {
    val channel = "lecture-background-v1"
    context.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(channel, "錄音保存與備份", NotificationManager.IMPORTANCE_LOW))
    val notification = NotificationCompat.Builder(context, channel)
        .setSmallIcon(android.R.drawable.stat_sys_upload)
        .setContentTitle(if (video) "正在儲存課程 MP4" else "正在備份新錄音至私人庫")
        .setContentText("原始錄音已保存在手機")
        .setOngoing(true).setOnlyAlertOnce(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
    val type = if (video && Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
    return ForegroundInfo((id.hashCode() and 0x1fffffff) + if (video) 0x20000000 else 0x40000000, notification, type)
}
