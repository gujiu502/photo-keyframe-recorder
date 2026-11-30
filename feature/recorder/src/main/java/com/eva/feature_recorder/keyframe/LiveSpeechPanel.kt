package com.eva.feature_recorder.keyframe

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eva.database.formatPosition
import com.eva.transcription.LiveCaptionBridge

@Composable
internal fun LiveSpeechPanel(bridge: LiveCaptionBridge) {
    val state by bridge.state.collectAsStateWithLifecycle()
    var showCaptionSource by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("即時字幕（選擇性 NVIDIA 雲端辨識）", Modifier.weight(1f)); Switch(state.captionsEnabled, bridge::captions)
        }
        if (state.captionsEnabled) {
            Text(state.speechStatus, style = MaterialTheme.typography.bodySmall)
            state.finals.takeLast(3).forEach { Text("${formatPosition(it.startMs)} ${it.text}") }
            if (state.partial.isNotBlank()) Text("暫時：${state.partial}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("AI 解讀（獨立選擇，非老師原話）", Modifier.weight(1f)); Switch(state.interpretationEnabled, bridge::interpretation)
        }
        if (state.interpretationEnabled) {
            Text(state.interpretationStatus, style = MaterialTheme.typography.bodySmall)
            state.explanations.lastOrNull()?.let { result ->
                Text("AI 解讀：${result.text}")
                TextButton(onClick = { showCaptionSource = !showCaptionSource }) { Text("${if (showCaptionSource) "隱藏" else "查看"}原句 ${formatPosition(result.source.startMs)}") }
                if (showCaptionSource) Text("原句：${result.source.text}")
            }
        }
        if (state.captionsEnabled || state.interpretationEnabled) Text("啟用辨識表示同意將即時片段送至 NVIDIA。AI 解讀僅會將最近定稿字幕傳給您指定的本地模型，不使用新增雲端供應商。", style = MaterialTheme.typography.labelSmall)
    }
}


@Composable
internal fun LiveCaptureSetup(controller: com.eva.transcription.LiveSpeechController) {
    val requested by controller.experimentalRequested.collectAsStateWithLifecycle()
    var showConfig by remember { mutableStateOf(false) }
    var endpoint by remember { mutableStateOf(controller.endpoint) }
    var model by remember { mutableStateOf(controller.model) }
    var configured by remember { mutableStateOf(controller.endpoint.isNotBlank()) }
    var error by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("下一次：實驗性即時 PCM 錄音（WAV）", Modifier.weight(1f))
            Switch(requested, controller::requestExperimental)
        }
        if (requested) Text("保留原取樣率與聲道，WAV 檔案較大（44.1 kHz 單聲道約 5.3 MB/分鐘）。目前僅實驗用途，預設錄音引擎不變；不能與藍牙、定位或跳過靜音併用。", style = MaterialTheme.typography.labelSmall)
        TextButton(onClick = { showConfig = true }) { Text(if (configured) "管理已選本地 AI 解讀端點" else "設定可選本地 AI 解讀端點") }
    }
    if (showConfig) AlertDialog(onDismissRequest = { showConfig = false }, title = { Text("本地 AI 解讀（預設關閉）") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("只接受手機 loopback HTTP 或 HTTPS 的私人區網 IP。端點須由您管理，App 不啟動伺服器。開始錄音後，需另外開啟 AI 解讀才傳送定稿字幕。")
            OutlinedTextField(endpoint, { endpoint = it }, label = { Text("http://127.0.0.1:端口/v1/chat/completions") }, singleLine = true)
            OutlinedTextField(model, { model = it }, label = { Text("本地模型名稱") }, singleLine = true)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton(onClick = {
        runCatching { controller.configureLocal(endpoint, model) }.onSuccess { configured = true; showConfig = false; error = "" }.onFailure { error = "端點必須是已授權的本機或私人 HTTPS 網址與模型名稱" }
    }) { Text("保存設定（不連線與不啟用）") } }, dismissButton = { TextButton(onClick = { controller.clearLocal(); endpoint = ""; model = ""; configured = false; showConfig = false }) { Text("移除設定") } })
}
