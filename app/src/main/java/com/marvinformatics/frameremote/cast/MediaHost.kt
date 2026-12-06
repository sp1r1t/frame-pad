package com.marvinformatics.frameremote.cast

import com.marvinformatics.frameremote.tv.AvTransport
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.math.min

/** One file the TV may fetch. [open] must return a fresh, seekable stream. */
class Hosted(val mime: String, val length: Long, val open: () -> FileInputStream)

/**
 * A one-file web server the TV streams from while casting. It answers only the
 * TV's address, only under an unguessable path, and only until [stop].
 */
object MediaHost {
    private var server: ServerSocket? = null

    @Synchronized
    fun serve(phone: InetAddress, tvIp: String, extension: String, file: Hosted): String {
        stop()
        val socket = ServerSocket(0, 8, phone)
        server = socket
        val path = "/${UUID.randomUUID()}/media.$extension"
        thread(name = "media-host", isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                if (client.inetAddress.hostAddress != tvIp) {
                    runCatching { client.close() }
                    continue
                }
                thread(name = "media-request", isDaemon = true) {
                    runCatching { client.use { answer(it, path, file) } }
                }
            }
        }
        return "http://${phone.hostAddress}:${socket.localPort}$path"
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
    }

    private fun answer(client: Socket, path: String, file: Hosted) {
        client.soTimeout = 15000
        val input = client.getInputStream()
        val request = line(input)?.split(' ') ?: return
        var range: String? = null
        var headers = 0
        while (headers++ < 100) {
            val header = line(input) ?: return
            if (header.isEmpty()) break
            if (header.startsWith("range:", ignoreCase = true)) range = header.substringAfter(':').trim()
        }
        val output = client.getOutputStream()
        if (request.size < 2 || request[1] != path || request[0] !in listOf("GET", "HEAD")) {
            output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        var from = 0L
        var to = file.length - 1
        val match = range?.let { Regex("bytes=(\\d*)-(\\d*)").find(it) }
        if (match != null) {
            val (a, b) = match.destructured
            if (a.isEmpty()) {
                from = (file.length - (b.toLongOrNull() ?: 0)).coerceAtLeast(0)
            } else {
                from = a.toLong()
                b.toLongOrNull()?.let { to = min(it, to) }
            }
        }
        if (from > to) {
            output.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */${file.length}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val head = buildString {
            append(if (match != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: ${file.mime}\r\n")
            append("Content-Length: ${to - from + 1}\r\n")
            if (match != null) append("Content-Range: bytes $from-$to/${file.length}\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("transferMode.dlna.org: ${if (file.mime.startsWith("image")) "Interactive" else "Streaming"}\r\n")
            append("contentFeatures.dlna.org: ${AvTransport.DLNA_FEATURES}\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(head.toByteArray())
        if (request[0] == "GET") file.open().use { copy(it, output, from, to - from + 1) }
        output.flush()
    }

    private fun copy(source: FileInputStream, output: OutputStream, from: Long, count: Long) {
        source.channel.position(from)
        val buffer = ByteArray(64 * 1024)
        var left = count
        while (left > 0) {
            val n = source.read(buffer, 0, min(left, buffer.size.toLong()).toInt())
            if (n < 0) break
            output.write(buffer, 0, n)
            left -= n
        }
    }

    private fun line(input: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 4096) {
            val c = input.read()
            if (c < 0) return null
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
        }
        return null
    }

    fun fileStream(file: File) = FileInputStream(file)
}
