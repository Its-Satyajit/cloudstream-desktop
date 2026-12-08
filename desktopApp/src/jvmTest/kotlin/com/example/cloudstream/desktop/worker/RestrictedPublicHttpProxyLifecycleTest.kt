package com.example.cloudstream.desktop.worker

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission

class RestrictedPublicHttpProxyLifecycleTest {
    @Test
    fun socketIsOwnerOnlyAndCleanedUp() {
        val dir = Files.createTempDirectory("cs-proxy-life")
        val socket = dir.resolve("proxy.sock")
        val proxy = RestrictedPublicHttpProxy(socket)
        proxy.start()
        try {
            val perms = Files.getPosixFilePermissions(socket)
            assertEquals(setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE), perms)
            val dirPerms = Files.getPosixFilePermissions(dir)
            assertFalse(dirPerms.contains(PosixFilePermission.GROUP_READ))
            assertFalse(dirPerms.contains(PosixFilePermission.GROUP_WRITE))
            assertFalse(dirPerms.contains(PosixFilePermission.OTHERS_READ))
            assertFalse(dirPerms.contains(PosixFilePermission.OTHERS_WRITE))
        } finally {
            proxy.close()
        }
        assertFalse(Files.exists(socket), "socket should be removed on close")
    }
}
