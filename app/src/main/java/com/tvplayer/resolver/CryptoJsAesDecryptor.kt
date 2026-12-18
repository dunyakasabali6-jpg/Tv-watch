package com.tvplayer.resolver

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/** OpenSSL Salted__ / CryptoJS passphrase-compatible AES-CBC decoder. */
object CryptoJsAesDecryptor {
    private val saltedPrefix = "Salted__".toByteArray(StandardCharsets.US_ASCII)

    fun decryptOpenSsl(base64Ciphertext: String, passphrase: String): String? = runCatching {
        val raw = Base64.decode(base64Ciphertext.trim(), Base64.DEFAULT)
        if (raw.size <= 16 || !raw.copyOfRange(0, 8).contentEquals(saltedPrefix)) return null
        val salt = raw.copyOfRange(8, 16)
        val cipherBytes = raw.copyOfRange(16, raw.size)
        val (key, iv) = evpBytesToKey(passphrase.toByteArray(StandardCharsets.UTF_8), salt, 32, 16)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
    }.getOrNull()

    fun decryptWithKeyAndIv(base64Ciphertext: String, keyUtf8: String, ivUtf8: String): String? = runCatching {
        val cipherBytes = Base64.decode(base64Ciphertext.trim(), Base64.DEFAULT)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyUtf8.toByteArray(StandardCharsets.UTF_8), "AES"),
            IvParameterSpec(ivUtf8.toByteArray(StandardCharsets.UTF_8))
        )
        String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
    }.getOrNull()

    private fun evpBytesToKey(passphrase: ByteArray, salt: ByteArray, keyLen: Int, ivLen: Int): Pair<ByteArray, ByteArray> {
        val md5 = MessageDigest.getInstance("MD5")
        val totalBytes = keyLen + ivLen
        val derived = ByteArray(totalBytes)
        var offset = 0
        var previous: ByteArray? = null
        while (offset < totalBytes) {
            md5.reset()
            previous?.let(md5::update)
            md5.update(passphrase)
            md5.update(salt)
            val digest = md5.digest()
            val count = minOf(digest.size, totalBytes - offset)
            System.arraycopy(digest, 0, derived, offset, count)
            offset += count
            previous = digest
        }
        return derived.copyOfRange(0, keyLen) to derived.copyOfRange(keyLen, totalBytes)
    }
}
