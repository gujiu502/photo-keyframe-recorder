package com.eva.recorderapp

import android.content.Context
import android.content.pm.PackageManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.eva.cloud.sha256
import java.io.File

/** Retired network update work, including work persisted by older versions. */
class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = Result.success()
}

fun verifyApk(context: Context, apk: File, version: Long, hash: String) {
    require(sha256 { apk.inputStream() } == hash.lowercase()) { "更新 SHA-256 不符" }
    val pm = context.packageManager
    val archive = requireNotNull(pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)) { "更新 APK 無效" }
    val installed = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
    require(archive.packageName == context.packageName && archive.longVersionCode == version && version > installed.longVersionCode) { "更新套件或版本不符" }
    fun identities(info: android.content.pm.PackageInfo) = requireNotNull(info.signingInfo).apkContentsSigners.map { sig -> sha256 { sig.toByteArray().inputStream() } }.toSet()
    require(identities(archive).isNotEmpty() && identities(archive) == identities(installed)) { "更新簽名與目前版本不同，已拒絕安裝" }
}

// Kept for older UI call sites; personal direct distribution never checks remote releases.
fun enqueueUpdate(context: Context, replace: Boolean = false) {}
