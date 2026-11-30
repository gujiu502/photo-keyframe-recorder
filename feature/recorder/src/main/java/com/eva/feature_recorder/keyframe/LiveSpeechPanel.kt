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
import kotlinx.coroutines.launch

@Composable
internal fun LiveSpeechPanel(bridge: LiveCaptionBridge) {
    val state by bridge.state.collectAsStateWithLifecycle()
    var showCaptionSource by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("即時字幕（${state.providerName}）", Modifier.weight(1f)); Switch(state.captionsEnabled, bridge::captions)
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
        if (state.captionsEnabled || state.interpretationEnabled) Text("${if (state.providerName == "NVIDIA") "啟用即同意將即時片段送至 NVIDIA。" else "本機模式每約六秒產生定稿字幕，經 USB 轉發到您的 Windows 電腦，不上傳雲端。"} AI 解讀僅送最近定稿字幕到配對的本機模型。", style = MaterialTheme.typography.labelSmall)
    }
}


@Composable
internal fun LiveCaptureSetup(controller: com.eva.transcription.LiveSpeechController) {
    val requested by controller.experimentalRequested.collectAsStateWithLifecycle()
    val local by controller.localSelected.collectAsStateWithLifecycle()
    val paired by controller.localPaired.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("下一次：即時 PCM 錄音（實驗 WAV）", Modifier.weight(1f)); Switch(requested, controller::requestExperimental)
        }
        if (requested) Text("原取樣率與聲道，WAV 較大；舊錄音仍為安全預設。", style = MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = local, onClick = { controller.selectLocal(true) }, label = { Text("Windows 本機") })
            FilterChip(selected = !local, onClick = { controller.selectLocal(false) }, label = { Text("NVIDIA（需金鑰）") })
        }
        TextButton(onClick = { code = ""; dialog = true }) { Text(if (paired) "本機 API 已配對（重新配對）" else "配對 Windows 本機語音與 AI API") }
        if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
    }
    if (dialog) AlertDialog(onDismissRequest = { if(!busy) dialog=false }, title={Text("配對 Windows 個人 API")}, text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text("在電腦啟動 START_LOCAL_API.ps1，透過本人授權的 USB ADB reverse 轉發 18765 端口，輸入電腦顯示的一次性 8 位配對碼。不是 NVIDIA 金鑰；不開公網。")
        OutlinedTextField(code, { code=it.filter(Char::isDigit).take(8) }, label={Text("一次性配對碼")}, singleLine=true, enabled=!busy,
            visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation(), keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.NumberPassword))
        if (message.isNotBlank()) Text(message)
    }}, confirmButton={TextButton(enabled=!busy && code.length==8,onClick={ val input=code;code="";busy=true;scope.launch {
        try { controller.pair(input); message="已配對，本機字幕與解讀可個別啟用"; dialog=false }
        catch (e:kotlinx.coroutines.CancellationException){throw e} catch(_:Exception){message="配對未完成，請檢查 USB 轉發、電腦服務及一次性碼"} finally{busy=false}
    }}){Text("配對")}}, dismissButton={TextButton(enabled=!busy,onClick={scope.launch { if(paired) controller.clearPair();message="已移除本機配對";dialog=false }}){Text(if(paired) "移除配對" else "取消")}})
}
