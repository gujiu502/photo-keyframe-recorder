package com.eva.transcription

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Singleton
class LiveSpeechController @Inject constructor(private val keys: NvidiaKeyStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val bridge = LiveCaptionBridge(scope, WindowRecognizer { window, callback ->
        NvidiaStreamingRecognizer(keys.read()).use { it.recognize(window.samples, window.samples.size, callback) }
    })
    fun attachMediaRecorder(session: String?) {
        // MediaRecorder currently owns the microphone and does not expose safe PCM taps.
        // Never attempt a second mic or decode the unfinalized MP4/OGG in parallel.
        bridge.attachSession(session, sourceAvailable = false, keyConfigured = keys.isConfigured())
    }
}
