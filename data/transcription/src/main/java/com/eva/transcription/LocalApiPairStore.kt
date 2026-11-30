package com.eva.transcription

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Per-install relay pairing credentials only; independent from any NVIDIA credential. */
@Singleton class LocalApiPairStore @Inject constructor(@ApplicationContext context: Context) {
    private val alias = "pkr-local-pair-v1"
    private val file = AtomicFile(File(context.noBackupFilesDir, "$alias.key"))
    private val format = Regex("[A-Za-z0-9_-]{43}")
    fun configured() = file.baseFile.isFile
    private fun existing(): SecretKey? = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(alias, null) as? SecretKey
    fun save(token: String) {
        require(format.matches(token))
        val key = existing() ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()); generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val bytes = token.toByteArray(Charsets.US_ASCII)
        try { val encrypted = cipher.doFinal(bytes); val stream=file.startWrite()
            try { stream.write(cipher.iv);stream.write(encrypted);file.finishWrite(stream) } catch(e:Exception){file.failWrite(stream);throw e}
        } finally { bytes.fill(0) }
    }
    fun read(): String = try {
        val payload=file.readFully(); check(payload.size==12+43+16)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, requireNotNull(existing()), GCMParameterSpec(128,payload,0,12)) }
        val bytes=cipher.doFinal(payload,12,payload.size-12);try { bytes.toString(Charsets.US_ASCII).also { check(format.matches(it)) } } finally { bytes.fill(0) }
    } catch(_:Exception){ error("本機 API 配對已失效，請重新配對") }
    fun clear(){ file.delete(); check(!configured()) }
}
