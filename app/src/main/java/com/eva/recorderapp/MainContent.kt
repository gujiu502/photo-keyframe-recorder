package com.eva.recorderapp

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eva.cloud.DriveBackup
import com.eva.database.*

@Composable
fun MainContent(activity: ComponentActivity, sessions: SessionStore, backup: DriveBackup, db: RecorderDataBase, homeRequest: Int = 0, app: @Composable (Boolean) -> Unit) {
    val settings = remember { AccountSettings(activity) }
    var accepted by remember { mutableStateOf(settings.agreementAccepted) }
    var checked by remember { mutableStateOf(false) }
    var showCloud by remember { mutableStateOf(false) }
    var showGitHub by remember { mutableStateOf(false) }
    var videoStatus by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { while (true) { videoStatus = NewLectureJobs(activity).prefs.getString("status", "").orEmpty(); kotlinx.coroutines.delay(1500) } }
    LaunchedEffect(homeRequest) { if (homeRequest > 0) { showCloud = false; showGitHub = false } }
    LaunchedEffect(Unit) { if (sessions.activeId.value == null) runCatching { sessions.scanRecovery() } }
    if (!accepted) Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("本機錄音使用條款", style = MaterialTheme.typography.headlineMedium)
        Text(AGREEMENT)
        Row { Checkbox(checked, { checked = it }); Text("已閱讀並同意", modifier = Modifier.padding(top = 12.dp)) }
        Button(enabled = checked, onClick = { settings.acceptAgreement(); accepted = true }) { Text("同意並開始本機使用") }
    } else if (showCloud) CloudStatus(activity, db, backup) { showCloud = false }
    else if (showGitHub) GitHubSettingsScreen(activity, db) { showGitHub = false }
    else Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { app(false) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding()) {
            if (videoStatus.isNotBlank()) Text(videoStatus, style = MaterialTheme.typography.labelSmall)
            DistributionUpdater(activity, db)
            TextButton(onClick = { showGitHub = true }) { Text("私人 GitHub 備份與更新設定") }
            TextButton(onClick = { showCloud = true }) { Text("舊 Google Drive 備份管理") }
        }
    }
    BackHandler(enabled = showCloud || showGitHub) { showCloud = false; showGitHub = false }
}
