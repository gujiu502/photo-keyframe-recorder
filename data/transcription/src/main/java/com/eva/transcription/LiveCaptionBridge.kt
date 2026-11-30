package com.eva.transcription

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A complete, owned, 16 kHz mono window from the recorder's future single PCM producer. */
data class AudioWindow(val sessionId: String, val startMs: Long, val samples: FloatArray)
data class FinalCaption(val startMs: Long, val endMs: Long, val text: String)
data class LectureExplanation(val text: String, val source: FinalCaption)
data class LiveSpeechState(
    val sessionId: String? = null, val sourceAvailable: Boolean = false,
    val captionsEnabled: Boolean = false, val interpretationEnabled: Boolean = false,
    val keyConfigured: Boolean = false, val interpreterConfigured: Boolean = false,
    val providerName: String = "NVIDIA",
    val partial: String = "", val finals: List<FinalCaption> = emptyList(),
    val explanations: List<LectureExplanation> = emptyList(),
    val speechStatus: String = "即時字幕尚未啟用", val interpretationStatus: String = "AI 解讀尚未啟用",
)
fun interface WindowRecognizer {
    suspend fun recognize(window: AudioWindow, result: suspend (String, Boolean, Long) -> Unit)
}
/** No cloud provider is selected. This interface must receive explicit consent before any external transfer. */
fun interface LectureInterpreter { suspend fun explain(recent: List<FinalCaption>): String }

