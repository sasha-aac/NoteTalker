package com.notetalker.app.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.notetalker.app.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
data class Pairing(
    val relayUrl: String,
    val token: String,
    val key: String,
    /** Highest relay revision this device has already pulled. */
    val lastRev: Long = 0,
)

/**
 * Keeps the relay token and encryption key encrypted at rest with a non-exportable Android Keystore key,
 * so they never sit in plain text in app storage or DataStore.
 */
@OptIn(ExperimentalEncodingApi::class)
@Singleton
class PairingStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("sync_secrets", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(load())

    val pairing: StateFlow<Pairing?> = state.asStateFlow()

    @Synchronized
    fun save(p: Pairing) {
        val encrypted = encrypt(SyncJson.encodeToString(p).toByteArray())
        prefs.edit().putString(PREF, encrypted).apply()
        state.value = p
    }

    @Synchronized
    fun clear() {
        prefs.edit().remove(PREF).apply()
        state.value = null
    }

    @Synchronized
    fun updateLastRev(rev: Long) {
        val current = state.value ?: return
        if (rev != current.lastRev) save(current.copy(lastRev = rev))
    }

    private fun load(): Pairing? {
        val stored = prefs.getString(PREF, null) ?: return null
        return runCatching { SyncJson.decodeFromString<Pairing>(String(decrypt(stored))) }
            .onFailure { e ->
                // Keystore key lost (e.g. backup restored on a new device): the user simply pairs again.
                AppLogger.e("PairingStore", "Could not read stored pairing", e)
                prefs.edit().remove(PREF).apply()
            }
            .getOrNull()
    }

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        return Base64.encode(cipher.iv + cipher.doFinal(plain))
    }

    private fun decrypt(stored: String): ByteArray {
        val raw = Base64.decode(stored)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        return cipher.doFinal(raw, 12, raw.size - 12)
    }

    private companion object {
        const val PREF = "pairing"
        const val ALIAS = "notetalker_sync_key"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
