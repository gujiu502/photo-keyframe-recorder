package com.eva.database

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The experimental recorder's canonical, recoverable PCM WAV container. No codec pipeline can lose samples. */
class PcmWaveFile(val file: File, val sampleRate: Int, val channels: Int) : Closeable {
    private val output = RandomAccessFile(file, "rw")
    private val bytes = ByteArray(64 * 1024)
    @Volatile var framesWritten: Long = 0; private set
    val positionMs get() = framesWritten * 1000 / sampleRate
    private var closed = false
    init {
        require(sampleRate in 8000..48000 && channels in 1..2)
        check(output.length() == 0L) { "PCM output must be a new file" }
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(36).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(channels.toShort()).putInt(sampleRate).putInt(sampleRate * channels * 2)
            .putShort((channels * 2).toShort()).putShort(16).put("data".toByteArray()).putInt(0)
        output.write(header.array()); output.fd.sync()
    }
    fun append(pcm: ShortArray, count: Int) {
        check(!closed); require(count in 1..pcm.size && count % channels == 0)
        val length = count * 2L
        check(framesWritten * channels * 2 + length <= MAX_DATA) { "錄音已達 WAV 容量上限，請保存目前錄音" }
        var offset = 0
        while (offset < count) {
            val take = minOf(count - offset, bytes.size / 2)
            for (i in 0 until take) { val v = pcm[offset + i].toInt(); bytes[i * 2] = v.toByte(); bytes[i * 2 + 1] = (v shr 8).toByte() }
            output.write(bytes, 0, take * 2); offset += take
        }
        framesWritten += count / channels
    }
    fun checkpoint() {
        check(!closed)
        val end = output.filePointer
        writeSizes(output, framesWritten * channels * 2)
        output.seek(end); output.fd.sync()
    }
    override fun close() {
        if (closed) return
        try { checkpoint() } finally { closed = true; output.close() }
    }
    companion object {
        private const val MAX_DATA = 0xffff_ffffL - 36
        private fun writeSizes(file: RandomAccessFile, size: Long) {
            require(size in 0..MAX_DATA)
            fun writeLe(value: Long) { file.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value.toInt()).array()) }
            file.seek(4); writeLe(size + 36); file.seek(40); writeLe(size)
        }
        /** Only the exact canonical header made by this recorder; never touches existing non-PCM files. */
        fun repairInterrupted(file: File): Long {
            require(file.name.endsWith(".wav", true))
            RandomAccessFile(file, "rw").use { f ->
                check(f.length() >= 44)
                val h = ByteArray(44); f.readFully(h)
                check(String(h, 0, 4) == "RIFF" && String(h, 8, 8) == "WAVEfmt " && String(h, 36, 4) == "data")
                val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
                val channels = b.getShort(22).toInt(); val rate = b.getInt(24)
                check(b.getInt(16) == 16 && b.getShort(20).toInt() == 1 && channels in 1..2 && rate in 8000..48000 && b.getShort(34).toInt() == 16 && b.getShort(32).toInt() == channels * 2 && b.getInt(28) == rate * channels * 2)
                val bytes = (f.length() - 44) / (channels * 2) * (channels * 2)
                check(bytes in 0..MAX_DATA)
                if (f.length() != bytes + 44) f.setLength(bytes + 44) // only an incomplete trailing sample frame
                writeSizes(f, bytes); f.fd.sync()
                return bytes / (channels * 2) * 1000 / rate
            }
        }
    }
}
