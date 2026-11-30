package com.eva.recorder.data

import android.Manifest
import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import com.eva.database.*
import com.eva.datastore.domain.enums.*
import com.eva.datastore.domain.models.RecorderAudioSettings
import com.eva.datastore.domain.repository.RecorderAudioSettingsRepo
import com.eva.location.domain.BaseLocationModel
import com.eva.location.domain.repository.LocationProvider
import com.eva.recordings.domain.provider.RecorderFileProvider
import com.eva.transcription.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong

class SinglePcmRecordingTest {
    @Test fun realVoiceRecorderEntryKeepsEverySyntheticFrameWhileAsrStalls() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.RECORD_AUDIO)
        val db = RecorderDataBase.createInMemoryDatabase(context)
        val sessions = SessionStore(context, db)
        AccountSettings(context).acceptAgreement()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val called = AtomicLong(); val stall = CompletableDeferred<Unit>()
        val bridge = LiveCaptionBridge(scope, WindowRecognizer { window, callback ->
            if (called.incrementAndGet() == 1L) { callback("牛頓", false, 250); callback("牛頓第二定律", true, 1500) }
            else { stall.complete(Unit); delay(30_000) }
        })
        bridge.configureInterpreter(LectureInterpreter { "AI mock：力與加速度的關係" })
        val tap = PcmSpeechTap(scope, bridge)
        val port = object : LiveCapturePort {
            override fun consumeExperimentalRequest() = true
            override fun attachSession(session: String?, pcmAvailable: Boolean) { bridge.attachSession(session, pcmAvailable, true); if (session != null) { bridge.captions(true); bridge.interpretation(true) } }
            override fun offerPcm(id: String, rate: Int, channels: Int, startFrame: Long, samples: ShortArray, count: Int) = tap.offer(id, rate, channels, startFrame, samples, count)
        }
        val source = object : PcmSource {
            @Volatile var started = false
            val produced = AtomicLong()
            override fun start() { started = true }
            override fun stop() { started = false }
            override fun close() { started = false }
            override fun read(target: ShortArray): Int {
                Thread.sleep(50)
                if (!started) return -1
                val offset = produced.getAndAdd(target.size.toLong())
                for (i in target.indices) target[i] = ((offset + i) % 30000 - 15000).toShort()
                return target.size
            }
        }
        val file = File.createTempFile("pkr-test", ".wav", context.cacheDir)
        val storage = object : RecorderFileProvider {
            override suspend fun createFileForRecording(extension: String?): File { assertEquals(".wav", extension); return file }
            override suspend fun transferFileDataToStorage(file: File, mimeType: String): Result<Long> { assertEquals("audio/wav", mimeType); db.sessionDao().complete(requireNotNull(sessions.activeId.value), 42); return Result.success(42L) }
            override suspend fun deleteCreatedFile(file: File) = file.delete()
        }
        val settings = object : RecorderAudioSettingsRepo {
            override val audioSettingsFlow = flowOf(RecorderAudioSettings())
            override suspend fun audioSettings() = RecorderAudioSettings()
            override suspend fun onEncoderChange(encoder: RecordingEncoders) {}
            override suspend fun onQualityChange(quality: RecordQuality) {}
            override suspend fun onStereoModeChange(mode: Boolean) {}
            override suspend fun onSkipSilencesChange(skipAllowed: Boolean) {}
            override suspend fun onUseBluetoothMicEnabled(isAllowed: Boolean) {}
            override suspend fun onPauseRecorderOnCallEnabled(isEnabled: Boolean) {}
            override suspend fun onAddLocationEnabled(isEnabled: Boolean) {}
        }
        val location = object : LocationProvider {
            override val isLocationEnabled = false
            override suspend fun invoke(fetchCurrentIfNotFound: Boolean): Result<BaseLocationModel> = error("Location must not be used")
        }
        val recorder = VoiceRecorderImpl(context, storage, settings, location, sessions, port, PcmSourceFactory { rate, channels -> assertEquals(44100, rate); assertEquals(1, channels); source })
        try {
            recorder.startRecording()
            val caption = withTimeout(10_000) { bridge.state.first { it.explanations.isNotEmpty() } }
            assertEquals("牛頓第二定律", caption.finals.first().text)
            withTimeout(10_000) { stall.await() }
            delay(600); recorder.pauseRecording()
            val paused = sessions.position(); delay(350); assertEquals(paused, sessions.position())
            recorder.resumeRecording(); delay(1100)
            val start = System.nanoTime(); assertEquals(42L, recorder.stopRecording().getOrThrow()); val stopMs = (System.nanoTime() - start) / 1_000_000
            assertTrue("Stop must not await 30s mock ASR: $stopMs ms", stopMs < 3500)
            val expected = source.produced.get()
            assertEquals(44L + expected * 2, file.length())
            val raw = file.readBytes(); val b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(expected * 2, b.getInt(40).toLong())
            for (i in 0 until expected.toInt()) assertEquals(((i % 30000) - 15000).toShort(), b.getShort(44 + i * 2))
            val duration = MediaMetadataRetriever().use { it.setDataSource(file.absolutePath); it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() }
            assertTrue(kotlin.math.abs(expected * 1000 / 44100 - duration) <= 2)
            assertEquals("COMPLETE", db.sessionDao().completedList().single().status)
            println("SYNTHETIC recorder source frames=$expected durationMs=$duration pauseMs=$paused stopLatencyMs=$stopMs; every PCM sample verified; ASR mock stalled 30s")
        } finally { recorder.releaseResources(); scope.cancel(); db.close(); file.delete() }
    }
}
