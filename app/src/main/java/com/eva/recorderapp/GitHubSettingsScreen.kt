package com.eva.recorderapp

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.eva.cloud.GitHubCredentials
import com.eva.cloud.PrivateGitHub
import com.eva.database.RecorderDataBase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun GitHubSettingsScreen(activity: ComponentActivity, db: RecorderDataBase, close: () -> Unit) {
    val config = remember { GitHubBackupConfig(activity) }
    val update = remember { GitHubCredentials(activity, GitHubCredentials.Purpose.UPDATE) }
    val scope = rememberCoroutineScope()
    var repo by remember { mutableStateOf(config.repo) }
    var backupKey by remember { mutableStateOf("") }
    var updateKey by remember { mutableStateOf("") }
    var enabled by remember { mutableStateOf(config.enabled) }
    var updateConfigured by remember { mutableStateOf(update.configured()) }
    var consent by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { status = config.prefs.getString("status", "尚無備份狀態").orEmpty(); kotlinx.coroutines.delay(1500) } }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = close) { Text("返回") }
        Text("私人 GitHub 備份", style = MaterialTheme.typography.titleLarge)
        Text("僅處理此版本首次啟動後的新錄音；ZIP 包含音訊、照片、時間軸及清單。指定獨立 private 庫，需僅該庫 Contents: read/write 的 fine-grained PAT。")
        OutlinedTextField(repo, { repo = it }, label = { Text("owner/repo") }, enabled = !busy && config.repoId == 0L, singleLine = true)
        OutlinedTextField(backupKey, { backupKey = it }, label = { Text("備份 PAT") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true, enabled = !busy)
        Row { Checkbox(consent, { consent = it }); Text("同意將新錄音與關鍵幀備份到上述私人庫", modifier = Modifier.padding(top = 12.dp)) }
        Button(enabled = !busy && consent && backupKey.isNotBlank(), onClick = {
            val key = backupKey; backupKey = ""; busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        config.configure(repo.trim(), key)
                        val cutoff = NewLectureJobs(activity).cutoff
                        db.sessionDao().completedList().filter { it.startedAt >= cutoff }.forEach { config.enqueue(it.sessionId) }
                    }; enabled = true; consent = false; message = "已驗證私人庫並啟用"
                } catch (e: CancellationException) { throw e } catch (_: Exception) { message = "未啟用：請核對指定私人庫與授權" }
                finally { busy = false }
            }
        }) { Text("驗證並啟用自動備份") }
        Text(if (enabled) "自動備份已啟用" else "自動備份未啟用")
        Text(status)
        if (enabled) {
            TextButton(enabled = !busy, onClick = { scope.launch { withContext(Dispatchers.IO) { config.pause() }; enabled = false; message = "已暫停，不刪除任何資料" } }) { Text("暫停自動備份") }
            TextButton(enabled = !busy, onClick = { scope.launch { withContext(Dispatchers.IO) { db.sessionDao().completedList().filter { it.startedAt >= NewLectureJobs(activity).cutoff }.forEach { config.enqueue(it.sessionId) } }; message = "已排入重試" } }) { Text("重試未備份的新錄音") }
        }
        if (config.keys.configured()) TextButton(enabled = !busy, onClick = { scope.launch { withContext(Dispatchers.IO) { config.pause(); config.keys.clear() }; enabled = false; message = "已移除本機備份授權" } }) { Text("移除備份授權") }
        HorizontalDivider()
        Text("私人直裝更新", style = MaterialTheme.typography.titleLarge)
        Text("僅 ${PrivateGitHub.UPDATE_REPO}。使用獨立、僅該庫 Contents: read 的 fine-grained PAT；不與備份共用。此功能需要應用庫先轉為 private。")
        OutlinedTextField(updateKey, { updateKey = it }, label = { Text("更新唯讀 PAT") }, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), enabled = !busy, singleLine = true)
        Button(enabled = !busy && updateKey.isNotBlank(), onClick = {
            val key = updateKey; updateKey = ""; busy = true
            scope.launch {
                try { withContext(Dispatchers.IO) {
                    require(GitHubCredentials.valid(key.trim()))
                    if (config.keys.configured()) check(config.keys.read() != key.trim())
                    PrivateGitHub(PrivateGitHub.UPDATE_REPO, key.trim()).requirePrivate()
                    update.save(key)
                }; updateConfigured = true; enqueueUpdate(activity, true); message = "私人更新授權已設定"
                } catch (e: CancellationException) { throw e } catch (_: Exception) { message = "更新授權未設定：請核對私人庫與唯讀金鑰" }
                finally { busy = false }
            }
        }) { Text("驗證更新授權") }
        if (updateConfigured) TextButton(enabled = !busy, onClick = { scope.launch { withContext(Dispatchers.IO) {
            update.clear()
            val work = androidx.work.WorkManager.getInstance(activity)
            work.cancelUniqueWork("check-update-now"); work.cancelUniqueWork("check-update-daily")
            com.eva.database.AccountSettings(activity).prefs.edit().putString("update_state", "IDLE").putString("update_message", "私人更新授權已移除").apply()
        }; updateConfigured = false; message = "已移除本機更新授權" } }) { Text("移除更新授權") }
        Text(message)
    }
}
