package com.notetalker.app.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

class RelayException(val status: Int, message: String) : IOException(message)

@Serializable
data class RelayRecord(val uuid: String, val rev: Long, val blob: String)

@Serializable
data class ChangesResponse(val records: List<RelayRecord> = emptyList(), val latest: Long = 0, val more: Boolean = false)

@Serializable
data class PushRecord(val uuid: String, val baseRev: Long, val blob: String)

@Serializable
private data class PushRequest(val records: List<PushRecord>)

@Serializable
data class PushResult(val uuid: String, val status: String, val rev: Long = 0)

@Serializable
data class PushResponse(val results: List<PushResult> = emptyList(), val latest: Long = 0)

@Singleton
class RelayClient @Inject constructor() {

    suspend fun changes(p: Pairing, since: Long): ChangesResponse =
        request(p, "GET", "/v1/changes?since=$since", null)

    suspend fun push(p: Pairing, records: List<PushRecord>): PushResponse =
        request(p, "POST", "/v1/push", SyncJson.encodeToString(PushRequest(records)))

    private suspend inline fun <reified T> request(p: Pairing, method: String, path: String, body: String?): T =
        withContext(Dispatchers.IO) {
            val conn = (URL(p.relayUrl + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Authorization", "Bearer ${p.token}")
                setRequestProperty("Accept", "application/json")
                instanceFollowRedirects = false
            }
            try {
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) throw RelayException(code, errorMessage(code, text))
                SyncJson.decodeFromString<T>(text)
            } finally {
                conn.disconnect()
            }
        }

    private fun errorMessage(code: Int, body: String): String = when (code) {
        401 -> "Pairing is no longer valid. Pair again."
        429 -> "Server is rate limiting requests"
        else -> Regex("\"error\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1) ?: "Server error ($code)"
    }
}
