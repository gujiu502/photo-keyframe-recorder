package com.eva.recorderapp

import androidx.test.platform.app.InstrumentationRegistry
import com.eva.transcription.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

/** Runs only in the isolated test App with the actual Windows loopback relay and synthetic PCM. */
class PersonalApiEndToEndTest {
    @Test fun actualLocalAsrAndLmStudioFromAndroidSpeechTap() = runBlocking {
        val instrument=InstrumentationRegistry.getInstrumentation(); val context=instrument.targetContext
        val code=InstrumentationRegistry.getArguments().getString("pkrPairCode") ?: error("Isolated relay pairing required")
        val fixture=File(context.filesDir,"pkr-fixtures/synthetic-zh.pcm")
        check(fixture.isFile && fixture.length() in 32000..256000)
        val raw=fixture.readBytes(); val input=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val audio=ShortArray(96000); for(i in 0 until minOf(raw.size/2,audio.size)) audio[i]=input.getShort()
        val store=LocalApiPairStore(context); val controller=LiveSpeechController(context,NvidiaKeyStore(context),store)
        val id=UUID.randomUUID().toString()
        try {
            controller.pair(code); assertTrue(store.configured()); controller.selectLocal(true); controller.attachSession(id,true)
            controller.bridge.captions(true); controller.bridge.interpretation(true)
            val start=System.nanoTime()
            for(offset in audio.indices step 800) {
                val count=minOf(800,audio.size-offset); val part=audio.copyOfRange(offset,offset+count)
                controller.offerPcm(id,16000,1,offset.toLong(),part,count); delay(50)
            }
            val result=withTimeout(35_000){controller.bridge.state.first{it.explanations.isNotEmpty()}}
            assertTrue(result.finals.isNotEmpty()); assertTrue(result.finals.any{it.text.contains("運動")||it.text.contains("加速度")||it.text.contains("牛頓")})
            assertTrue(result.explanations.last().text.contains("質量") && result.explanations.last().text.contains("加速")); assertTrue(result.explanations.last().source.text.isNotBlank())
            val ms=(System.nanoTime()-start)/1_000_000
            println("REAL_LOCAL_API Android synthetic PCM to final caption and local model ${ms}ms including 6s paced input")
            println("REAL_LOCAL_API caption fixture: ${result.finals.joinToString(" | "){it.text}}")
            println("REAL_LOCAL_API explanation fixture: ${result.explanations.last().text}")
            assertTrue(File(context.filesDir,"keyframes/$id/live-transcript.txt").isFile)
        } finally { controller.attachSession(null,false); controller.clearPair() }
    }
}
