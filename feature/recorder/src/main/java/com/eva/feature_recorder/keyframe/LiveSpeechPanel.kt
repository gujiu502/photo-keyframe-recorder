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
        if (state.captionsEnabled || state.interpretationEnabled) Text("啟用辨識表示同意將即時片段送至 NVIDIA。未啟用其他 AI 供應商。", style = MaterialTheme.typography.labelSmall)
    }
}
