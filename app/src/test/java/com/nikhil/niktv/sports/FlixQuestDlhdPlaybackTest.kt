package com.nikhil.niktv.sports

import java.nio.ByteBuffer
import java.util.Base64
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class FlixQuestDlhdPlaybackTest {
    @Test fun sealedPlaylistUsesMediaSequenceCounterAndPreservesDirectives() {
        val key = ByteArray(16) { it.toByte() }
        fun seal(value: String, sequence: Long): String {
            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(ByteBuffer.allocate(16).putLong(0).putLong(sequence).array()))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.doFinal(value.toByteArray()))
        }
        val body = "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:41\n#EXTINF:6,\n${seal("https://media.example.test/a.ts",41)}\n#EXTINF:6,\n${seal("https://media.example.test/b.ts",42)}\n"
        val decoded = decryptFlixQuestDlhdPlaylist(body, key)
        assertTrue(decoded.contains("#EXT-X-MEDIA-SEQUENCE:41"))
        assertTrue(decoded.contains("https://media.example.test/a.ts"))
        assertTrue(decoded.contains("https://media.example.test/b.ts"))
    }
    @Test fun transportUnwrapsRawGzipAndWebpWithoutChangingTsPayload() {
        val ts = ByteArray(376) { 0x13 }.apply { this[0]=0x47; this[188]=0x47 }
        assertArrayEquals(ts, unwrapFlixQuestDlhdSegment(ts))
        assertArrayEquals(ts, unwrapFlixQuestDlhdSegment("TIKTIKRAW".toByteArray() + ts))
        val gz = ByteArrayOutputStream().also { target -> GZIPOutputStream(target).use { it.write(ts) } }.toByteArray()
        assertArrayEquals(ts, unwrapFlixQuestDlhdSegment("TIKTIKTSGZ".toByteArray() + gz))
        val size = ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(ts.size).array()
        val webp = "RIFF".toByteArray() + ByteArray(4) + "WEBPEXIF".toByteArray() + size + ts
        assertArrayEquals(ts, unwrapFlixQuestDlhdSegment(webp))
    }
    @Test fun invalidTransportFailsInsteadOfPassingHtmlToPlayer() {
        try { unwrapFlixQuestDlhdSegment("<html>unavailable</html>".toByteArray()); fail("HTML accepted") }
        catch (_: java.io.IOException) { }
    }
    @Test fun relaySignsAndRewritesManifestAndReleasesItsListener() {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1",0),0)
        var authorized = false
        val ts = ByteArray(376) { 0x13 }.apply { this[0]=0x47; this[188]=0x47 }
        server.createContext("/") { exchange ->
            val response = when (exchange.requestURI.path) {
                "/api/playlist-token" -> """{"token":"fixture","ttl":120}""".toByteArray()
                "/index.m3u8" -> { authorized = exchange.requestURI.rawQuery.contains("t=fixture"); "#EXTM3U\n#EXTINF:6,\n/media.ts\n".toByteArray() }
                else -> "TIKTIKRAW".toByteArray() + ts
            }
            exchange.sendResponseHeaders(200,response.size.toLong()); exchange.responseBody.use { it.write(response) }
        }
        server.start()
        val base = "http://127.0.0.1:${server.address.port}"
        val source = base.toHttpUrlOrNull()!!
        val relay = FlixQuestDlhdPlayback(FlixQuestDlhdConfig(source.resolve("index.m3u8")!!,"fixture","",base)).open()
        try {
            val manifest = java.net.URI(relay.url).toURL().readText()
            assertTrue(authorized)
            assertFalse(manifest.contains(base))
            val path = manifest.lineSequence().first { it.startsWith('/') }
            val segment = java.net.URI(relay.url).resolve(path).toURL().readBytes()
            assertArrayEquals(ts, segment)
        } finally { relay.close(); server.stop(0) }
    }
    @Test fun loaderConfigRequiresMatchingEdgeOrigin() {
        assertNotNull(parseFlixQuestDlhdConfig("const SRC='https://edge.example.test/live.m3u8'; const EDGE='https://edge.example.test'; const CHANNEL='51';", "https://embed.example.test"))
        assertNull(parseFlixQuestDlhdConfig("const SRC='https://edge.example.test/live.m3u8'; const EDGE='https://other.example.test'; const CHANNEL='51';", "https://embed.example.test"))
    }
}
