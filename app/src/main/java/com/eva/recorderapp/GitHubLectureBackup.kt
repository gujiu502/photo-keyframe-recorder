package com.eva.recorderapp

import android.content.Context
import android.net.Uri
import androidx.hilt.work.HiltWorker
import androidx.work.*
import com.eva.cloud.GitHubCredentials
import com.eva.cloud.GitHubHttpError
import com.eva.cloud.PrivateGitHub
import com.eva.cloud.sha256
import com.eva.database.LectureExporter
import com.eva.database.RecorderDataBase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

internal class GitHubBackupConfig(private val context: Context) {
    val prefs = context.getSharedPreferences("github_lecture_backup", Context.MODE_PRIVATE)
    val keys = GitHubCredentials(context, GitHubCredentials.Purpose.BACKUP)
    val repo get() = prefs.getString("repo", "").orEmpty()
    val repoId get() = prefs.getLong("repoId", 0)
    val enabled get() = repoId > 0 && keys.configured() && prefs.getBoolean("enabled", false)
    fun configure(name: String, key: String) {
        require(PrivateGitHub.validRepo(name) && !name.equals(PrivateGitHub.UPDATE_REPO, true)) { "請選擇獨立的私人備份庫" }
        check(repoId == 0L || repo.equals(name, true)) { "為避免將佇列傳到其他儲存庫，已綁定的備份庫不可直接切換" }
        require(GitHubCredentials.valid(key.trim()))
        val update = GitHubCredentials(context, GitHubCredentials.Purpose.UPDATE)
        if (update.configured()) check(update.read() != key.trim())
        val id = PrivateGitHub(name, key.trim()).requirePrivate(repoId.takeIf { it > 0 }, independent = true)
        keys.save(key)
        check(prefs.edit().putString("repo", name).putLong("repoId", id).putBoolean("enabled", true).commit())
    }
    fun pause() {
        prefs.edit().putBoolean("enabled", false).commit()
        WorkManager.getInstance(context).cancelAllWorkByTag("github-lecture-backup")
    }
    fun enqueue(id: String) {
        if (!enabled || prefs.getBoolean("done_$id", false)) return
        WorkManager.getInstance(context).enqueueUniqueWork("github-backup-$id", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<GitHubLectureBackup>().setInputData(workDataOf("id" to id))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag("github-lecture-backup").build())
    }
}

@HiltWorker
class GitHubLectureBackup @AssistedInject constructor(@Assisted context: Context, @Assisted params: WorkerParameters,
    private val db: RecorderDataBase, private val exporter: LectureExporter) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString("id") ?: return@withContext Result.failure()
        val config = GitHubBackupConfig(applicationContext)
        val session = db.sessionDao().session(id) ?: return@withContext Result.success()
        if (session.startedAt < NewLectureJobs(applicationContext).cutoff || session.status != "COMPLETE" || config.prefs.getBoolean("done_$id", false) || !config.enabled) return@withContext Result.success()
        if (db.sessionDao().recordingBusy()) return@withContext Result.retry()
        val repoId = config.repoId
        try {
            check(UUID.fromString(id).toString() == id)
            setForeground(lectureForeground(applicationContext, id, false))
            config.prefs.edit().putString("status", "備份中（本機錄音已保存）").apply()
            val client = PrivateGitHub(config.repo, config.keys.read())
            client.requirePrivate(repoId, independent = true)
            val dir = File(applicationContext.noBackupFilesDir, "github-lecture-queue").apply { mkdirs() }
            val file = File(dir, "$id.zip")
            if (!file.exists()) {
                val temp = File(dir, "$id.tmp")
                try {
                    exporter.exportStream(temp.outputStream(), Uri.parse(requireNotNull(session.exportUri)), session.recordingId, id, session.fileName ?: "錄音")
                    check(temp.length() > 0 && temp.renameTo(file))
                } finally { temp.delete() }
            }
            val courseKey = sha256 { session.courseName.trim().byteInputStream() }
            val tag = "lecture-$id"
            val description = "PhotoKeyframeRecorder backup; course=$courseKey"
            val assetName = "$courseKey-$id.zip"
            val release = try { client.json("/releases/tags/$tag") } catch (e: GitHubHttpError) {
                if (e.code != 404) throw e
                check(config.enabled && config.repoId == repoId)
                client.requirePrivate(repoId, independent = true)
                client.json("/releases", JSONObject().put("tag_name", tag).put("name", tag).put("body", description).put("draft", false).put("prerelease", false))
            }
            check(release.getString("tag_name") == tag && release.getString("name") == tag && release.getString("body") == description && !release.getBoolean("draft"))
            val expectedDigest = "sha256:${sha256 { file.inputStream() }}"
            val assets = release.getJSONArray("assets")
            val existing = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name") == assetName }
            fun verify(asset: JSONObject) = check(PrivateGitHub.matchesBackupAsset(asset.getString("state"), asset.getLong("size"), file.length(), asset.optString("digest"), expectedDigest)) { "備份附件校驗不符，已保留本機資料，未覆蓋遠端" }
            if (existing != null) verify(existing)
            else {
                check(config.enabled && config.repoId == repoId)
                client.requirePrivate(repoId, independent = true)
                currentCoroutineContext().ensureActive()
                verify(client.upload(release.getLong("id"), assetName, file) { config.enabled && config.repoId == repoId })
            }
            check(config.prefs.edit().putBoolean("done_$id", true).putString("status", "私人 GitHub 備份完成（SHA-256 已校驗）").commit())
            file.delete()
            Result.success()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            config.prefs.edit().putString("status", "備份未完成，本機資料已保留；請檢查私人庫、授權、空間或網路").apply()
            if (e is IOException && runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }
}
