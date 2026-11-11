package com.notetalker.app.sync

import java.net.URI
import java.net.URLDecoder

/** What the desktop pairing QR code carries. */
data class PairingLink(
    val relayUrl: String,
    val token: String,
    /** base64url of the 32-byte AES key. */
    val key: String,
    val expiresAt: Long,
)

sealed interface PairingParse {
    data class Ok(val link: PairingLink) : PairingParse
    data class Invalid(val reason: String) : PairingParse
}

object PairingLinkParser {
    private val TOKEN_RE = Regex("^[A-Za-z0-9_-]{32,128}$")
    private const val MAX_LIFETIME_MS = 15 * 60_000L
    private const val CLOCK_SKEW_MS = 2 * 60_000L

    /** @param allowCleartext permit http:// relays (debug builds only). */
    fun parse(text: String, now: Long, allowCleartext: Boolean): PairingParse {
        val uri = runCatching { URI(text.trim()) }.getOrNull()
            ?: return PairingParse.Invalid("Not a NoteTalker pairing code")
        if (uri.scheme != "notetalker" || uri.host != "pair") return PairingParse.Invalid("Not a NoteTalker pairing code")

        val params = (uri.rawQuery ?: "").split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to URLDecoder.decode(it.substring(i + 1), "UTF-8")
        }.toMap()

        if (params["v"] != "1") return PairingParse.Invalid("Unsupported pairing code version")
        val relay = normalizeRelayUrl(params["u"].orEmpty(), allowCleartext)
            ?: return PairingParse.Invalid(if (allowCleartext) "Invalid server address" else "Server address must use https")
        val token = params["t"].orEmpty()
        if (!TOKEN_RE.matches(token)) return PairingParse.Invalid("Invalid pairing token")
        val key = params["k"].orEmpty()
        if (SyncCrypto.decodeKey(key) == null) return PairingParse.Invalid("Invalid encryption key")
        val expires = params["e"]?.toLongOrNull() ?: return PairingParse.Invalid("Invalid pairing code")
        if (expires + CLOCK_SKEW_MS < now) return PairingParse.Invalid("This pairing code has expired. Generate a new one.")
        if (expires > now + MAX_LIFETIME_MS + CLOCK_SKEW_MS) return PairingParse.Invalid("Invalid pairing code")

        return PairingParse.Ok(PairingLink(relay, token, key, expires))
    }

    fun normalizeRelayUrl(raw: String, allowCleartext: Boolean): String? {
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (uri.host.isNullOrBlank() || uri.userInfo != null) return null
        if (scheme != "https" && !(allowCleartext && scheme == "http")) return null
        if (uri.rawQuery != null || uri.rawFragment != null) return null
        return raw.trim().trimEnd('/')
    }
}
