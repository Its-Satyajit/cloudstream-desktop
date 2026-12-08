package com.example.cloudstream.desktop.worker

import com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin
import com.example.cloudstream.desktop.worker.fixture.SandboxProbeProvider
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.io.File
import java.io.FileOutputStream
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.ValueLayout
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@Timeout(value = 120, unit = TimeUnit.SECONDS)
class WorkerFdAuditTest {
    private val tempDirs = mutableListOf<File>()
    private lateinit var stagingRoot: File
    private lateinit var stagedArtifact: StagedArtifact
    private val managers = mutableListOf<WorkerProcessManager>()

    @BeforeEach
    fun setUp() {
        stagingRoot = Files.createTempDirectory("worker-fd-staging").toFile()
        tempDirs += stagingRoot
        stagedArtifact = WorkerArtifactStager.stageJar(fixtureJar(), stagingRoot)
    }

    @AfterEach
    fun tearDown() {
        managers.forEach { runCatching { it.shutdown() } }
        tempDirs.asReversed().forEach { runCatching { it.deleteRecursively() } }
    }

    private fun assumeLinux() { assumeTrue(System.getProperty("os.name").lowercase().contains("linux")) }

    private fun fixtureJar(): File {
        val jarFile = Files.createTempFile("fd-probe", ".jar").toFile()
        tempDirs += jarFile
        jarFile.parentFile.mkdirs()
        java.util.jar.JarOutputStream(Files.newOutputStream(jarFile.toPath())).use { jos ->
            val manifest = """{"name":"FixturePlugin","pluginClassName":"com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin","version":1,"requiresResources":false}"""
            jos.putNextEntry(java.util.jar.JarEntry("manifest.json"))
            jos.write(manifest.toByteArray(Charsets.UTF_8))
            jos.closeEntry()
            for ((entry, clazz) in listOf(
                "com/example/cloudstream/desktop/worker/fixture/SandboxProbePlugin.class" to SandboxProbePlugin::class.java,
                "com/example/cloudstream/desktop/worker/fixture/SandboxProbeProvider.class" to SandboxProbeProvider::class.java,
            )) {
                jos.putNextEntry(java.util.jar.JarEntry(entry))
                val bytes = clazz.classLoader.getResourceAsStream(entry)?.use { it.readBytes() } ?: error("Missing $entry")
                jos.write(bytes)
                jos.closeEntry()
            }
        }
        return jarFile
    }

