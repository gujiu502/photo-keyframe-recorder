package com.eva.transcription

import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** The phone's loopback is explicitly mapped to the Windows relay via authorized adb reverse. */
class PersonalRelayClient(private val token: String? = null) {
    fun pair(code: String): String {
        require(code.matches(Regex("[0-9]{8}")))
        return post("/pair", JSONObject().put("code", code).toString().toByteArray(Charsets.UTF_8), "application/json", false).getString("token").also {
            check(it.matches(Regex("[A-Za-z0-9_-]{43}")))
        }
    }
    suspend fun recognize(window: AudioWindow, callback: suspend (String, Boolean, Long) -> Unit) {
        require(window.samples.size in 1600..128000)
        val bytes = ByteArray(window.samples.size * 2)
        for (i in window.samples.indices) {
            val n = (window.samples[i].coerceIn(-1f, 1f) * 32768f).roundToInt().coerceIn(-32768,32767)
            bytes[2*i] = n.toByte(); bytes[2*i+1] = (n shr 8).toByte()
        }
        val result = post("/v1/asr", bytes, "application/octet-stream", true).getJSONArray("segments")
        // One local batch is a coherent finalized caption; avoid explaining a fragment before
        // the rest of that window has arrived. Timestamp covers the actual capture window.
        val texts = mutableListOf<String>(); var endMs = 0L
        for (i in 0 until result.length()) {
            val item = result.getJSONObject(i); val text = item.getString("text").trim()
            if (text.isNotBlank()) { texts += text; endMs = maxOf(endMs, item.getLong("endMs").coerceIn(0L, window.samples.size.toLong()/16)) }
        }
        if (texts.isNotEmpty()) callback(texts.joinToString("，"), true, endMs)
    }
    suspend fun explain(recent: List<FinalCaption>): String {
        val data = JSONArray(); recent.takeLast(4).forEach { data.put(JSONObject().put("startMs", it.startMs).put("endMs", it.endMs).put("text", it.text.take(1000))) }
        return post("/v1/explain", JSONObject().put("recent", data).toString().toByteArray(Charsets.UTF_8), "application/json", true).getString("text").trim().take(400)
    }
    private fun post(path: String, body: ByteArray, mime: String, auth: Boolean): JSONObject {
        require(path in setOf("/pair", "/v1/asr", "/v1/explain"))
        val c = (URL("http://127.0.0.1:18765$path").openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            instanceFollowRedirects = false; requestMethod = "POST"; doOutput = true
            connectTimeout = 2500; readTimeout = 22000
            setRequestProperty("Content-Type", mime)
            if (auth) setRequestProperty("Authorization", "Bearer ${requireNotNull(token)}")
            setFixedLengthStreamingMode(body.size)
        }
        return try {
            c.outputStream.use { it.write(body) }
            check(c.responseCode == 200) { "本機 API 未配對、忙碌或暫時不可用" }
            val json = c.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(4096)
                while (true) { val n = input.read(buf); if (n < 0) break; check(out.size()+n <= 65536); out.write(buf,0,n) }; out.toString("UTF-8")
            }
            JSONObject(json)
        } finally { c.disconnect() }
    }
}
