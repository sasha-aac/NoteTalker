package com.notetalker.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingLinkParserTest {
    private val now = 1_700_000_000_000L
    private val token = "A".repeat(43)
    private val key = "AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA"

    private fun link(
        u: String = "https%3A%2F%2Fnotes.example.com",
        t: String = token,
        k: String = key,
        e: Long = now + 300_000,
        v: String = "1",
        base: String = "notetalker://pair",
    ) = "$base?v=$v&u=$u&t=$t&k=$k&e=$e"

    private fun parse(text: String, cleartext: Boolean = false) = PairingLinkParser.parse(text, now, cleartext)

    @Test
    fun `accepts a valid link`() {
        val ok = parse(link()) as PairingParse.Ok
        assertEquals("https://notes.example.com", ok.link.relayUrl)
        assertEquals(token, ok.link.token)
        assertEquals(key, ok.link.key)
    }

    @Test
    fun `keeps a path prefix and strips a trailing slash`() {
        val ok = parse(link(u = "https%3A%2F%2Fexample.com%2Fnt%2F")) as PairingParse.Ok
        assertEquals("https://example.com/nt", ok.link.relayUrl)
    }

    @Test
    fun `rejects other schemes and hosts`() {
        assertTrue(parse(link(base = "http://pair")) is PairingParse.Invalid)
        assertTrue(parse(link(base = "notetalker://evil")) is PairingParse.Invalid)
        assertTrue(parse("https://example.com") is PairingParse.Invalid)
        assertTrue(parse("not a url at all") is PairingParse.Invalid)
    }

    @Test
    fun `requires https unless cleartext is allowed`() {
        val http = link(u = "http%3A%2F%2F192.168.1.5%3A8787")
        assertTrue(parse(http) is PairingParse.Invalid)
        assertEquals("http://192.168.1.5:8787", (parse(http, cleartext = true) as PairingParse.Ok).link.relayUrl)
    }

    @Test
    fun `rejects other url schemes and credentials in the url`() {
        assertTrue(parse(link(u = "file%3A%2F%2F%2Fetc%2Fpasswd"), cleartext = true) is PairingParse.Invalid)
        assertTrue(parse(link(u = "https%3A%2F%2Fuser%3Apw%40example.com")) is PairingParse.Invalid)
    }

    @Test
    fun `rejects bad token and key`() {
        assertTrue(parse(link(t = "short")) is PairingParse.Invalid)
        assertTrue(parse(link(t = "bad token!" + "A".repeat(40))) is PairingParse.Invalid)
        assertTrue(parse(link(k = "AQID")) is PairingParse.Invalid)
    }

    @Test
    fun `rejects expired and implausibly distant expiry`() {
        assertTrue(parse(link(e = now - 10 * 60_000)) is PairingParse.Invalid)
        assertTrue(parse(link(e = now + 24 * 3_600_000)) is PairingParse.Invalid)
        // small clock skew is tolerated
        assertTrue(parse(link(e = now - 60_000)) is PairingParse.Ok)
    }

    @Test
    fun `rejects unknown version`() {
        assertTrue(parse(link(v = "2")) is PairingParse.Invalid)
    }

    @Test
    fun `normalizeRelayUrl rejects query and fragment`() {
        assertNull(PairingLinkParser.normalizeRelayUrl("https://example.com?x=1", false))
        assertNull(PairingLinkParser.normalizeRelayUrl("https://example.com#f", false))
    }
}
