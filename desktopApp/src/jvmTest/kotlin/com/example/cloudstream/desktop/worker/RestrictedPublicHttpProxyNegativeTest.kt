package com.example.cloudstream.desktop.worker

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.net.UnixDomainSocketAddress

class RestrictedPublicHttpProxyNegativeTest {
    @Test
    fun blocksLoopbackAndPrivateConnectTargets() {
        val socket = Files.createTempDirectory("cs-proxy-neg").resolve("p.sock")
        val proxy = RestrictedPublicHttpProxy(socket)
        proxy.start()
        try {
            val dummy = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
            dummy.use {
                for (target in listOf("127.0.0.1:${dummy.localPort}", "10.0.0.1:443", "169.254.169.254:80", "[::1]:443")) {
                    SocketChannel.open(UnixDomainSocketAddress.of(socket)).use { ch ->
                        val out = PrintWriter(Channels.newOutputStream(ch), true)
                        val inp = BufferedReader(InputStreamReader(Channels.newInputStream(ch)))
                        out.print("CONNECT $target HTTP/1.1\r\nHost: $target\r\n\r\n")
                        out.flush()
                        val status = inp.readLine() ?: ""
                        assertTrue(status.contains("403"), "expected 403 for $target got: $status")
                    }
                }
            }
        } finally {
            proxy.close()
        }
    }
}
