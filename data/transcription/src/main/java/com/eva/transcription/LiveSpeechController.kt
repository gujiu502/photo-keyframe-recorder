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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

interface LiveCapturePort {
    fun consumeExperimentalRequest(): Boolean
    fun attachSession(session: String?, pcmAvailable: Boolean)
    fun offerPcm(id: String, rate: Int, channels: Int, startFrame: Long, samples: ShortArray, count: Int): Boolean
}

@Singleton
class LiveSpeechController @Inject constructor(@ApplicationContext private val context: Context, private val keys: NvidiaKeyStore, private val pairs: LocalApiPairStore) : LiveCapturePort {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requested = MutableStateFlow(false)
    val experimentalRequested = requested.asStateFlow()
    private val preferences = context.getSharedPreferences("personal_live_api", Context.MODE_PRIVATE)
    private val preferLocal = MutableStateFlow(preferences.getBoolean("local", true))
    val localSelected = preferLocal.asStateFlow()
    private val paired = MutableStateFlow(pairs.configured())
    val localPaired = paired.asStateFlow()
    @Volatile private var localSession = true
    val bridge = LiveCaptionBridge(scope, WindowRecognizer { window, callback ->
        if (localSession) PersonalRelayClient(pairs.read()).recognize(window, callback)
        else NvidiaStreamingRecognizer(keys.read()).use { it.recognize(window.samples, window.samples.size, callback) }
    }, onFinal = { id, caption ->
        check(UUID.fromString(id).toString() == id)
        val dir = File(context.filesDir, "keyframes/$id").apply { mkdirs() }
        File(dir, "live-transcript.txt").appendText("[${com.eva.database.formatPosition(caption.startMs)} – ${com.eva.database.formatPosition(caption.endMs)}] ${caption.text.replace('\n', ' ')}\n", Charsets.UTF_8)
    })
    private val tap = PcmSpeechTap(scope, bridge)
    private fun configureRelayInterpreter() { bridge.configureInterpreter(if (pairs.configured()) LectureInterpreter { recent -> PersonalRelayClient(pairs.read()).explain(recent) } else null) }
    init { configureRelayInterpreter() }
    fun requestExperimental(value: Boolean) { if (bridge.state.value.sessionId == null) requested.value = value }
    fun selectLocal(value: Boolean) { if (bridge.state.value.sessionId == null) { preferLocal.value = value; preferences.edit().putBoolean("local",value).apply() } }
    override fun consumeExperimentalRequest(): Boolean = requested.value.also { requested.value = false }
    override fun attachSession(session: String?, pcmAvailable: Boolean) {
        localSession = preferLocal.value
        configureRelayInterpreter()
        bridge.attachSession(session, pcmAvailable, if(localSession) pairs.configured() else keys.isConfigured(), if(localSession) "Windows 本機 Whisper" else "NVIDIA")
    }
    override fun offerPcm(id: String, rate: Int, channels: Int, startFrame: Long, samples: ShortArray, count: Int) = tap.offer(id, rate, channels, startFrame, samples, count)
    suspend fun pair(code: String) = withContext(Dispatchers.IO) {
        check(bridge.state.value.sessionId == null)
        pairs.save(PersonalRelayClient().pair(code.trim())); paired.value = true; configureRelayInterpreter()
    }
    suspend fun clearPair() = withContext(Dispatchers.IO) { check(bridge.state.value.sessionId == null); pairs.clear(); paired.value = false; configureRelayInterpreter() }
}
