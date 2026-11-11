package com.notetalker.app.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SyncCryptoTest {
    private val vector = Json.parseToJsonElement(
        javaClass.getResourceAsStream("/crypto-vector.json")!!.bufferedReader().use { it.readText() },
    ).jsonObject
    private val key = SyncCrypto.decodeKey(vector.getValue("key").jsonPrimitive.content)!!
    private val uuid = vector.getValue("uuid").jsonPrimitive.content
    private val plaintext = vector.getValue("plaintext").jsonPrimitive.content
    private val blob = vector.getValue("blob").jsonPrimitive.content

    @Test
    fun `decrypts a blob produced by the extension`() {
        assertEquals(plaintext, String(SyncCrypto.decrypt(key, uuid, blob), Charsets.UTF_8))
    }

    @Test
    fun `matches the extension byte for byte for a fixed iv`() {
        val iv = ByteArray(12) { (0xA0 + it).toByte() }
        assertEquals(blob, SyncCrypto.encrypt(key, uuid, plaintext.toByteArray(Charsets.UTF_8), iv))
    }

    @Test
    fun `round trips with a random iv and never reuses one`() {
        val a = SyncCrypto.encrypt(key, uuid, "hello".toByteArray())
        val b = SyncCrypto.encrypt(key, uuid, "hello".toByteArray())
        assertNotEquals(a, b)
        assertEquals("hello", String(SyncCrypto.decrypt(key, uuid, a)))
    }

    @Test
    fun `uuid is authenticated so blobs cannot be swapped between notes`() {
        assertThrows(Exception::class.java) {
            SyncCrypto.decrypt(key, "33333333-3333-4333-8333-333333333333", blob)
        }
    }

    @Test
    fun `tampered or truncated blobs are rejected`() {
        val flipped = blob.dropLast(1) + if (blob.last() == 'A') 'B' else 'A'
        assertThrows(Exception::class.java) { SyncCrypto.decrypt(key, uuid, flipped) }
        assertThrows(Exception::class.java) { SyncCrypto.decrypt(key, uuid, "AAAA") }
    }

    @Test
    fun `decodeKey requires exactly 32 bytes`() {
        assertNull(SyncCrypto.decodeKey("AQID"))
        assertNull(SyncCrypto.decodeKey("!!!"))
    }
}
