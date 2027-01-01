package io.github.longhangoc.nextpult

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ProtocolTest {
    private val key = ByteArray(32) { it.toByte() }
    private val note = Note("0|pkg|1", "Zalo", "Mẹ", "Ăn cơm chưa 🍚")

    @Test fun roundtrip() {
        assertEquals(note, open(seal(note, key), key))
        assertNotEquals(seal(note, key), seal(note, key))
    }

    @Test fun wrongKeyOrGarbage() {
        assertNull(open(seal(note, key), ByteArray(32)))
        for (bad in listOf("", "abc", "!!!", Base64.getEncoder().encodeToString(ByteArray(64)))) assertNull(open(bad, key))
    }

    @Test fun longVietnameseAndEmoji() {
        val long = "ế😀\"\n".repeat(2000)
        for (n in listOf(note.copy(text = long), Note(long, long, long, long), Note("x".repeat(5000), long, long, long))) {
            val payload = seal(n, key)
            assertTrue(Base64.getDecoder().decode(payload).size <= 2500)
            val out = open(payload, key)!!
            for (field in listOf(out.id, out.app, out.title, out.text)) {
                // A split surrogate pair does not survive a UTF-8 round trip.
                assertEquals(field, String(field.toByteArray(), Charsets.UTF_8))
                assertFalse(field.contains('?'))
            }
        }
        val cut = open(seal(note.copy(text = long), key), key)!!
        assertEquals("Mẹ", cut.title)
        assertTrue(cut.text.isNotEmpty() && long.startsWith(cut.text))
    }

    @Test fun pairingQr() {
        val p = Pairing("https://w.example", "tok:en", key)
        val back = parsePairing(p.toQr())!!
        assertEquals(p.url, back.url)
        assertEquals(p.token, back.token)
        assertArrayEquals(key, back.key)
    }

    @Test fun badQr() {
        val good = Pairing("https://w.example", "t", key).toQr()
        val bad = listOf(
            "rác", "{}", "https://w.example",
            good.replace("https", "http"),
            good.replace("\"v\":1", "\"v\":2"),
            good.replace("\"token\":\"t\"", "\"token\":\"\""),
            Pairing("https://w.example", "t", ByteArray(16)).toQr(),
        )
        for (qr in bad) assertNull(qr, parsePairing(qr))
    }

    @Test fun workerUrl() {
        assertEquals("https://w.example", parseWorkerUrl(" https://w.example/ "))
        assertEquals("https://w.example:8443", parseWorkerUrl("https://w.example:8443"))
        for (bad in listOf("http://w.example", "w.example", "https://", "https://a b", "https://u@w.example", "https://w.example/x", "https://w.example?x=1")) {
            assertNull(bad, parseWorkerUrl(bad))
        }
    }

    @Test fun filter() {
        fun f(pkg: String = "com.zalo", ongoing: Boolean = false, summary: Boolean = false, fp: String = "a", last: String? = null) =
            shouldForward(pkg, setOf("com.zalo", "io.github.longhangoc.nextpult"), ongoing, summary, fp, last)
        assertTrue(f())
        assertTrue(f(fp = "b", last = "a"))
        assertFalse(f(pkg = "io.github.longhangoc.nextpult"))
        assertFalse(f(pkg = "com.other"))
        assertFalse(f(ongoing = true))
        assertFalse(f(summary = true))
        assertFalse(f(last = "a"))
    }

    @Test fun httpOutcome() {
        assertEquals(Outcome.DONE, outcome(200))
        for (code in listOf(429, 500, 502, 503)) assertEquals(Outcome.RETRY, outcome(code))
        assertEquals(Outcome.UNPAIR, outcome(410))
        for (code in listOf(400, 404)) assertEquals(Outcome.DROP, outcome(code))
    }

    @Test fun queuedMessageBelongsToOnePairing() {
        val p = Pairing("https://w.example", "t", key)
        assertEquals(pairId(p), pairId(parsePairing(p.toQr())!!))
        assertNotEquals(pairId(p), pairId(Pairing(p.url, "t2", key)))
        assertNotEquals(pairId(p), pairId(Pairing(p.url, "t", ByteArray(32))))
    }

    @Test fun serverConfig() {
        val good = """{"senderId":"4","apiKey":"3","appId":"2","projectId":"1","extra":"x"}"""
        assertEquals("""{"projectId":"1","appId":"2","apiKey":"3","senderId":"4"}""".length, parseConfig(good)!!.length)
        for (bad in listOf("", "{}", good.replace("\"appId\":\"2\"", "\"appId\":\"\""), good.replace("\"apiKey\":\"3\",", ""))) {
            assertNull(bad, parseConfig(bad))
        }
    }

    @Test fun oldestMirroredNotificationsMakeRoom() {
        val active = (1..41).map { "n$it" to it.toLong() }.shuffled()
        assertEquals(listOf("n1", "n2"), toCancel(active, "new", 40))
        assertEquals(emptyList<String>(), toCancel(active.take(39), "new", 40))
        // Updating one that is already shown needs no room.
        assertEquals(listOf("n1"), toCancel(active, "n5", 40))
    }
}
