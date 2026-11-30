package com.eva.recorderapp

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.room.withTransaction
import com.eva.database.AccountSettings
import com.eva.database.RecorderDataBase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.json.JSONObject
import java.io.File

@Composable
fun DistributionUpdater(activity: ComponentActivity, db: RecorderDataBase) {
    val settings = remember { AccountSettings(activity) }
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("個人本機更新：僅接受手動選取的同簽章 APK") }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val chooser = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { busy = true; scope.launch {
            try { importLocalApk(activity, uri); ready = true; message = "本機 APK 的套件、版本與簽章已驗證，錄音停止後可安裝" }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { message = "本機 APK 不合格、版本不足、簽章不符或空間不足" }
            finally { busy = false }
        } }
    }
    LaunchedEffect(Unit) {
        recoverInstaller(activity)
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                ready = settings.prefs.getBoolean("manual_local", false) && settings.prefs.getString("update_state", "") in setOf("READY_TO_INSTALL", "FAILED")
                val confirmation = settings.prefs.getString("install_confirmation", null)
                if (settings.prefs.getBoolean("manual_local", false) && confirmation != null && !db.sessionDao().recordingBusy()) {
                    settings.prefs.edit().remove("install_confirmation").apply()
                    runCatching { activity.startActivity(Intent.parseUri(confirmation, 0)) }.onFailure {
                        settings.prefs.edit().putBoolean("install_committed", false).apply(); updateStatus(activity, "FAILED", "無法開啟系統安裝確認")
                    }
                }
                delay(1000)
            }
        }
    }
    Text(message)
    TextButton(enabled = !busy, onClick = { chooser.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) }) { Text("匯入本機更新 APK") }
    if (ready) TextButton(enabled = !busy, onClick = {
        if (!activity.packageManager.canRequestPackageInstalls()) activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
        else scope.launch {
            if (db.sessionDao().recordingBusy()) message = "請先結束錄音，再手動安裝"
            else try { requestInstall(activity, db); message = "請依 Android 系統確認安裝" } catch (_: Exception) { message = "安裝未完成，請重新選取合法 APK" }
        }
    }) { Text("安裝已驗證的本機 APK") }
}

suspend fun importLocalApk(context: Context, source: Uri) = withContext(Dispatchers.IO) {
    val settings=AccountSettings(context)
    check(!settings.prefs.getBoolean("install_committed",false))
    val dir=File(context.filesDir,"updates").apply{mkdirs()}
    val file=File.createTempFile("manual-", ".apk",dir)
    var saved=false
    try {
        requireNotNull(context.contentResolver.openInputStream(source)).use { input -> file.outputStream().use { output ->
            val buffer=ByteArray(64*1024); var total=0L
            while(true){ kotlinx.coroutines.currentCoroutineContext().ensureActive(); val n=input.read(buffer); if(n<0) break; total+=n; check(total <= 512L*1024*1024 && dir.usableSpace > 32L*1024*1024); output.write(buffer,0,n) }; output.fd.sync()
        } }
        val archive=requireNotNull(context.packageManager.getPackageArchiveInfo(file.absolutePath,0))
        val version=archive.longVersionCode; val hash=com.eva.cloud.sha256 { file.inputStream() }
        verifyApk(context,file,version,hash)
        check(settings.prefs.edit().putBoolean("manual_local",true).putString("update_manifest",JSONObject().put("versionCode",version).put("sha256",hash).toString()).putString("update_apk",file.absolutePath).putString("update_state","READY_TO_INSTALL").commit()); saved=true
    } finally { if(!saved) file.delete() }
}

suspend fun requestInstall(activity: Context, db: RecorderDataBase) = withContext(Dispatchers.IO) {
    val settings = AccountSettings(activity)
    if (!settings.prefs.getBoolean("manual_local", false) || db.sessionDao().recordingBusy() || settings.prefs.getBoolean("install_committed", false)) return@withContext
    val json = JSONObject(requireNotNull(settings.prefs.getString("update_manifest", null)))
    val apk = File(requireNotNull(settings.prefs.getString("update_apk", null)))
    require(apk.canonicalFile.parentFile == File(activity.filesDir, "updates").canonicalFile)
    verifyApk(activity, apk, json.getLong("versionCode"), json.getString("sha256"))
    val locked = db.withTransaction {
        if (db.sessionDao().recordingBusy() || settings.prefs.getBoolean("install_committed", false)) false
        else { check(settings.prefs.edit().putBoolean("install_committed", true).commit()); true }
    }
    if (!locked) return@withContext
    val installer = activity.packageManager.packageInstaller
    var sessionId: Int? = null
    try {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(activity.packageName); setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        sessionId = installer.createSession(params)
        settings.prefs.edit().putInt("installer_session", sessionId).commit()
        installer.openSession(sessionId).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { output -> apk.inputStream().use { it.copyTo(output) }; session.fsync(output) }
            val result = PendingIntent.getBroadcast(activity, sessionId, Intent(activity, InstallResultReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            updateStatus(activity, "INSTALLING", "正在安裝更新")
            session.commit(result.intentSender)
        }
    } catch (e: Exception) {
        sessionId?.let { runCatching { installer.abandonSession(it) } }
        settings.prefs.edit().putBoolean("install_committed", false).apply(); throw e
    }
}

fun recoverInstaller(context: Context) {
    val settings = AccountSettings(context)
    if (!settings.prefs.getBoolean("install_committed", false)) return
    val installedVersion = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
    val target = settings.prefs.getString("update_manifest", null)?.let { runCatching { JSONObject(it).getLong("versionCode") }.getOrNull() }
    val id = settings.prefs.getInt("installer_session", -1)
    val info = context.packageManager.packageInstaller.getSessionInfo(id)
    if (target != null && target <= installedVersion) {
        settings.prefs.edit().putBoolean("install_committed", false).putBoolean("mandatory_update", false).remove("install_confirmation").apply()
        updateStatus(context, "INSTALLED", "更新已完成")
    } else if (info == null || !info.isSealed) {
        if (info != null) runCatching { context.packageManager.packageInstaller.abandonSession(id) }
        settings.prefs.edit().putBoolean("install_committed", false).remove("install_confirmation").apply()
        updateStatus(context, "FAILED", "上次更新未完成，本地資料仍保留；可重試更新")
    }
}

suspend fun updateWhenIdle(context: Context, db: RecorderDataBase) { /* Personal updates are explicitly installed by the user. */ }
