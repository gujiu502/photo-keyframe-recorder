package com.eva.transcription

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/** A second-stage queue for the optional speech side. The producer copies only a 50 ms block. */
class PcmSpeechTap(private val scope: CoroutineScope, private val bridge: LiveCaptionBridge) {
    private data class Block(val id: String, val rate: Int, val channels: Int, val startFrame: Long, val samples: ShortArray)
    private val input = Channel<Block>(8)
    private val worker = scope.launch {
        var current: String? = null; var rate = 0; var channels = 0; var expected = -1L
        var resampler: Pcm16kResampler? = null
        var window = FloatArray(32_000); var count = 0; var windowStart = 0L
        fun flush(id: String) {
            if (count >= 3_200) bridge.offer(AudioWindow(id, windowStart, window.copyOf(count)))
            count = 0
        }
        for (block in input) {
            if (!bridge.wantsAudio(block.id)) { current = null; expected = -1; count = 0; continue }
            if (current != block.id || rate != block.rate || channels != block.channels || expected != block.startFrame) {
                if (current == block.id) flush(block.id)
                current = block.id; rate = block.rate; channels = block.channels; windowStart = block.startFrame * 1000 / rate
                window = FloatArray(bridge.windowSamples(block.id)); count = 0
                resampler = Pcm16kResampler(rate) { value ->
                    window[count++] = value
                    if (count == window.size) { bridge.offer(AudioWindow(block.id, windowStart, window)); val ms = window.size / 16; window = FloatArray(bridge.windowSamples(block.id)); count = 0; windowStart += ms }
                }
            }
            for (i in block.samples.indices step channels) {
                var sum = 0; repeat(channels) { sum += block.samples[i + it].toInt() }
                resampler?.push(sum / (32768f * channels))
            }
            expected = block.startFrame + block.samples.size / channels
        }
    }
    fun offer(id: String, rate: Int, channels: Int, frame: Long, samples: ShortArray, count: Int): Boolean {
        if (!bridge.wantsAudio(id)) return false
        if (count !in 1..samples.size || channels !in 1..2 || count % channels != 0) return false
        val ok = input.trySend(Block(id, rate, channels, frame, samples.copyOf(count))).isSuccess
        if (!ok) bridge.reportDroppedWindow(id)
        return ok
    }
}
