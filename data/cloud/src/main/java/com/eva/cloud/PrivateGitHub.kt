package com.eva.cloud

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class GitHubHttpError(val code: Int) : IOException("GitHub HTTP $code")

/** Fixed API origins; no auth on redirects, no arbitrary upload URL from JSON. */
class PrivateGitHub(private val fullName: String, private val token: String, private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }) {
    init { require(validRepo(fullName)) }
    private val path = "/repos/$fullName"
    fun repository(): JSONObject = json("")
    fun requirePrivate(expectedId: Long? = null, independent: Boolean = false): Long {
        val repo = repository()
        val id = repo.getLong("id")
        check(matchesPrivateRepo(fullName, repo.getString("full_name"), repo.getBoolean("private"), repo.getString("visibility"), repo.getBoolean("fork"), independent, id, expectedId)) { "指定庫並非已驗證的獨立私人儲存庫" }
        return id
    }
    fun json(suffix: String, body: JSONObject? = null): JSONObject {
        val connection = api(suffix, "application/vnd.github+json", body)
        return try { JSONObject(readSmall(connection)) } finally { connection.disconnect() }
    }
    fun text(suffix: String): String {
        val c = api(suffix, "application/vnd.github+json")
        return try { readSmall(c) } finally { c.disconnect() }
    }
    fun asset(id: Long): HttpURLConnection {
        require(id > 0)
        val initial = URL("https://api.github.com$path/releases/assets/$id")
        val first = open(initial, "application/octet-stream", true)
        // GitHub documents 200 or 302. Reject all other redirects and never carry auth.
        if (first.responseCode == 200) return first
        if (first.responseCode != 302) { val status = first.responseCode; first.disconnect(); throw GitHubHttpError(status) }
        val location = try { URL(initial, requireNotNull(first.getHeaderField("Location"))) } finally { first.disconnect() }
        check(isAssetRedirect(location)) { "不受信任的資產下載位置" }
        return checked(open(location, "application/octet-stream", false))
    }
    suspend fun upload(releaseId: Long, name: String, file: File, stillEnabled: () -> Boolean): JSONObject {
        require(releaseId > 0 && name.matches(Regex("[a-zA-Z0-9_.-]+")))
        require(file.length() in 1 until 2L * 1024 * 1024 * 1024)
        val c = open(URL("https://uploads.github.com$path/releases/$releaseId/assets?name=$name"), "application/vnd.github+json", true)
        try {
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/zip")
            c.setFixedLengthStreamingMode(file.length())
            c.outputStream.use { out -> file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive(); check(stillEnabled())
                    val n = input.read(buffer); if (n < 0) break; out.write(buffer, 0, n)
                }
            } }
            checked(c)
            return JSONObject(readSmall(c))
        } finally { c.disconnect() }
    }
    private fun api(suffix: String, accept: String, body: JSONObject? = null): HttpURLConnection {
        require(suffix.isEmpty() || suffix.startsWith('/'))
        val c = open(URL("https://api.github.com$path$suffix"), accept, true)
        try {
            if (body != null) {
                c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
                val bytes = body.toString().toByteArray(Charsets.UTF_8); c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            return checked(c)
        } catch (e: Exception) { c.disconnect(); throw e }
    }
    private fun open(url: URL, accept: String, authenticated: Boolean): HttpURLConnection {
        check(url.protocol == "https" && url.userInfo == null && url.port in setOf(-1, 443))
        if (authenticated) check(url.host in setOf("api.github.com", "uploads.github.com"))
        return connectionFactory(url).apply {
            instanceFollowRedirects = false; connectTimeout = 30000; readTimeout = 60000
            setRequestProperty("User-Agent", "PhotoKeyframeRecorder")
            setRequestProperty("Accept", accept)
            if (authenticated) { setRequestProperty("Authorization", "Bearer $token"); setRequestProperty("X-GitHub-Api-Version", "2022-11-28") }
        }
    }
    private fun checked(c: HttpURLConnection): HttpURLConnection {
        val code = c.responseCode
        if (code !in 200..299) { c.disconnect(); throw GitHubHttpError(code) }
        return c
    }
    companion object {
        const val UPDATE_REPO = "gujiu502/photo-keyframe-recorder"
        fun validRepo(value: String) = value.matches(Regex("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}")) && value.substringAfter('/') !in setOf(".", "..")
        fun matchesPrivateRepo(requested: String, actual: String, isPrivate: Boolean, visibility: String, fork: Boolean, independent: Boolean, id: Long, expectedId: Long?) =
            isPrivate && visibility == "private" && requested.equals(actual, true) && id > 0 && (expectedId == null || id == expectedId) && (!independent || !fork)
        fun matchesBackupAsset(state: String, actualSize: Long, size: Long, digest: String, expectedDigest: String) =
            state == "uploaded" && size > 0 && actualSize == size && digest == expectedDigest && expectedDigest.matches(Regex("sha256:[a-f0-9]{64}"))
        fun isAssetRedirect(url: URL) = url.protocol == "https" && url.userInfo == null && url.port in setOf(-1, 443) && url.host in setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com")
        fun readSmall(c: HttpURLConnection): String = c.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
            while (true) { val n = input.read(buffer); if (n < 0) break; check(out.size() + n <= 2 * 1024 * 1024); out.write(buffer, 0, n) }
            out.toString("UTF-8")
        }
    }
}
