package com.eva.recorder.data

import com.eva.database.PcmWaveFile
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PcmWaveFileTest {
    @Test fun exactStereoFramesAndRepairStaleHeader() {
        val file = File.createTempFile("pkr-wave-fixture", ".wav")
        try {
            PcmWaveFile(file, 44100, 2).use { wav ->
                repeat(10) { wav.append(shortArrayOf(123, -123, 32767, -32768), 4) }
                assertEquals(20, wav.framesWritten)
            }
            assertEquals(44 + 80L, file.length())
            RandomAccessFile(file, "rw").use { f -> f.seek(4); f.write(ByteArray(4)); f.seek(40); f.write(ByteArray(4)); f.seek(f.length()); f.write(byteArrayOf(1, 2, 3, 4)) }
            PcmWaveFile.repairInterrupted(file)
            val raw = file.readBytes(); val header = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(84, header.getInt(40)); assertEquals(120, header.getInt(4)); assertEquals(123.toShort(), header.getShort(44)); assertEquals((-123).toShort(), header.getShort(46))
        } finally { file.delete() }
    }
    @Test fun longLogicalWaveLengthNoOverflow() {
        val file = File.createTempFile("pkr-long-wave-fixture", ".wav")
        try {
            PcmWaveFile(file, 44100, 1).close()
            // Simulate interrupted app at 125 min with a sparse synthetic audio file.
            RandomAccessFile(file, "rw").use { it.setLength(44 + 44100L * 7500 * 2) }
            assertEquals(7_500_000L, PcmWaveFile.repairInterrupted(file))
            assertEquals(661_500_044L, file.length())
        } finally { file.delete() }
    }
}
