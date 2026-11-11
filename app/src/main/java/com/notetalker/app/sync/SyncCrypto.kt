package com.notetalker.app.sync

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Wire format shared with the Firefox extension (extension/crypto.js):
 * `blob = base64url(iv[12] || AES-256-GCM(ciphertext || tag[16]))`, AAD = note uuid (lowercase ASCII).
 * Binding the uuid as AAD stops the relay from swapping blobs between notes.
 */
@OptIn(ExperimentalEncodingApi::class)
object SyncCrypto {
    private const val IV_LEN = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()
    private val b64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

    fun encodeKey(bytes: ByteArray): String = b64.encode(bytes)
    fun decodeKey(text: String): ByteArray? = runCatching { b64.decode(text) }.getOrNull()?.takeIf { it.size == 32 }

    fun encrypt(
        key: ByteArray,
        uuid: String,
        plaintext: ByteArray,
        iv: ByteArray = ByteArray(IV_LEN).also(random::nextBytes),
    ): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(uuid.lowercase().toByteArray(Charsets.US_ASCII))
        return b64.encode(iv + cipher.doFinal(plaintext))
    }

    /** Throws when the blob was tampered with, is truncated, or belongs to a different uuid. */
    fun decrypt(key: ByteArray, uuid: String, blob: String): ByteArray {
        val raw = b64.decode(blob)
        require(raw.size >= IV_LEN + TAG_BITS / 8) { "Blob too short" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, raw.copyOfRange(0, IV_LEN)))
        cipher.updateAAD(uuid.lowercase().toByteArray(Charsets.US_ASCII))
        return cipher.doFinal(raw, IV_LEN, raw.size - IV_LEN)
    }
}