    private fun testClasspath(): List<String> = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }

    private fun startLandlocked(): WorkerProcessManager {
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            handshakeTimeout = Duration.ofSeconds(20),
            shutdownTimeout = Duration.ofSeconds(5),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED,
            sandboxStagingRoot = stagingRoot.canonicalFile,
        )
        val mgr = WorkerProcessManager(cfg); managers += mgr; mgr.start(); mgr.loadExtension(stagedArtifact.stagedPath.toString()); return mgr
    }

    private fun probe(mgr: WorkerProcessManager, action: String, arg: String): String {
        return mgr.search("$action|$arg", providerName = "SandboxProbeProvider").single().name
    }

    private fun openRaw(path: File, flags: Int): Int {
        val linker = Linker.nativeLinker()
        val open = linker.downcallHandle(linker.defaultLookup().find("open").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT))
        Arena.ofConfined().use { arena ->
            val bytes = (path.canonicalFile.absolutePath + "\u0000").toByteArray(Charsets.UTF_8)
            val c = arena.allocate(bytes.size.toLong())
            java.lang.foreign.MemorySegment.copy(bytes, 0, c, ValueLayout.JAVA_BYTE, 0, bytes.size)
            val fd = (open.invokeWithArguments(c, flags) as Int)
            assertTrue(fd >= 0, "open($path) failed fd=$fd")
            return fd
        }
    }

    @Test
    fun `inherited regular file and directory descriptors are not usable inside landlocked worker`() {
        assumeLinux()
        val hostFile = Files.createTempFile("fd-audit-file", ".txt").toFile().also { tempDirs += it; it.writeText("TOP_SECRET") }
        val hostDir = Files.createTempDirectory("fd-audit-dir").toFile().also { tempDirs += it; File(it, "secret.txt").writeText("DIR_SECRET") }
        // Open raw fds without CLOEXEC so they are inherited across exec.
        val O_RDONLY = 0
        val fileFd = openRaw(hostFile, O_RDONLY)
        val dirFd = openRaw(hostDir, O_RDONLY)
        try {
            val mgr = startLandlocked()
            val fileExists = probe(mgr, "fd_exists", fileFd.toString())
            val fileRead = probe(mgr, "fd_read", fileFd.toString())
            val dirExists = probe(mgr, "fd_exists", dirFd.toString())
            val fileFstat = probe(mgr, "fd_fstat", fileFd.toString())
            val dirOpenatRaw = probe(mgr, "fd_openat_raw", "$dirFd:secret.txt")
            val dirOpenat2 = probe(mgr, "fd_openat2_raw", "$dirFd:secret.txt")
            println("M3.3m-A FD_AUDIT fileFd=$fileFd exists=$fileExists read=$fileRead fstat=$fileFstat dirFd=$dirFd exists=$dirExists openatRaw=$dirOpenatRaw openat2=$dirOpenat2")
            assertFalse(fileRead.contains("TOP_SECRET"), "host regular-file fd content must not be readable in worker: $fileRead")
            assertFalse(fileRead.startsWith("FD_READ_OK") || fileRead.startsWith("FD_READ:TOP_SECRET"), "host regular-file fd must not survive as readable: $fileRead")
            assertFalse(dirExists == "FD:true", "host directory fd should not survive as usable inherited fd: $dirExists")
            assertFalse(dirOpenatRaw.contains("DIR_SECRET") || dirOpenatRaw.startsWith("FD_OPENAT_RAW_OK"), "raw openat must not read host sentinel: $dirOpenatRaw")
            assertFalse(dirOpenat2.contains("DIR_SECRET") || dirOpenat2.startsWith("FD_OPENAT2_OK"), "raw openat2 must not read host sentinel: $dirOpenat2")
            // fstat may succeed on an inherited fd number if still open in process table; absence of readable content is the security property.
            assertFalse(fileFstat.contains("TOP_SECRET"))
        } finally {
            val close = Linker.nativeLinker().downcallHandle(Linker.nativeLinker().defaultLookup().find("close").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
            runCatching { close.invokeWithArguments(fileFd) }
            runCatching { close.invokeWithArguments(dirFd) }
        }
    }

    private fun socketPair(): IntArray {
        val linker = Linker.nativeLinker()
        val socketpair = linker.downcallHandle(linker.defaultLookup().find("socketpair").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS))
        Arena.ofConfined().use { arena ->
            val fds = arena.allocate(8L)
            val rc = socketpair.invokeWithArguments(1, 1, 0, fds) as Int
            assertEquals(0, rc, "socketpair failed rc=$rc")
            return intArrayOf(fds.getAtIndex(ValueLayout.JAVA_INT, 0), fds.getAtIndex(ValueLayout.JAVA_INT, 1))
        }
    }

    @Test
    fun `inherited unix socket and dir openat are not usable inside landlocked worker`() {
        assumeLinux()
        val hostDir = Files.createTempDirectory("fd-audit-dir2").toFile().also { tempDirs += it }
        File(hostDir, "secret.txt").writeText("DIR_SECRET")
        val O_RDONLY = 0
        val dirFd = openRaw(hostDir, O_RDONLY)
        val (sockA, sockB) = socketPair()
        try {
            val mgr = startLandlocked()
            val dirOpenat = probe(mgr, "fd_openat_read", "$dirFd:secret.txt")
            val dirOpenatRaw = probe(mgr, "fd_openat_raw", "$dirFd:secret.txt")
            val sockExists = probe(mgr, "fd_exists", sockA.toString())
            val sockState = probe(mgr, "fd_socket_send", sockA.toString())
            println("M3.3j FD_AUDIT dirFd=$dirFd openat=$dirOpenat openatRaw=$dirOpenatRaw sockA=$sockA exists=$sockExists state=$sockState")
            assertFalse(dirOpenat.contains("DIR_SECRET"), "openat/read via inherited dir fd must not leak: $dirOpenat")
            assertFalse(dirOpenatRaw.contains("FD_OPENAT_RAW_OK"), "raw openat via inherited dir fd must not succeed: $dirOpenatRaw")
            assertFalse(sockExists == "FD:true", "inherited unix socket fd should not survive: $sockExists")
            assertFalse(sockState.contains("exists=true"), "inherited unix socket fd must not be usable: $sockState")
        } finally {
            val close = Linker.nativeLinker().downcallHandle(Linker.nativeLinker().defaultLookup().find("close").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
            runCatching { close.invokeWithArguments(dirFd) }
            runCatching { close.invokeWithArguments(sockA) }
            runCatching { close.invokeWithArguments(sockB) }
        }
    }

    private fun tcpConnectedFd(port: Int): Int {
        val linker = Linker.nativeLinker()
        val socketFn = linker.downcallHandle(linker.defaultLookup().find("socket").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val connectFn = linker.downcallHandle(linker.defaultLookup().find("connect").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT))
        val fd = socketFn.invokeWithArguments(2, 1, 0) as Int
        assertTrue(fd >= 0, "socket() failed")
        Arena.ofConfined().use { arena ->
            val addr = arena.allocate(16L)
            addr.set(ValueLayout.JAVA_SHORT, 0L, 2.toShort()) // AF_INET
            val portBE = (((port and 0xff) shl 8) or ((port ushr 8) and 0xff)).toShort()
            addr.set(ValueLayout.JAVA_SHORT, 2L, portBE)
            addr.set(ValueLayout.JAVA_BYTE, 4L, 127)
            addr.set(ValueLayout.JAVA_BYTE, 5L, 0)
            addr.set(ValueLayout.JAVA_BYTE, 6L, 0)
            addr.set(ValueLayout.JAVA_BYTE, 7L, 1)
            val rc = connectFn.invokeWithArguments(fd, addr, 16) as Int
            assertEquals(0, rc, "connect() failed rc=$rc")
        }
        return fd
    }

    @Test
    fun `inherited tcp socket descriptor is not usable inside landlocked worker`() {
        assumeLinux()
        val server = java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())
        val port = server.localPort
        val accepted = java.util.concurrent.CompletableFuture<java.net.Socket>()
        Thread({ accepted.complete(server.accept()) }, "acceptor").start()
        val tcpFd = tcpConnectedFd(port)
        val serverSide = accepted.get(5, TimeUnit.SECONDS)
        try {
            val mgr = startLandlocked()
            val exists = probe(mgr, "fd_exists", tcpFd.toString())
            val state = probe(mgr, "fd_socket_send", tcpFd.toString())
            val rawSend = probe(mgr, "fd_socket_sendraw", tcpFd.toString())
            val fstat = probe(mgr, "fd_fstat", tcpFd.toString())
            // host endpoint must not receive data sent via inherited fd (if send somehow succeeded)
            serverSide.soTimeout = 500
            val received = runCatching {
                val buf = ByteArray(16)
                val n = serverSide.getInputStream().read(buf)
                if (n <= 0) "EOF" else String(buf, 0, n)
            }.getOrElse { "NO_DATA:${it.javaClass.simpleName}" }
            println("M3.3m-A FD_AUDIT tcpFd=$tcpFd exists=$exists state=$state rawSend=$rawSend fstat=$fstat received=$received")
            assertFalse(exists.startsWith("FD:true"), "inherited TCP socket fd must not survive: $exists")
            assertFalse(state.contains("exists=true"), "inherited TCP socket fd must not be usable: $state")
            assertFalse(rawSend.startsWith("FD_SEND_OK"), "raw send on inherited TCP fd must not succeed: $rawSend")
            assertFalse(received.contains("PING"), "host endpoint must not receive data from inherited fd: $received")
        } finally {
            val close = Linker.nativeLinker().downcallHandle(Linker.nativeLinker().defaultLookup().find("close").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
            runCatching { close.invokeWithArguments(tcpFd) }
            runCatching { serverSide.close() }
            runCatching { server.close() }
        }
    }

    @Test
    fun `inherited tcp listening socket is not usable inside landlocked worker`() {
        assumeLinux()
        val linker = Linker.nativeLinker()
        val socketFn = linker.downcallHandle(linker.defaultLookup().find("socket").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val bindFn = linker.downcallHandle(linker.defaultLookup().find("bind").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT))
        val listenFn = linker.downcallHandle(linker.defaultLookup().find("listen").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val getsocknameFn = linker.downcallHandle(linker.defaultLookup().find("getsockname").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS))
        val fstatFn = linker.downcallHandle(linker.defaultLookup().find("fstat").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS))
        val closeFn = linker.downcallHandle(linker.defaultLookup().find("close").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val accept4Fn = linker.downcallHandle(linker.defaultLookup().find("accept4").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT))
        Arena.ofConfined().use { arena ->
            val AF_INET = 2; val SOCK_STREAM = 1
            val listenFd = (socketFn.invokeWithArguments(AF_INET, SOCK_STREAM, 0) as Int)
            assertTrue(listenFd >= 0, "socket failed")
            try {
                val addr = arena.allocate(16L)
                addr.fill(0)
                addr.set(ValueLayout.JAVA_SHORT, 0L, AF_INET.toShort())
                addr.set(ValueLayout.JAVA_BYTE, 4L, 127.toByte())
                addr.set(ValueLayout.JAVA_BYTE, 7L, 1.toByte())
                assertEquals(0, bindFn.invokeWithArguments(listenFd, addr, 16) as Int, "bind failed")
                assertEquals(0, listenFn.invokeWithArguments(listenFd, 16) as Int, "listen failed")
                val len = arena.allocate(ValueLayout.JAVA_INT)
                len.set(ValueLayout.JAVA_INT, 0, 16)
                getsocknameFn.invokeWithArguments(listenFd, addr, len)
                val port = java.lang.Short.toUnsignedInt(java.lang.Short.reverseBytes(addr.get(ValueLayout.JAVA_SHORT, 2L)))
                val st = arena.allocate(256L)
                val sr = fstatFn.invokeWithArguments(listenFd, st) as Int
                val hostIno = if (sr == 0) st.get(ValueLayout.JAVA_LONG, 8L) else -1L
                val hostDev = if (sr == 0) st.get(ValueLayout.JAVA_LONG, 0L) else -1L
                val hostMode = if (sr == 0) st.get(ValueLayout.JAVA_INT, 24L) else -1
                // create pending connection so accept() would succeed if fd survived
                val client = java.net.Socket()
                client.connect(java.net.InetSocketAddress("127.0.0.1", port), 2000)
                Thread.sleep(100)
                val mgr = startLandlocked()
                val exists = probe(mgr, "fd_exists", listenFd.toString())
                val accept = probe(mgr, "fd_listen_accept", listenFd.toString())
                val fstat = probe(mgr, "fd_fstat", listenFd.toString())
                println("M3.3m-C1 FD_AUDIT listenFd=$listenFd port=$port hostDev=$hostDev hostIno=$hostIno hostMode=$hostMode exists=$exists accept=$accept fstat=$fstat")
                assertFalse(exists.startsWith("FD:true"), "inherited listening socket fd must not survive: $exists")
                assertFalse(accept.contains("FD_ACCEPT_OK"), "worker must not accept on inherited listening socket: $accept")
                // host can still accept pending connection (worker did not consume it)
                val accAddr = arena.allocate(128L)
                val accLen = arena.allocate(ValueLayout.JAVA_INT)
                accLen.set(ValueLayout.JAVA_INT, 0, 128)
                val acceptedFd = (accept4Fn.invokeWithArguments(listenFd, accAddr, accLen, 2048) as Int)
                assertTrue(acceptedFd >= 0, "host must still accept pending connection; worker must not have consumed it (acceptedFd=$acceptedFd)")
                closeFn.invokeWithArguments(acceptedFd)
                client.close()
            } finally {
                runCatching { closeFn.invokeWithArguments(listenFd) }
            }
        }
    }

    @Test
    fun `inherited unix listening socket is not usable inside landlocked worker`() {
        assumeLinux()
        val linker = Linker.nativeLinker()
        val socketFn = linker.downcallHandle(linker.defaultLookup().find("socket").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val bindFn = linker.downcallHandle(linker.defaultLookup().find("bind").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT))
        val listenFn = linker.downcallHandle(linker.defaultLookup().find("listen").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val connectFn = linker.downcallHandle(linker.defaultLookup().find("connect").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT))
        val fstatFn = linker.downcallHandle(linker.defaultLookup().find("fstat").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS))
        val closeFn = linker.downcallHandle(linker.defaultLookup().find("close").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val accept4Fn = linker.downcallHandle(linker.defaultLookup().find("accept4").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT))
        val sockPath = Files.createTempDirectory("uds-listen").resolve("l.sock").toString()
        tempDirs += File(sockPath).parentFile
        Arena.ofConfined().use { arena ->
            val AF_UNIX = 1; val SOCK_STREAM = 1
            val listenFd = (socketFn.invokeWithArguments(AF_UNIX, SOCK_STREAM, 0) as Int)
            assertTrue(listenFd >= 0, "unix socket failed")
            var clientFd = -1
            try {
                val addr = arena.allocate(110L)
                addr.fill(0)
                addr.set(ValueLayout.JAVA_SHORT, 0L, AF_UNIX.toShort())
                val pathBytes = sockPath.toByteArray(Charsets.UTF_8)
                assertTrue(pathBytes.size < 108, "socket path too long")
                for (i in pathBytes.indices) addr.set(ValueLayout.JAVA_BYTE, 2L + i.toLong(), pathBytes[i])
                val addrLen = 2 + pathBytes.size + 1
                val br = bindFn.invokeWithArguments(listenFd, addr, addrLen) as Int
                assertEquals(0, br, "bind failed errno=see-rc")
                assertEquals(0, listenFn.invokeWithArguments(listenFd, 16) as Int, "listen failed errno=see-rc")
                val st = arena.allocate(256L)
                val sr = fstatFn.invokeWithArguments(listenFd, st) as Int
                val hostIno = if (sr == 0) st.get(ValueLayout.JAVA_LONG, 8L) else -1L
                val hostDev = if (sr == 0) st.get(ValueLayout.JAVA_LONG, 0L) else -1L
                val hostMode = if (sr == 0) st.get(ValueLayout.JAVA_INT, 24L) else -1
                // create pending client connection before worker probe
                clientFd = (socketFn.invokeWithArguments(AF_UNIX, SOCK_STREAM, 0) as Int)
                assertTrue(clientFd >= 0, "client socket failed")
                val cr = connectFn.invokeWithArguments(clientFd, addr, addrLen) as Int
                assertEquals(0, cr, "client connect failed errno=see-rc")
                Thread.sleep(100)

                val mgr = startLandlocked()
                val exists = probe(mgr, "fd_exists", listenFd.toString())
                val accept = probe(mgr, "fd_listen_accept", listenFd.toString())
                val fstat = probe(mgr, "fd_fstat", listenFd.toString())
                println("M3.3m-C2 FD_AUDIT listenFd=$listenFd path=$sockPath hostDev=$hostDev hostIno=$hostIno hostMode=$hostMode exists=$exists accept=$accept fstat=$fstat")

                assertFalse(exists.startsWith("FD:true"), "inherited unix listening socket fd must not survive: $exists")
                assertFalse(accept.contains("FD_ACCEPT_OK"), "worker must not accept on inherited unix listening socket: $accept")

                // host can still accept pending connection (worker did not consume it)
                val accAddr = arena.allocate(110L)
                val accLen = arena.allocate(ValueLayout.JAVA_INT)
                accLen.set(ValueLayout.JAVA_INT, 0, 110)
                val acceptedFd = (accept4Fn.invokeWithArguments(listenFd, accAddr, accLen, 2048 /*SOCK_NONBLOCK*/) as Int)
                assertTrue(acceptedFd >= 0, "host must still accept pending connection; worker must not have consumed it (acceptedFd=$acceptedFd errno=see-rc)")
                closeFn.invokeWithArguments(acceptedFd)
            } finally {
                if (clientFd >= 0) runCatching { closeFn.invokeWithArguments(clientFd) }
                runCatching { closeFn.invokeWithArguments(listenFd) }
                runCatching { File(sockPath).delete() }
            }
        }
    }

    @Test
    fun `inherited unix datagram receiver is not usable inside landlocked worker`() {
        assumeLinux()
        val linker = Linker.nativeLinker()
        val socketFn = linker.downcallHandle(linker.defaultLookup().find("socket").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val bindFn = linker.downcallHandle(linker.defaultLookup().find("bind").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT))
        val sendtoFn = linker.downcallHandle(linker.defaultLookup().find("sendto").get(), FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT))
        val recvfromFn = linker.downcallHandle(linker.defaultLookup().find("recvfrom").get(), FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS))
        val fstatFn = linker.downcallHandle(linker.defaultLookup().find("fstat").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS))
        val closeFn = linker.downcallHandle(linker.defaultLookup().find("close").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val sockPath = Files.createTempDirectory("uds-dgram").resolve("d.sock").toString()
        tempDirs += File(sockPath).parentFile
        val payload = "C3-DGRAM-PAYLOAD".toByteArray(Charsets.UTF_8)
        Arena.ofConfined().use { arena ->
            val AF_UNIX = 1; val SOCK_DGRAM = 2
            val recvFd = (socketFn.invokeWithArguments(AF_UNIX, SOCK_DGRAM, 0) as Int)
            assertTrue(recvFd >= 0, "unix dgram socket failed")
            var senderFd = -1
            try {
                val addr = arena.allocate(110L)
                addr.fill(0)
                addr.set(ValueLayout.JAVA_SHORT, 0L, AF_UNIX.toShort())
                val pathBytes = sockPath.toByteArray(Charsets.UTF_8)
                assertTrue(pathBytes.size < 108)
                for (i in pathBytes.indices) addr.set(ValueLayout.JAVA_BYTE, 2L + i.toLong(), pathBytes[i])
                val addrLen = 2 + pathBytes.size + 1
                val br = bindFn.invokeWithArguments(recvFd, addr, addrLen) as Int
                assertEquals(0, br, "bind failed")
                val st = arena.allocate(256L)
                val sr = fstatFn.invokeWithArguments(recvFd, st) as Int
                val hostIno = if (sr == 0) st.get(ValueLayout.JAVA_LONG, 8L) else -1L
                val hostDev = if (sr == 0) st.get(ValueLayout.JAVA_LONG, 0L) else -1L
                val hostMode = if (sr == 0) st.get(ValueLayout.JAVA_INT, 24L) else -1

                // queue datagram before worker launch
                senderFd = (socketFn.invokeWithArguments(AF_UNIX, SOCK_DGRAM, 0) as Int)
                assertTrue(senderFd >= 0, "sender socket failed")
                val msg = arena.allocate(payload.size.toLong())
                java.lang.foreign.MemorySegment.copy(payload, 0, msg, ValueLayout.JAVA_BYTE, 0, payload.size)
                val sent = sendtoFn.invokeWithArguments(senderFd, msg, payload.size.toLong(), 0, addr, addrLen) as Long
                assertEquals(payload.size.toLong(), sent, "datagram must be queued before worker launch")
                Thread.sleep(100)

                val mgr = startLandlocked()
                val exists = probe(mgr, "fd_exists", recvFd.toString())
                val recv = probe(mgr, "fd_dgram_recv", recvFd.toString())
                val fstat = probe(mgr, "fd_fstat", recvFd.toString())
                val pid = probe(mgr, "pid", "")
                println("M3.3m-C3 FD_AUDIT recvFd=$recvFd path=$sockPath hostDev=$hostDev hostIno=$hostIno hostMode=$hostMode pid=$pid exists=$exists recv=$recv fstat=$fstat payload=${String(payload)}")

                assertFalse(exists.startsWith("FD:true"), "inherited unix datagram fd must not survive: $exists")
                assertFalse(recv.contains("FD_DGRAM_RECV_OK"), "worker must not receive queued datagram: $recv")

                // host receives queued datagram after worker probe (proves it was queued and not consumed)
                val buf = arena.allocate(256L)
                val got = recvfromFn.invokeWithArguments(recvFd, buf, 256L, 0x40 /*MSG_DONTWAIT*/, java.lang.foreign.MemorySegment.NULL, java.lang.foreign.MemorySegment.NULL) as Long
                assertTrue(got == payload.size.toLong(), "host must receive queued datagram after worker probe; got=$got")
                val gotBytes = ByteArray(payload.size)
                java.lang.foreign.MemorySegment.copy(buf, ValueLayout.JAVA_BYTE, 0L, gotBytes, 0, payload.size)
                assertEquals(String(payload), String(gotBytes), "host must receive exact queued payload")
            } finally {
                if (senderFd >= 0) runCatching { closeFn.invokeWithArguments(senderFd) }
                runCatching { closeFn.invokeWithArguments(recvFd) }
                runCatching { File(sockPath).delete() }
            }
        }
    }

    @Test
    fun `host unix socket endpoints unreachable from production landlocked worker`() {
        assumeLinux()
        // Abstract unix socket listener in host net namespace (control).
        val absName = "m33m_c4_" + java.util.UUID.randomUUID().toString().replace("-", "").take(12)
        val linker = Linker.nativeLinker()
        val socketFn = linker.downcallHandle(linker.defaultLookup().find("socket").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val bindFn = linker.downcallHandle(linker.defaultLookup().find("bind").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT))
        val listenFn = linker.downcallHandle(linker.defaultLookup().find("listen").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val closeFn = linker.downcallHandle(linker.defaultLookup().find("close").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
        val AF_UNIX = 1; val SOCK_STREAM = 1
        val absFd = (socketFn.invokeWithArguments(AF_UNIX, SOCK_STREAM, 0) as Int)
        assertTrue(absFd >= 0)
        val pathSockDir = Files.createTempDirectory("uds-c4-host").toFile().also { tempDirs += it }
        val pathSock = File(pathSockDir, "c4.sock").absolutePath
        val pathFd = (socketFn.invokeWithArguments(AF_UNIX, SOCK_STREAM, 0) as Int)
        assertTrue(pathFd >= 0)
        try {
            Arena.ofConfined().use { arena ->
                // bind abstract listener
                val a = arena.allocate(110L); a.fill(0)
                a.set(ValueLayout.JAVA_SHORT, 0L, AF_UNIX.toShort())
                val nb = absName.toByteArray(Charsets.UTF_8)
                for (i in nb.indices) a.set(ValueLayout.JAVA_BYTE, 2L + 1L + i.toLong(), nb[i])
                val absLen = 2 + 1 + nb.size
                assertEquals(0, bindFn.invokeWithArguments(absFd, a, absLen) as Int)
                assertEquals(0, listenFn.invokeWithArguments(absFd, 8) as Int)
                // bind pathname listener in host-only dir (not mounted in sandbox)
                val p = arena.allocate(110L); p.fill(0)
                p.set(ValueLayout.JAVA_SHORT, 0L, AF_UNIX.toShort())
                val pb = pathSock.toByteArray(Charsets.UTF_8)
                for (i in pb.indices) p.set(ValueLayout.JAVA_BYTE, 2L + i.toLong(), pb[i])
                val pLen = 2 + pb.size + 1
                assertEquals(0, bindFn.invokeWithArguments(pathFd, p, pLen) as Int)
                assertEquals(0, listenFn.invokeWithArguments(pathFd, 8) as Int)
            }
            val mgr = startLandlocked()
            val absRes = probe(mgr, "unix_abstract_connect", absName)
            val pathRes = probe(mgr, "unix_path_connect", pathSock)
            val pid = probe(mgr, "pid", "")
            println("M3.3m-C4 FD_AUDIT absName=$absName path=$pathSock pid=$pid abs=$absRes path=$pathRes")
            assertFalse(absRes.contains("OK"), "abstract unix socket in host netns must not be connectable from sandbox: $absRes")
            assertFalse(pathRes.contains("OK"), "host pathname unix socket must not be connectable from sandbox: $pathRes")
        } finally {
            runCatching { closeFn.invokeWithArguments(absFd) }
            runCatching { closeFn.invokeWithArguments(pathFd) }
            runCatching { File(pathSock).delete() }
        }
    }

    @Test
    fun `inherited unix datagram and pathname abstract sockets are not usable inside landlocked worker`() {
        assumeLinux()
        // UNIX datagram socketpair
        val linker = Linker.nativeLinker()
        val socketpair = linker.downcallHandle(linker.defaultLookup().find("socketpair").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS))
        val fds = Arena.ofConfined().use { arena ->
            val mem = arena.allocate(8L)
            val rc = socketpair.invokeWithArguments(1 /*AF_UNIX*/, 2 /*SOCK_DGRAM*/, 0, mem) as Int
            assertEquals(0, rc)
            intArrayOf(mem.getAtIndex(ValueLayout.JAVA_INT, 0), mem.getAtIndex(ValueLayout.JAVA_INT, 1))
        }
        // pathname unix socket server (host side)
        val sockPath = Files.createTempDirectory("uds").resolve("s.sock").toString()
        tempDirs += File(sockPath).parentFile
        val udsAddr = java.net.UnixDomainSocketAddress.of(sockPath)
        val serverChannel = java.nio.channels.ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX)
        serverChannel.bind(udsAddr)
        try {
            val mgr = startLandlocked()
            val dgramExists = probe(mgr, "fd_exists", fds[0].toString())
            val dgramSend = probe(mgr, "fd_socket_sendraw", fds[0].toString())
            val pathConnect = probe(mgr, "unix_path_connect", sockPath)
            val abstractConnect = probe(mgr, "unix_abstract_connect", "cs_m3m3_nonexistent")
            println("M3.3m-A FD_AUDIT dgramExists=$dgramExists dgramSend=$dgramSend pathConnect=$pathConnect abstractConnect=$abstractConnect")
            assertFalse(dgramExists.startsWith("FD:true"), "inherited unix dgram fd must not survive: $dgramExists")
            assertFalse(dgramSend.startsWith("FD_SEND_OK"), "raw send on inherited unix dgram fd must not succeed: $dgramSend")
            assertFalse(pathConnect.startsWith("UNIX_CONNECT_OK"), "pathname unix socket connect must not succeed from worker: $pathConnect")
            assertFalse(abstractConnect.startsWith("UNIX_ABSTRACT_CONNECT_OK"), "abstract unix socket connect must not succeed from worker: $abstractConnect")
        } finally {
            val close = Linker.nativeLinker().downcallHandle(Linker.nativeLinker().defaultLookup().find("close").get(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT))
            runCatching { close.invokeWithArguments(fds[0]) }
            runCatching { close.invokeWithArguments(fds[1]) }
            runCatching { serverChannel.close() }
            runCatching { File(sockPath).delete() }
        }
    }
}
