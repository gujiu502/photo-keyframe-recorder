package com.eva.cloud

import java.net.HttpURLConnection
import java.net.URL
import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class PrivateAssetTransportTest {
    private class Fake(url: URL, private val code: Int, private val location: String? = null): HttpURLConnection(url) {
        private val headers = mutableMapOf<String, String>()
        var disconnected = false
        override fun setRequestProperty(key: String, value: String) { headers[key] = value }
        override fun getRequestProperty(key: String) = headers[key]
        override fun getResponseCode() = code
        override fun getHeaderField(name: String) = if (name == "Location") location else null
        override fun getInputStream() = ByteArrayInputStream("fixture".toByteArray())
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun connect() {}
    }
    @Test fun direct200HasAuthAndBinaryAccept() {
        lateinit var connection: Fake
        val client = PrivateGitHub("owner/private", "synthetic-test-only") { url -> Fake(url, 200).also { connection = it } }
        assertEquals("fixture", client.asset(42).inputStream.bufferedReader().readText())
        assertEquals("Bearer synthetic-test-only", connection.getRequestProperty("Authorization"))
        assertEquals("application/octet-stream", connection.getRequestProperty("Accept"))
        assertFalse(connection.instanceFollowRedirects)
        assertEquals("api.github.com", connection.url.host)
    }
    @Test fun redirect302DropsTokenBeforeAssetHost() {
        val connections = mutableListOf<Fake>()
        val client = PrivateGitHub("owner/private", "synthetic-test-only") { url ->
            (if (connections.isEmpty()) Fake(url, 302, "https://release-assets.githubusercontent.com/mock-asset") else Fake(url, 200)).also { connections += it }
        }
        assertEquals("fixture", client.asset(42).inputStream.bufferedReader().readText())
        assertEquals(2, connections.size)
        assertTrue(connections.first().disconnected)
        assertNotNull(connections.first().getRequestProperty("Authorization"))
        assertNull(connections.last().getRequestProperty("Authorization"))
        assertEquals("release-assets.githubusercontent.com", connections.last().url.host)
        assertFalse(connections.last().instanceFollowRedirects)
    }
    @Test fun rejectUntrustedRedirectWithoutConnecting() {
        var calls = 0
        val client = PrivateGitHub("owner/private", "synthetic-test-only") { url -> calls++; Fake(url, 302, "https://example.invalid/asset") }
        assertTrue(runCatching { client.asset(42) }.isFailure)
        assertEquals(1, calls)
    }
}
