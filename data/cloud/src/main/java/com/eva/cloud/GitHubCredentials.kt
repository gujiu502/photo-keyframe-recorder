package com.eva.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Separate Keystore keys + noBackup encrypted files. Never return secrets to UI or logs. */
class GitHubCredentials(context: Context, val purpose: Purpose) {
    enum class Purpose { BACKUP, UPDATE }
    private val alias = "github-${purpose.name.lowercase()}-v1"
    private val file = AtomicFile(File(context.noBackupFilesDir, "$alias.key"))
    private fun existing() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(alias, null) as? SecretKey
    fun configured() = file.baseFile.exists()
    fun save(input: String) {
        val value = input.trim()
        require(valid(value)) { "請使用僅授權指定私有儲存庫的 fine-grained PAT" }
        val key = existing() ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val bytes = value.toByteArray(Charsets.UTF_8)
        try {
            val encrypted = cipher.doFinal(bytes)
            check(cipher.iv.size == 12)
            val out = file.startWrite()
            try { out.write(cipher.iv); out.write(encrypted); file.finishWrite(out) }
            catch (e: Exception) { file.failWrite(out); throw e }
        } finally { bytes.fill(0) }
    }
    fun read(): String = try {
        val bytes = file.readFully()
        check(bytes.size in 29..384)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, requireNotNull(existing()), GCMParameterSpec(128, bytes, 0, 12)) }
        val plain = cipher.doFinal(bytes, 12, bytes.size - 12)
        try { plain.toString(Charsets.UTF_8) } finally { plain.fill(0) }
    } catch (_: Exception) { error("無法讀取 GitHub 授權，請重新設定") }
    fun clear() { file.delete(); check(!configured()) }
    companion object { fun valid(value: String) = value.matches(Regex("github_pat_[A-Za-z0-9_]{20,250}")) }
}
