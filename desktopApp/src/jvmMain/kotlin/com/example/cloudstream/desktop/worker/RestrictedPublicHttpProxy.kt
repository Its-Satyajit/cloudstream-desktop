package com.example.cloudstream.desktop.worker

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Minimal host-side HTTP proxy exposed over a Unix domain socket.
 * Enforces public-destination policy (no loopback/LAN/link-local/ULA/metadata/multicast/unspecified).
 * Intended for opt-in worker egress only; not a general proxy.
 */
class RestrictedPublicHttpProxy(
    private val socketPath: Path,
    private val allowedPorts: Set<Int> = setOf(80, 443),
    private val connectTimeoutMs: Int = 10_000,
    private val ioTimeoutMs: Int = 30_000,
) : Closeable {
    private val running = AtomicBoolean(false)
    private var server: ServerSocketChannel? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "cs-restricted-proxy").apply { isDaemon = true } }

    fun start() {
        check(!running.get()) { "proxy already started" }
        Files.deleteIfExists(socketPath)
        socketPath.parent?.let {
            Files.createDirectories(it)
            runCatching { Files.setPosixFilePermissions(it, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")) }
        }
        val ch = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
        ch.bind(UnixDomainSocketAddress.of(socketPath))
        // Restrict to owner; bwrap worker runs as same uid in userns.
        runCatching { Files.setPosixFilePermissions(socketPath, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")) }
        server = ch
        running.set(true)
        pool.submit {
            while (running.get()) {
                try {
                    val client = ch.accept() ?: break
                    pool.submit { handle(client) }
                } catch (_: Throwable) {
                    if (running.get()) continue else break
                }
            }
        }
    }

    override fun close() {
        running.set(false)
        runCatching { server?.close() }
        pool.shutdownNow()
        runCatching { pool.awaitTermination(2, TimeUnit.SECONDS) }
        runCatching { Files.deleteIfExists(socketPath) }
    }

    fun socketFile(): File = socketPath.toFile()

    private fun handle(client: SocketChannel) {
        try {
            client.use {
                val rawIn = java.nio.channels.Channels.newInputStream(it)
                val rawOut = java.nio.channels.Channels.newOutputStream(it)
                val input = BufferedInputStream(rawIn)
                val req = readHead(input) ?: return
                val (method, target, version) = parseRequestLine(req.requestLine) ?: return writeError(rawOut, 400, "Bad Request")
                val headers = req.headers
                if (method.equals("CONNECT", ignoreCase = true)) {
                    handleConnect(target, input, rawOut)
                } else {
                    handleHttp(method, target, version, headers, req.bodyPrefix, input, BufferedOutputStream(rawOut))
                }
            }
        } catch (t: Throwable) {
            System.err.println("[restricted-proxy] ${t::class.java.name}: ${t.message}")
        }
    }

    private data class Head(val requestLine: String, val headers: Map<String, String>, val bodyPrefix: ByteArray)

    private fun readHead(input: InputStream): Head? {
        val buf = ByteArrayOutputStream()
        var b: Int
        var matched = 0
        val needle = byteArrayOf(13, 10, 13, 10) // \r\n\r\n
        while (true) {
            b = input.read()
            if (b < 0) return null
            buf.write(b)
            matched = if (b == needle[matched].toInt()) matched + 1 else if (b == needle[0].toInt()) 1 else 0
            if (matched == needle.size) break
            if (buf.size() > 64 * 1024) return null
        }
        val raw = buf.toByteArray()
        val headStr = String(raw, Charsets.ISO_8859_1)
        val lines = headStr.split("\r\n")
        val requestLine = lines.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val headers = linkedMapOf<String, String>()
        for (line in lines.drop(1)) {
            if (line.isBlank()) break
            val idx = line.indexOf(':')
            if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        return Head(requestLine, headers, ByteArray(0))
    }

    private fun parseRequestLine(line: String): Triple<String, String, String>? {
        val parts = line.split(" ")
        if (parts.size < 3) return null
        return Triple(parts[0], parts[1], parts[2])
    }

    private fun handleConnect(target: String, clientIn: InputStream, clientOut: OutputStream) {
        val (host, port) = parseHostPort(target, 443) ?: return writeError(clientOut, 400, "Bad CONNECT target")
        val addr = resolvePublic(host, port) ?: return writeError(clientOut, 403, "Destination blocked")
        Socket().use { upstream ->
            upstream.connect(InetSocketAddress(addr, port), connectTimeoutMs)
            upstream.soTimeout = ioTimeoutMs
            clientOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            clientOut.flush()
            tunnel(clientIn, clientOut, upstream)
        }
    }

    private fun handleHttp(method: String, target: String, version: String, headers: Map<String, String>, bodyPrefix: ByteArray, clientIn: InputStream, clientOut: OutputStream) {
        val url = runCatching { java.net.URI(target) }.getOrNull() ?: return writeError(clientOut, 400, "Bad URL")
        val host = url.host ?: headers["host"]?.substringBefore(":") ?: return writeError(clientOut, 400, "Missing host")
        val port = if (url.port > 0) url.port else if (url.scheme.equals("https", true)) 443 else 80
        if (url.scheme.equals("https", true)) return writeError(clientOut, 400, "Use CONNECT for HTTPS")
        val addr = resolvePublic(host, port) ?: return writeError(clientOut, 403, "Destination blocked")
        val path = buildString {
            append(url.rawPath?.ifBlank { "/" } ?: "/")
            if (!url.rawQuery.isNullOrBlank()) append("?").append(url.rawQuery)
        }
        Socket().use { upstream ->
            upstream.connect(InetSocketAddress(addr, port), connectTimeoutMs)
            upstream.soTimeout = ioTimeoutMs
            val upOut = BufferedOutputStream(upstream.getOutputStream())
            val upIn = BufferedInputStream(upstream.getInputStream())
            val hopByHop = setOf("proxy-connection", "connection", "keep-alive", "transfer-encoding", "te", "trailer", "upgrade")
            val sb = StringBuilder()
            sb.append("$method $path $version\r\n")
            var hasHost = false
            for ((k, v) in headers) {
                if (k in hopByHop) continue
                if (k == "host") { hasHost = true; sb.append("Host: $v\r\n") } else sb.append("${k}: $v\r\n")
            }
            if (!hasHost) sb.append("Host: $host\r\n")
            sb.append("Connection: close\r\n\r\n")
            upOut.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
            if (bodyPrefix.isNotEmpty()) upOut.write(bodyPrefix)
            val contentLength = headers["content-length"]?.toLongOrNull()
            if (contentLength != null && contentLength > 0) copyExact(clientIn, upOut, contentLength) else if (headers["transfer-encoding"]?.contains("chunked", true) == true) copyChunked(clientIn, upOut)
            upOut.flush()
            upIn.copyTo(clientOut)
            clientOut.flush()
        }
    }

    private fun tunnel(clientIn: InputStream, clientOut: OutputStream, upstream: Socket) {
        val upIn = upstream.getInputStream()
        val upOut = upstream.getOutputStream()
        val t = Thread({
            try { copyFlush(clientIn, upOut) } catch (_: Throwable) {} finally { runCatching { upstream.shutdownOutput() } }
        }, "cs-proxy-tunnel-up")
        t.isDaemon = true
        t.start()
        try { copyFlush(upIn, clientOut) } catch (_: Throwable) {} finally { runCatching { upstream.shutdownInput() } }
        runCatching { t.join(5000) }
    }

    private fun copyFlush(input: InputStream, output: OutputStream) {
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
            output.flush()
        }
    }

    private fun copyExact(input: InputStream, output: OutputStream, n: Long) {
        var remaining = n
        val buf = ByteArray(8192)
        while (remaining > 0) {
            val r = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (r < 0) break
            output.write(buf, 0, r)
            remaining -= r
        }
    }

    private fun copyChunked(input: InputStream, output: OutputStream) {
        // minimal: forward raw bytes until EOF; client/proxy uses Connection: close
        input.copyTo(output)
    }

    private fun parseHostPort(target: String, defaultPort: Int): Pair<String, Int>? {
        val t = target.trim()
        if (t.startsWith("[")) {
            val end = t.indexOf(']')
            if (end < 0) return null
            val host = t.substring(1, end)
            val port = t.substringAfter("]:", defaultPort.toString()).toIntOrNull() ?: return null
            return host to port
        }
        val idx = t.lastIndexOf(':')
        if (idx < 0) return t to defaultPort
        val host = t.substring(0, idx)
        val port = t.substring(idx + 1).toIntOrNull() ?: return null
        return host to port
    }

    private fun resolvePublic(host: String, port: Int): InetAddress? {
        if (port !in allowedPorts) return null
        val addrs = runCatching { InetAddress.getAllByName(host) }.getOrNull() ?: return null
        if (addrs.isEmpty()) return null
        if (addrs.any { !isPublicAddress(it) }) return null
        return addrs.first() // pinned; all validated
    }

    internal fun isPublicAddress(addr: InetAddress): Boolean {
        val ip = addr.address
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress || addr.isMulticastAddress) return false
        // IPv4-mapped IPv6
        if (ip.size == 16) {
            val mapped = ip.take(10).all { it == 0.toByte() } && ip[10] == 0xff.toByte() && ip[11] == 0xff.toByte()
            if (mapped) {
                val v4 = InetAddress.getByAddress(byteArrayOf(ip[12], ip[13], ip[14], ip[15]))
                return isPublicAddress(v4)
            }
            // ULA fc00::/7
            if ((ip[0].toInt() and 0xfe) == 0xfc) return false
            // link-local fe80::/10
            if (ip[0] == 0xfe.toByte() && (ip[1].toInt() and 0xc0) == 0x80) return false
        }
        if (ip.size == 4) {
            val a = ip[0].toInt() and 0xff
            val b = ip[1].toInt() and 0xff
            if (a == 0) return false // 0.0.0.0/8
            if (a == 10) return false
            if (a == 100 && b in 64..127) return false // CGNAT
            if (a == 127) return false
            if (a == 169 && b == 254) return false
            if (a == 172 && b in 16..31) return false
            if (a == 192 && b == 168) return false
            if (a == 192 && b == 0 && (ip[2].toInt() and 0xff) == 2) return false // TEST-NET-1
            if (a == 198 && b in 18..19) return false
            if (a >= 224) return false // multicast/reserved
        }
        // block common metadata hostname IP literal handled by name resolution; also block 169.254.169.254 explicitly above.
        val host = addr.hostAddress ?: return false
        if (host == "169.254.169.254" || host == "fd00:ec2::254") return false
        return true
    }

    private fun writeError(out: OutputStream, status: Int, msg: String) {
        val body = msg.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $status $msg\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        out.flush()
    }
}