/** Best-effort processing; the recording producer never waits on ASR or interpretation. */
class LiveCaptionBridge(private val scope: CoroutineScope, private val recognizer: WindowRecognizer, private val clock: () -> Long = { System.nanoTime() / 1_000_000 }, private val onFinal: suspend (String, FinalCaption) -> Unit = { _, _ -> }) {
    private val mutable = MutableStateFlow(LiveSpeechState())
    val state = mutable.asStateFlow()
    private val audio = Channel<AudioWindow>(2)
    private val explain = Channel<FinalCaption>(1)
    @Volatile private var interpreter: LectureInterpreter? = null
    private val guard = Any()
    @Volatile private var generation = 0L
    private var lastInsightAt: Long? = null
    private var lastInsightText: String? = null
    private var asrJob: Job? = null
    private var aiJob: Job? = null
    private fun resetQueues() { while (audio.tryReceive().isSuccess) {}; while (explain.tryReceive().isSuccess) {} }
    fun attachSession(id: String?, sourceAvailable: Boolean, keyConfigured: Boolean, providerName: String = "NVIDIA") = synchronized(guard) {
        if (mutable.value.sessionId != id) {
            generation++; asrJob?.cancel(); aiJob?.cancel(); resetQueues(); lastInsightAt = null; lastInsightText = null
            mutable.value = LiveSpeechState(sessionId = id, sourceAvailable = sourceAvailable, keyConfigured = keyConfigured, interpreterConfigured = interpreter != null, providerName = providerName)
        } else mutable.update { it.copy(sourceAvailable = sourceAvailable, keyConfigured = keyConfigured, providerName = providerName) }
        startJobs()
    }
    fun configureInterpreter(provider: LectureInterpreter?) = synchronized(guard) {
        aiJob?.cancel(); aiJob = null; while (explain.tryReceive().isSuccess) {}
        interpreter = provider
        mutable.update { it.copy(interpreterConfigured = provider != null, interpretationEnabled = false, interpretationStatus = "AI 解讀尚未啟用") }
        startJobs()
    }
    fun captions(enabled: Boolean) = synchronized(guard) {
        mutable.update { it.copy(captionsEnabled = enabled, partial = if (enabled) it.partial else "", speechStatus = speechStatus(enabled || it.interpretationEnabled, it)) }
        startJobs()
    }
    fun interpretation(enabled: Boolean) = synchronized(guard) {
        mutable.update { it.copy(interpretationEnabled = enabled, interpretationStatus = when {
            !enabled -> "AI 解讀尚未啟用"; interpreter == null -> "未設定 AI 解讀模型（沒有傳送字幕）"; !it.sourceAvailable -> "等待安全的即時音訊來源"; else -> "等待定稿字幕"
        }, speechStatus = speechStatus(enabled || it.captionsEnabled, it)) }
        if (!enabled) { aiJob?.cancel(); aiJob = null; while (explain.tryReceive().isSuccess) {} }
        startJobs()
    }
    private fun speechStatus(enabled: Boolean, state: LiveSpeechState) = when {
        !enabled -> "即時字幕尚未啟用"
        !state.sourceAvailable -> "目前錄音器無安全即時 PCM 輸出；原始錄音照常保存"
        !state.keyConfigured -> if (state.providerName == "NVIDIA") "請先設定 NVIDIA API 金鑰" else "請先配對 Windows 本機 API 並保持 USB 連線"
        else -> "等待語音片段"
    }
    private fun active(s: LiveSpeechState) = s.sessionId != null && s.sourceAvailable && s.keyConfigured && (s.captionsEnabled || (s.interpretationEnabled && interpreter != null))
    fun windowSamples(id: String) = if (mutable.value.sessionId == id && mutable.value.providerName != "NVIDIA") 96_000 else 32_000
    fun wantsAudio(id: String) = mutable.value.let { it.sessionId == id && active(it) }
    fun reportDroppedWindow(id: String) { mutable.update { if (it.sessionId == id) it.copy(speechStatus = "字幕忙碌，略過語音片段；原始錄音不受影響") else it } }
    fun offer(window: AudioWindow): Boolean {
        val s = mutable.value
        if (!active(s) || window.sessionId != s.sessionId || window.startMs < 0 || window.samples.isEmpty() || window.samples.size > 16_000 * 30) return false
        val sent = audio.trySend(window).isSuccess
        if (!sent) mutable.update { it.copy(speechStatus = "字幕忙碌，略過語音片段；原始錄音不受影響") }
        return sent
    }
    private fun startJobs() {
        val s = mutable.value
        if (!active(s)) {
            asrJob?.cancel(); asrJob = null; while (audio.tryReceive().isSuccess) {}
        } else if (asrJob?.isActive != true) {
            val gen = generation
            asrJob = scope.launch {
                for (window in audio) {
                    if (window.sessionId != mutable.value.sessionId) continue
                    var start = window.startMs
                    try { recognizer.recognize(window) { raw, final, processed ->
                        val text = raw.trim(); val end = (window.startMs + processed.coerceIn(0, window.samples.size.toLong() / 16)).coerceAtLeast(start)
                        if (gen != generation || !active(mutable.value) || text.isEmpty()) return@recognize
                        val caption = FinalCaption(start, end, text)
                        if (final) {
                            start = end
                            val before = mutable.value.finals.lastOrNull()
                            if (before == caption || (before?.text == caption.text && before.endMs == caption.endMs)) return@recognize
                            mutable.update { it.copy(partial = "", finals = (it.finals + caption).takeLast(200), speechStatus = "已取得定稿字幕") }
                            if (gen == generation) {
                                try { onFinal(window.sessionId, caption) } catch (e: CancellationException) { throw e } catch (_: Exception) { /* Recording and captions remain independent of transcript I/O. */ }
                                if (mutable.value.interpretationEnabled && interpreter != null) explain.trySend(caption)
                            }
                        } else mutable.update { it.copy(partial = text, speechStatus = "辨識暫時字幕…") }
                    } } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        if (gen == generation) mutable.update { it.copy(partial = "", speechStatus = "語音辨識暫時失敗；原始錄音照常保存") }
                    }
                }
            }
        }
        val provider = interpreter
        if (s.interpretationEnabled && provider != null && s.sourceAvailable && aiJob?.isActive != true) {
            val gen = generation
            aiJob = scope.launch {
                for (caption in explain) {
                    val now = clock()
                    if (caption.text == lastInsightText || lastInsightAt?.let { now - it < 15_000 } == true) continue
                    val recent = mutable.value.finals.filter { it.endMs <= caption.endMs && it.endMs >= caption.startMs - 20_000 }.takeLast(4)
                    if (recent.isEmpty()) continue
                    lastInsightAt = now; lastInsightText = caption.text
                    try {
                        val text = withTimeoutOrNull(10_000) { provider.explain(recent) }?.trim()?.take(400).orEmpty()
                        if (gen == generation && mutable.value.interpretationEnabled) mutable.update {
                            if (text.isBlank()) it.copy(interpretationStatus = "AI 解讀逾時或無結果；字幕不受影響")
                            else it.copy(explanations = (it.explanations + LectureExplanation(text, caption)).takeLast(40), interpretationStatus = "AI 解讀（非老師原話）")
                        }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        if (gen == generation) mutable.update { it.copy(interpretationStatus = "AI 解讀暫時失敗；字幕不受影響") }
                    }
                }
            }
        }
    }
}
