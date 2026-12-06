package com.marvinformatics.frameremote.cast

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.net.URI

class MediaHostTest {
    private val file = File.createTempFile("media", ".bin").apply {
        writeText("0123456789")
        deleteOnExit()
    }
    private val loopback = InetAddress.getByName("127.0.0.1")

    private fun serve(tv: String = "127.0.0.1") =
        URI(MediaHost.serve(loopback, tv, "mp4", Hosted("video/mp4", file.length()) { MediaHost.fileStream(file) }))

    private fun ask(url: URI, method: String = "GET", path: String = url.path, range: String? = null): String =
        Socket("127.0.0.1", url.port).use { s ->
            s.soTimeout = 3000
            val header = range?.let { "Range: $it\r\n" }.orEmpty()
            s.getOutputStream().write("$method $path HTTP/1.1\r\nHost: x\r\n$header\r\n".toByteArray())
            runCatching { s.getInputStream().readBytes().decodeToString() }.getOrDefault("")
        }

    @After
    fun stop() = MediaHost.stop()

    @Test
    fun servesTheWholeFile() {
        val reply = ask(serve())
        assertTrue(reply.startsWith("HTTP/1.1 200"))
        assertTrue(reply.contains("Content-Length: 10\r\n"))
        assertTrue(reply.endsWith("\r\n\r\n0123456789"))
    }

    @Test
    fun servesRanges() {
        val url = serve()
        assertTrue(ask(url, range = "bytes=2-4").let { it.contains("Content-Range: bytes 2-4/10") && it.endsWith("\r\n\r\n234") })
        assertTrue(ask(url, range = "bytes=7-").endsWith("\r\n\r\n789"))
        assertTrue(ask(url, range = "bytes=-2").endsWith("\r\n\r\n89"))
        assertTrue(ask(url, range = "bytes=50-").startsWith("HTTP/1.1 416"))
    }

    @Test
    fun headSendsNoBody() {
        assertTrue(ask(serve(), method = "HEAD").endsWith("Connection: close\r\n\r\n"))
    }

    @Test
    fun refusesOtherPaths() {
        assertTrue(ask(serve(), path = "/media.mp4").startsWith("HTTP/1.1 404"))
    }

    @Test
    fun answersOnlyTheTv() {
        assertEquals("", ask(serve(tv = "10.0.0.9")))
    }
}
