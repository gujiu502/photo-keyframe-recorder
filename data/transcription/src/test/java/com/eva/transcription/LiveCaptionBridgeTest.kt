package com.eva.transcription

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class LiveCaptionBridgeTest {
    @Test fun optInTimestampInterimsAndExplanation() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val time = AtomicInteger(0)
        val called = AtomicInteger()
        val bridge = LiveCaptionBridge(scope, WindowRecognizer { window, receive ->
            called.incrementAndGet()
            assertEquals(16000, window.samples.size)
            receive("牛頓", false, 250)
            delay(20)
            receive("牛頓第二定律 F equals m a", true, 1000)
        }, { time.get().toLong() })
        val explanationCalls = AtomicInteger()
        try {
            bridge.configureInterpreter(LectureInterpreter { recent ->
                explanationCalls.incrementAndGet()
                assertEquals("牛頓第二定律 F equals m a", recent.last().text)
                "AI 測試解說：力、質量與加速度的關係。"
            })
            bridge.attachSession("synthetic", true, true)
            val window = AudioWindow("synthetic", 4000, FloatArray(16000) { if (it % 100 < 50) .2f else -.2f })
            assertFalse(bridge.offer(window))
            bridge.captions(true)
            bridge.interpretation(true)
            val start = System.nanoTime()
            assertTrue(bridge.offer(window))
            val result = withTimeout(5000) { bridge.state.first { it.explanations.isNotEmpty() } }
            println("MOCK segment-to-explanation latency ${(System.nanoTime() - start) / 1_000_000} ms (not network/real microphone)")
            assertEquals(FinalCaption(4000, 5000, "牛頓第二定律 F equals m a"), result.finals.single())
            assertEquals(result.finals.single(), result.explanations.single().source)
            assertEquals("", result.partial)
            assertEquals(1, explanationCalls.get())
            time.set(1000)
            assertTrue(bridge.offer(window.copy(startMs = 6000)))
            withTimeout(5000) { bridge.state.first { it.finals.size == 2 } }
            delay(100)
            assertEquals(1, explanationCalls.get())
            bridge.interpretation(false)
            assertTrue(bridge.offer(window.copy(startMs = 8000)))
            withTimeout(5000) { bridge.state.first { it.finals.size == 3 } }
            assertEquals(1, explanationCalls.get())
            bridge.attachSession("new", false, true)
            bridge.captions(true)
            assertFalse(bridge.offer(window.copy(sessionId = "new")))
            assertTrue(bridge.state.value.finals.isEmpty())
            assertEquals(3, called.get())
        } finally { scope.cancel() }
    }

    @Test fun disconnectedInterpreterDoesNotBlockCaptionsOrProducer() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val bridge = LiveCaptionBridge(scope, WindowRecognizer { w, receive -> receive("測試句 ${w.startMs}", true, 1000) })
        try {
            bridge.attachSession("test", true, true)
            bridge.configureInterpreter(LectureInterpreter { error("mock unavailable") })
            bridge.captions(true); bridge.interpretation(true)
            assertTrue(bridge.offer(AudioWindow("test", 0, FloatArray(16000))))
            withTimeout(5000) { bridge.state.first { it.interpretationStatus.contains("失敗") } }
            assertTrue(bridge.offer(AudioWindow("test", 1000, FloatArray(16000))))
            val state = withTimeout(5000) { bridge.state.first { it.finals.size == 2 } }
            assertTrue(state.explanations.isEmpty())
            assertEquals(2000L, state.finals.last().endMs)
        } finally { scope.cancel() }
    }
}
