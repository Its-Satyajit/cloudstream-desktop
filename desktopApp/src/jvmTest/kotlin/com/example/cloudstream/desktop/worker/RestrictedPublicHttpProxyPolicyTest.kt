package com.example.cloudstream.desktop.worker

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.nio.file.Files

class RestrictedPublicHttpProxyPolicyTest {
    private fun proxy(): RestrictedPublicHttpProxy {
        val p = Files.createTempDirectory("cs-proxy-test").resolve("p.sock")
        return RestrictedPublicHttpProxy(p)
    }

    @Test
    fun blocksPrivateLoopbackAndMetadata() {
        val p = proxy()
        val blocked = listOf(
            "127.0.0.1", "127.0.0.2", "10.0.0.1", "172.16.0.1", "192.168.1.1",
            "169.254.169.254", "169.254.1.1", "100.64.0.1", "0.0.0.0",
            "::1", "fd00::1", "fe80::1", "ff02::1", "::ffff:127.0.0.1"
        )
        for (addr in blocked) {
            assertFalse(p.isPublicAddress(InetAddress.getByName(addr)), "expected blocked: $addr")
        }
    }

    @Test
    fun allowsPublicRoutable() {
        val p = proxy()
        val allowed = listOf("1.1.1.1", "8.8.8.8", "93.184.216.34")
        for (addr in allowed) {
            assertTrue(p.isPublicAddress(InetAddress.getByName(addr)), "expected public: $addr")
        }
    }
}
