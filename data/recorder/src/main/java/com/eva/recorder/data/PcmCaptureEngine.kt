package com.eva.recorder.data

import android.Manifest
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.eva.database.PcmWaveFile
import java.io.File
import kotlin.math.abs

/** Injectable only to allow the same capture path to be tested with deterministic PCM. */
internal interface PcmSource : AutoCloseable {
    fun start()
    fun read(target: ShortArray): Int
    fun stop()
}
internal fun interface PcmSourceFactory { fun create(rate: Int, channels: Int): PcmSource }
internal class AndroidPcmSource @SuppressLint("MissingPermission") constructor(rate: Int, channels: Int) : PcmSource {
    private val channelMask = if (channels == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
    private val minimum = AudioRecord.getMinBufferSize(rate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
    private val input: AudioRecord
    init {
        check(minimum > 0) { "此裝置不支援選擇的 PCM 音質" }
        input = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(channelMask).build())
            .setBufferSizeInBytes(maxOf(minimum * 4, rate * channels * 2 * 2)).build()
        if (input.state != AudioRecord.STATE_INITIALIZED || input.sampleRate != rate || input.channelCount != channels) { input.release(); error("PCM 麥克風初始化失敗") }
    }
    @SuppressLint("MissingPermission") override fun start() { input.startRecording(); check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING) }
    override fun read(target: ShortArray): Int = input.read(target, 0, target.size, AudioRecord.READ_BLOCKING)
    override fun stop() { if (input.recordingState == AudioRecord.RECORDSTATE_RECORDING) input.stop() }
    override fun close() { input.release() }
}

/** One microphone -> durable local WAV first, then an optional nonblocking speech tap. */
internal class PcmCaptureEngine(
    private val file: File, val rate: Int, val channels: Int, private val source: PcmSource,
    private val tap: (ShortArray, Int, Long) -> Unit,
    private val failure: () -> Unit,
) : AutoCloseable {
    private val wave = PcmWaveFile(file, rate, channels)
    private val buffer = ShortArray((rate / 20) * channels) // ~50 ms
    @Volatile private var running = false
    @Volatile private var failed = false
    @Volatile private var thread: Thread? = null
    @Volatile var peak: Int = 0; private set
    val frames get() = wave.framesWritten
    val positionMs get() = wave.positionMs
    val hadFailure get() = failed
    private var closed = false
    @Synchronized fun start() {
        check(!closed && !failed && thread?.isAlive != true)
        source.start()
        running = true
        thread = Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
            var checkpointFrame = wave.framesWritten
            var emptyReads = 0
            try {
                while (running) {
                    val count = source.read(buffer)
                    if (count <= 0) { if (!running) break; check(count == 0 && ++emptyReads < 5) { "PCM read failed" }; Thread.sleep(2); continue }
                    emptyReads = 0
                    val startFrame = wave.framesWritten
                    wave.append(buffer, count) // persistence first; ASR must never gate this path
                    var max = 0
                    for (i in 0 until count) max = maxOf(max, abs(buffer[i].toInt()))
                    peak = max.coerceAtMost(32767)
                    // Tap is a bounded queue offer, not a recognizer. Even an unexpected tap exception cannot stop audio.
                    runCatching { tap(buffer, count, startFrame) }
                    if (wave.framesWritten - checkpointFrame >= rate * 3L) {
                        wave.checkpoint(); checkpointFrame = wave.framesWritten
                        check(file.usableSpace >= 32L * 1024 * 1024) { "錄音儲存空間不足" }
                    }
                }
            } catch (_: Exception) {
                if (running) { failed = true; running = false; failure() }
            } finally {
                runCatching { source.stop() }
                runCatching { wave.checkpoint() }.onFailure { failed = true; failure() }
            }
        }, "single-pcm-capture").also { it.start() }
    }
    @Synchronized fun pause() {
        running = false
        // Stop unblocks AudioRecord.read; wait only for LOCAL storage, never for ASR.
        runCatching { source.stop() }
        thread?.join(3500)
        check(thread?.isAlive != true) { "PCM 錄音執行緒尚未停止；保留原始 WAV 供恢復" }
        thread = null
    }
    @Synchronized override fun close() {
        if (closed) return
        pause()
        try { wave.close() } finally { closed = true; source.close() }
    }
}
