package com.eva.transcription

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

interface LiveCapturePort {
    fun consumeExperimentalRequest(): Boolean
    fun attachSession(session: String?, pcmAvailable: Boolean)
    fun offerPcm(id: String, rate: Int, channels: Int, startFrame: Long, samples: ShortArray, count: Int): Boolean
}

@Singleton
class LiveSpeechController @Inject constructor(@ApplicationContext private val context: Context, private val keys: NvidiaKeyStore) : LiveCapturePort {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requested = MutableStateFlow(false)
    val experimentalRequested = requested.asStateFlow()
    private val preferences = context.getSharedPreferences("local_interpreter", Context.MODE_PRIVATE)
    val endpoint get() = preferences.getString("endpoint", "").orEmpty()
    val model get() = preferences.getString("model", "").orEmpty()
    val bridge = LiveCaptionBridge(scope, WindowRecognizer { window, callback ->
        NvidiaStreamingRecognizer(keys.read()).use { it.recognize(window.samples, window.samples.size, callback) }
    }, onFinal = { id, caption ->
        check(UUID.fromString(id).toString() == id)
        val dir = File(context.filesDir, "keyframes/$id").apply { mkdirs() }
        File(dir, "live-transcript.txt").appendText("[${com.eva.database.formatPosition(caption.startMs)} – ${com.eva.database.formatPosition(caption.endMs)}] ${caption.text.replace('\n', ' ')}\n", Charsets.UTF_8)
    })
    private val tap = PcmSpeechTap(scope, bridge)
    init { if (LocalLectureInterpreter.isAllowed(endpoint) && model.isNotBlank()) bridge.configureInterpreter(LocalLectureInterpreter(endpoint, model)) }
    fun requestExperimental(value: Boolean) { if (bridge.state.value.sessionId == null) requested.value = value }
    override fun consumeExperimentalRequest(): Boolean = requested.value.also { requested.value = false }
    override fun attachSession(session: String?, pcmAvailable: Boolean) = bridge.attachSession(session, pcmAvailable, keys.isConfigured())
    override fun offerPcm(id: String, rate: Int, channels: Int, startFrame: Long, samples: ShortArray, count: Int) = tap.offer(id, rate, channels, startFrame, samples, count)
    fun configureLocal(endpoint: String, model: String) {
        val provider = LocalLectureInterpreter(endpoint.trim(), model.trim())
        preferences.edit().putString("endpoint", endpoint.trim()).putString("model", model.trim()).apply()
        bridge.configureInterpreter(provider)
    }
    fun clearLocal() { preferences.edit().clear().apply(); bridge.configureInterpreter(null) }
}
