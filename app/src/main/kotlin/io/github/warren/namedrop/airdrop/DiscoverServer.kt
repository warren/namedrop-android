package io.github.warren.namedrop.airdrop

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import kotlin.concurrent.thread

/**
 * Classic AirDrop's HTTPS/1.1 endpoint on TCP 8770. During NameDrop the iPhone POSTs /Discover
 * here before connecting over QUIC; we answer with [AirDropHandlers.discover]. Other paths get 404.
 */
class DiscoverServer(
    key: PrivateKey,
    cert: X509Certificate,
    private val handlers: AirDropHandlers,
    port: Int = PORT,
    private val log: (String) -> Unit,
) : AutoCloseable {

    private val server: ServerSocket

    init {
        val keyStore = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry("airdrop", key, CHARS, arrayOf(cert))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, CHARS) }
        val tls = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
        server = (tls.serverSocketFactory.createServerSocket() as SSLServerSocket).apply {
            reuseAddress = true
            bind(InetSocketAddress(port))
        }
        thread(name = "discover", isDaemon = true) { acceptLoop() }
    }

    val localPort: Int get() = server.localPort

    private fun acceptLoop() {
        try {
            while (true) {
                val socket = server.accept()
                thread(name = "discover-conn", isDaemon = true) { serve(socket) }
            }
        } catch (_: SocketException) {
            // closed
        }
    }

    private fun serve(socket: Socket): Unit = socket.use { s ->
        try {
            s.soTimeout = 10_000
            val input = BufferedInputStream(s.getInputStream())
            val request = readRequest(input) ?: return
            val status: String
            val body: ByteArray
            if (request.method == "POST" && request.path.substringBefore('?') == "/Discover") {
                status = "200 OK"
                body = handlers.discover()
            } else {
                status = "404 Not Found"
                body = ByteArray(0)
            }
            log("HTTPS ${request.method} ${request.path} (${request.body.size} B) from ${s.remoteSocketAddress} -> $status")
            Capture.save("https", request.method, request.path, "", request.body, status.substringBefore(' ').toInt(), body)
            val head = "HTTP/1.1 $status\r\nContent-Type: application/octet-stream\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
            s.getOutputStream().apply {
                write(head.toByteArray(Charsets.US_ASCII))
                write(body)
                flush()
            }
        } catch (e: Exception) {
            log("HTTPS connection from ${s.remoteSocketAddress} failed: $e")
        }
    }

    private class Request(val method: String, val path: String, val body: ByteArray)

    private fun readRequest(input: InputStream): Request? {
        val requestLine = readLine(input) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input) ?: return null
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            if (headers.size > 100) return null
        }
        val body = when {
            headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> readChunked(input)
            else -> {
                val n = headers["content-length"]?.toIntOrNull() ?: 0
                if (n !in 0..MAX_BODY) return null
                readExactly(input, n)
            }
        }
        return Request(parts[0], parts[1], body)
    }

    private fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c < 0) return null
            if (c == '\n'.code) break
            if (c != '\r'.code) out.write(c)
            if (out.size() > MAX_LINE) return null
        }
        return out.toString(Charsets.ISO_8859_1.name())
    }

    private fun readExactly(input: InputStream, n: Int): ByteArray {
        val b = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = input.read(b, off, n - off)
            if (r < 0) throw SocketException("closed mid-body")
            off += r
        }
        return b
    }

    private fun readChunked(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val size = readLine(input)?.substringBefore(';')?.trim()?.toIntOrNull(16) ?: throw SocketException("bad chunk")
            if (size == 0) {
                var trailer: String?
                do trailer = readLine(input) while (!trailer.isNullOrEmpty()) // skip trailers
                return out.toByteArray()
            }
            if (out.size() + size > MAX_BODY) throw SocketException("body too large")
            out.write(readExactly(input, size))
            readLine(input)
        }
    }

    override fun close() = server.close()

    companion object {
        const val PORT = 8770
        private const val MAX_LINE = 8 * 1024
        private const val MAX_BODY = 1024 * 1024
        private val CHARS = "airdrop".toCharArray() // in-memory key store only
    }
}
