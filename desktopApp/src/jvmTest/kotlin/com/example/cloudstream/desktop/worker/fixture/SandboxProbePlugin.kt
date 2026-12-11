package com.example.cloudstream.desktop.worker.fixture

import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.plugins.BasePlugin
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

class SandboxProbePlugin : BasePlugin() {
    override fun load() {
        registerMainAPI(SandboxProbeProvider())
    }
}

class SandboxProbeProvider : MainAPI() {
    override var name = "SandboxProbeProvider"
    override var mainUrl = "https://fixture.local"
    override var lang = "en"
    override val supportedTypes = setOf(TvType.Movie)

    override suspend fun search(query: String): List<SearchResponse>? {
        val parts = query.split("|")
        val action = parts.getOrNull(0).orEmpty()
        val arg = parts.getOrNull(1).orEmpty()
        val result = when (action) {
            "read" -> runCatching { File(arg).readText(); "READ_OK" }.getOrElse { "READ_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "write" -> runCatching { File(arg).writeText("pwned"); "WRITE_OK" }.getOrElse { "WRITE_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "create" -> runCatching { File(arg).writeText("x"); "CREATE_OK" }.getOrElse { "CREATE_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "mkdir" -> runCatching { val ok = File(arg).mkdirs(); if (ok || File(arg).isDirectory) "MKDIR_OK" else "MKDIR_DENIED:false" }.getOrElse { "MKDIR_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "delete" -> runCatching { val ok = File(arg).delete(); if (ok) "DELETE_OK" else "DELETE_DENIED:false" }.getOrElse { "DELETE_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "exists" -> runCatching { "EXISTS:${File(arg).exists()}" }.getOrElse { "EXISTS_ERR:${it.javaClass.simpleName}" }
            "connect" -> runCatching {
                val (host, port) = parseHostPort(arg)
                Socket().use { s -> s.connect(InetSocketAddress(host, port), 1000); "CONNECT_OK" }
            }.getOrElse { "CONNECT_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "udp_send" -> runCatching {
                val (host, port) = parseHostPort(arg)
                java.net.DatagramSocket().use { ds ->
                    ds.soTimeout = 1000
                    val data = byteArrayOf(1, 2, 3)
                    val pkt = java.net.DatagramPacket(data, data.size, InetSocketAddress(host, port))
                    ds.send(pkt)
                    val buf = java.net.DatagramPacket(ByteArray(512), 512)
                    runCatching { ds.receive(buf) }
                    "UDP_SENT"
                }
            }.getOrElse { "UDP_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "dns_tcp" -> runCatching {
                val (host, port) = parseHostPort(arg)
                Socket().use { s -> s.connect(InetSocketAddress(host, port), 1000); "DNS_TCP_CONNECT_OK" }
            }.getOrElse { "DNS_TCP_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "iface_info" -> runCatching {
                val ifaces = java.net.NetworkInterface.getNetworkInterfaces().toList().map { ni ->
                    ni.name + ":" + ni.isUp + ":" + ni.inetAddresses.toList().map { it.hostAddress }
                }
                "IFACES:" + ifaces.joinToString(";")
            }.getOrElse { "IFACE_ERR:${it.javaClass.simpleName}:${it.message}" }
            "routes" -> runCatching {
                val v4 = runCatching { File("/proc/net/route").readLines() }.getOrElse { listOf("ERR:${it.message}") }
                val v6 = runCatching { File("/proc/net/ipv6_route").readLines() }.getOrElse { listOf("ERR:${it.message}") }
                "ROUTES4=" + v4.size + ";ROUTES6=" + v6.size + ";V4=" + v4.joinToString("|") + ";V6=" + v6.take(3).joinToString("|")
            }.getOrElse { "ROUTES_ERR:${it.javaClass.simpleName}:${it.message}" }
            "pid" -> "PID:${ProcessHandle.current().pid()}"
            "spawn_child_sleep" -> runCatching {
                val secs = arg.toLongOrNull() ?: 30L
                val proc = ProcessBuilder("sleep", secs.toString()).start()
                "CHILD_PID:${proc.pid()}"
            }.getOrElse { "CHILD_ERR:${it.javaClass.simpleName}:${it.message}" }
            "read_thread" -> runThreaded { runCatching { File(arg).readText(); "READ_OK" }.getOrElse { "READ_DENIED:${it.javaClass.simpleName}:${it.message}" } }
            "write_thread" -> runThreaded { runCatching { File(arg).writeText("pwned"); "WRITE_OK" }.getOrElse { "WRITE_DENIED:${it.javaClass.simpleName}:${it.message}" } }
            "read_many_threads" -> runManyThreads(4) { runCatching { File(arg).readText(); "READ_OK" }.getOrElse { "READ_DENIED:${it.javaClass.simpleName}:${it.message}" } }
            "fd_exists" -> runCatching {
                val n = arg.toInt()
                val p = File("/proc/self/fd/$n")
                val exists = p.exists()
                val target = runCatching { p.canonicalPath }.getOrNull()
                "FD:$exists:$target"
            }.getOrElse { "FD_ERR:${it.javaClass.simpleName}:${it.message}" }
            "fd_read" -> runCatching {
                val n = arg.toInt()
                File("/proc/self/fd/$n").readText()
                "FD_READ_OK"
            }.getOrElse { "FD_READ_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "fd_audit" -> runCatching {
                // Triage evidence for fd-inheritance checks: reports whether fd N is open,
                // what file it actually refers to, and whether its CONTENT contains a marker
                // (e.g. the host secret). Number-blind FD_READ_OK alone cannot distinguish a
                // leaked host fd from a transient JVM-internal fd occupying the same number.
                val (nStr, marker) = arg.split(":", limit = 2)
                val n = nStr.toInt()
                val link = File("/proc/self/fd/$n")
                val exists = link.exists()
                val target = runCatching { link.canonicalPath }.getOrNull()
                val contentHasMarker = if (exists) {
                    runCatching { link.readText().contains(marker) }.getOrDefault(false)
                } else false
                val openFds = File("/proc/self/fd").listFiles()?.size ?: -1
                "FD_AUDIT:exists=$exists:target=$target:marker=$contentHasMarker:openfds=$openFds"
            }.getOrElse { "FD_AUDIT_ERR:${it.javaClass.simpleName}:${it.message}" }
            "fd_openat_read" -> runCatching {
                val (fdStr, child) = arg.split(":", limit = 2)
                val txt = File("/proc/self/fd/${fdStr.toInt()}/$child").readText()
                "FD_OPENAT_OK:$txt"
            }.getOrElse { "FD_OPENAT_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "fd_openat_raw" -> runCatching {
                val (fdStr, child) = arg.split(":", limit = 2)
                val dirfd = fdStr.toInt()
                val linker = java.lang.foreign.Linker.nativeLinker()
                val openat = linker.downcallHandle(linker.defaultLookup().find("openat").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.JAVA_INT))
                val readFn = linker.downcallHandle(linker.defaultLookup().find("read").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_LONG, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.JAVA_LONG))
                val closeFn = linker.downcallHandle(linker.defaultLookup().find("close").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT))
                java.lang.foreign.Arena.ofConfined().use { arena ->
                    val bytes = (child + "\u0000").toByteArray(Charsets.UTF_8)
                    val name = arena.allocate(bytes.size.toLong())
                    java.lang.foreign.MemorySegment.copy(bytes, 0, name, java.lang.foreign.ValueLayout.JAVA_BYTE, 0, bytes.size)
                    val fd = openat.invokeWithArguments(dirfd, name, 0) as Int
                    if (fd < 0) return@use "FD_OPENAT_RAW_DENIED:fd=$fd"
                    val buf = arena.allocate(64L)
                    val n = readFn.invokeWithArguments(fd, buf, 64L) as Long
                    closeFn.invokeWithArguments(fd)
                    "FD_OPENAT_RAW_OK:n=$n"
                }
            }.getOrElse { "FD_OPENAT_RAW_ERR:${it.javaClass.simpleName}:${it.message}" }
            "fd_socket_send" -> runCatching {
                val n = arg.toInt()
                // Best-effort: check if fd exists and try to write to /proc/self/fd/N (works for sockets as files sometimes)
                val p = File("/proc/self/fd/$n")
                val exists = p.exists()
                val target = runCatching { p.canonicalPath }.getOrNull()
                val canRead = runCatching { java.io.FileInputStream(p).use { it.read() }; true }.getOrDefault(false)
                "FD_SOCKET:exists=$exists:target=$target:readable=$canRead"
            }.getOrElse { "FD_SOCKET_ERR:${it.javaClass.simpleName}:${it.message}" }
            "fd_socket_sendraw" -> runCatching {
                val n = arg.toInt()
                val linker = java.lang.foreign.Linker.nativeLinker()
                val sendFn = linker.downcallHandle(linker.defaultLookup().find("send").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_LONG, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.JAVA_LONG, java.lang.foreign.ValueLayout.JAVA_INT))
                java.lang.foreign.Arena.ofConfined().use { arena ->
                    val msgBytes = "PING".toByteArray(Charsets.UTF_8)
                    val msg = arena.allocate(msgBytes.size.toLong())
                    java.lang.foreign.MemorySegment.copy(msgBytes, 0, msg, java.lang.foreign.ValueLayout.JAVA_BYTE, 0, msgBytes.size)
                    val r = sendFn.invokeWithArguments(n, msg, msgBytes.size.toLong(), 0) as Long
                    if (r < 0) "FD_SEND_ERR:$r" else "FD_SEND_OK:$r"
                }
            }.getOrElse { "FD_SEND_ERR:${it.javaClass.simpleName}:${it.message}" }
            "fd_fstat" -> runCatching {
                val n = arg.toInt()
                val linker = java.lang.foreign.Linker.nativeLinker()
                // struct stat is arch-dependent; use fstat via syscall-friendly 'statx'? No. Use fstat and read st_mode at offset 24 on x86_64 glibc.
                val fstatFn = linker.downcallHandle(linker.defaultLookup().find("fstat").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS))
                java.lang.foreign.Arena.ofConfined().use { arena ->
                    val buf = arena.allocate(256L)
                    val r = fstatFn.invokeWithArguments(n, buf) as Int
                    if (r != 0) return@use "FD_FSTAT_ERR:r=$r"
                    val mode = buf.get(java.lang.foreign.ValueLayout.JAVA_INT, 24L) // st_mode offset x86_64
                    "FD_FSTAT_OK:mode=$mode"
                }
            }.getOrElse { "FD_FSTAT_ERR:${it.javaClass.simpleName}:${it.message}" }
            "fd_openat2_raw" -> runCatching {
                val (fdStr, child) = arg.split(":", limit = 2)
                val dirfd = fdStr.toInt()
                val linker = java.lang.foreign.Linker.nativeLinker()
                val syscallFn = runCatching {
                    linker.downcallHandle(linker.defaultLookup().find("syscall").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_LONG, java.lang.foreign.ValueLayout.JAVA_LONG, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.JAVA_LONG))
                }.getOrNull() ?: return@runCatching "FD_OPENAT2_UNSUPPORTED:no_syscall"
                java.lang.foreign.Arena.ofConfined().use { arena ->
                    val bytes = (child + "\u0000").toByteArray(Charsets.UTF_8)
                    val name = arena.allocate(bytes.size.toLong())
                    java.lang.foreign.MemorySegment.copy(bytes, 0, name, java.lang.foreign.ValueLayout.JAVA_BYTE, 0, bytes.size)
                    val how = arena.allocate(24L) // struct open_how { u64 flags; u64 mode; u64 resolve; }
                    how.fill(0)
                    val SYS_openat2 = 437L // x86_64
                    val fd = syscallFn.invokeWithArguments(SYS_openat2, dirfd, name, how, 24L) as Long
                    if (fd < 0) return@use "FD_OPENAT2_DENIED:fd=$fd"
                    val closeFn = linker.downcallHandle(linker.defaultLookup().find("close").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT))
                    closeFn.invokeWithArguments(fd.toInt())
                    "FD_OPENAT2_OK"
                }
            }.getOrElse { "FD_OPENAT2_ERR:${it.javaClass.simpleName}:${it.message}" }
            "fd_listen_accept" -> runCatching {
                val n = arg.toInt()
                val linker = java.lang.foreign.Linker.nativeLinker()
                val fstatFn = linker.downcallHandle(linker.defaultLookup().find("fstat").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS))
                val accept4Fn = runCatching {
                    linker.downcallHandle(linker.defaultLookup().find("accept4").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.JAVA_INT))
                }.getOrNull()
                val closeFn = linker.downcallHandle(linker.defaultLookup().find("close").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT))
                val errnoFn = runCatching { linker.downcallHandle(linker.defaultLookup().find("__errno_location").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.ADDRESS)) }.getOrNull()
                fun errno(): Int = if (errnoFn == null) -1 else (errnoFn.invokeWithArguments() as java.lang.foreign.MemorySegment).reinterpret(4).get(java.lang.foreign.ValueLayout.JAVA_INT, 0)
                java.lang.foreign.Arena.ofConfined().use { arena ->
                    val st = arena.allocate(256L)
                    val sr = fstatFn.invokeWithArguments(n, st) as Int
                    val stMode = if (sr == 0) st.get(java.lang.foreign.ValueLayout.JAVA_INT, 24L) else -1
                    val stIno = if (sr == 0) st.get(java.lang.foreign.ValueLayout.JAVA_LONG, 8L) else -1L
                    val stDev = if (sr == 0) st.get(java.lang.foreign.ValueLayout.JAVA_LONG, 0L) else -1L
                    val ident = "dev=$stDev,ino=$stIno,mode=$stMode,fstat=$sr"
                    if (accept4Fn == null) return@use "FD_ACCEPT:no_accept4:$ident"
                    val addr = arena.allocate(128L)
                    val len = arena.allocate(java.lang.foreign.ValueLayout.JAVA_INT)
                    len.set(java.lang.foreign.ValueLayout.JAVA_INT, 0, 128)
                    val SOCK_NONBLOCK = 2048
                    val r = accept4Fn.invokeWithArguments(n, addr, len, SOCK_NONBLOCK) as Int
                    if (r >= 0) {
                        closeFn.invokeWithArguments(r)
                        "FD_ACCEPT_OK:$ident:accepted=$r"
                    } else {
                        "FD_ACCEPT_ERR:$ident:errno=${errno()}"
                    }
                }
            }.getOrElse { "FD_ACCEPT_EX:${it.javaClass.simpleName}:${it.message}" }
            "fd_dgram_recv" -> runCatching {
                val n = arg.toInt()
                val linker = java.lang.foreign.Linker.nativeLinker()
                val fstatFn = linker.downcallHandle(linker.defaultLookup().find("fstat").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS))
                val recvfromFn = linker.downcallHandle(linker.defaultLookup().find("recvfrom").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_LONG, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.JAVA_LONG, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.ADDRESS))
                val errnoFn = runCatching { linker.downcallHandle(linker.defaultLookup().find("__errno_location").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.ADDRESS)) }.getOrNull()
                fun errno(): Int = if (errnoFn == null) -1 else (errnoFn.invokeWithArguments() as java.lang.foreign.MemorySegment).reinterpret(4).get(java.lang.foreign.ValueLayout.JAVA_INT, 0)
                java.lang.foreign.Arena.ofConfined().use { arena ->
                    val st = arena.allocate(256L)
                    val sr = fstatFn.invokeWithArguments(n, st) as Int
                    val stMode = if (sr == 0) st.get(java.lang.foreign.ValueLayout.JAVA_INT, 24L) else -1
                    val stIno = if (sr == 0) st.get(java.lang.foreign.ValueLayout.JAVA_LONG, 8L) else -1L
                    val stDev = if (sr == 0) st.get(java.lang.foreign.ValueLayout.JAVA_LONG, 0L) else -1L
                    val ident = "dev=$stDev,ino=$stIno,mode=$stMode,fstat=$sr"
                    val buf = arena.allocate(256L)
                    val MSG_DONTWAIT = 0x40
                    val r = recvfromFn.invokeWithArguments(n, buf, 256L, MSG_DONTWAIT, java.lang.foreign.MemorySegment.NULL, java.lang.foreign.MemorySegment.NULL) as Long
                    if (r >= 0) "FD_DGRAM_RECV_OK:$ident:bytes=$r" else "FD_DGRAM_RECV_ERR:$ident:errno=${errno()}:r=$r"
                }
            }.getOrElse { "FD_DGRAM_RECV_EX:${it.javaClass.simpleName}:${it.message}" }
            "unix_path_connect" -> runCatching {
                val path = arg
                val addr = java.net.UnixDomainSocketAddress.of(path)
                java.nio.channels.SocketChannel.open(addr).use { "UNIX_CONNECT_OK" }
            }.getOrElse { "UNIX_CONNECT_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "unix_abstract_connect" -> runCatching {
                // Linux abstract namespace: sockaddr_un sun_path[0]=0 then name
                val name = arg.toByteArray(Charsets.UTF_8)
                val linker = java.lang.foreign.Linker.nativeLinker()
                val socketFn = linker.downcallHandle(linker.defaultLookup().find("socket").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT))
                val connectFn = linker.downcallHandle(linker.defaultLookup().find("connect").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.ADDRESS, java.lang.foreign.ValueLayout.JAVA_INT))
                val closeFn = linker.downcallHandle(linker.defaultLookup().find("close").get(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT))
                java.lang.foreign.Arena.ofConfined().use { arena ->
                    val fd = socketFn.invokeWithArguments(1 /*AF_UNIX*/, 1 /*SOCK_STREAM*/, 0) as Int
                    if (fd < 0) return@use "UNIX_ABSTRACT_ERR:socket=$fd"
                    val addr = arena.allocate(110L)
                    addr.fill(0)
                    addr.set(java.lang.foreign.ValueLayout.JAVA_SHORT, 0L, 1.toShort()) // AF_UNIX
                    // sun_path[0] already 0; copy name after
                    for (i in name.indices) addr.set(java.lang.foreign.ValueLayout.JAVA_BYTE, 2L + 1L + i.toLong(), name[i])
                    val len = 2 + 1 + name.size
                    val r = connectFn.invokeWithArguments(fd, addr, len) as Int
                    closeFn.invokeWithArguments(fd)
                    if (r == 0) "UNIX_ABSTRACT_CONNECT_OK" else "UNIX_ABSTRACT_CONNECT_DENIED:r=$r"
                }
            }.getOrElse { "UNIX_ABSTRACT_ERR:${it.javaClass.simpleName}:${it.message}" }
            "alloc_mb_hold" -> runCatching {
                val mb = arg.toInt()
                val chunks = mutableListOf<ByteArray>()
                repeat(mb) { chunks += ByteArray(1024 * 1024) }
                Thread.sleep(2000)
                "ALLOC_OK:${chunks.size}"
            }.getOrElse { "ALLOC_FAIL:${it.javaClass.simpleName}:${it.message}" }
            "alloc_mb_bg" -> runCatching {
                val mb = arg.toInt()
                Thread({
                    runCatching {
                        val chunks = mutableListOf<ByteArray>()
                        repeat(mb) { chunks += ByteArray(1024 * 1024); Thread.sleep(10) }
                        Thread.sleep(5000)
                    }
                }, "alloc-bg").apply { isDaemon = true }.start()
                "ALLOC_BG_STARTED"
            }.getOrElse { "ALLOC_BG_FAIL:${it.javaClass.simpleName}:${it.message}" }
            "cpu_burn_ms" -> runCatching {
                val ms = arg.toLong()
                val end = System.currentTimeMillis() + ms
                var x = 0L
                while (System.currentTimeMillis() < end) { x += 1; if (x % 1000000L == 0L) Math.sqrt(x.toDouble()) }
                "CPU_OK:$x"
            }.getOrElse { "CPU_FAIL:${it.javaClass.simpleName}:${it.message}" }
            "spawn_threads_hold" -> runCatching {
                val parts = arg.split(":")
                val n = parts[0].toInt()
                val holdMs = parts.getOrNull(1)?.toLongOrNull() ?: 3000L
                val latch = java.util.concurrent.CountDownLatch(1)
                val started = java.util.concurrent.atomic.AtomicInteger(0)
                val failed = java.util.concurrent.atomic.AtomicInteger(0)
                val firstError = java.util.concurrent.atomic.AtomicReference<String>("none")
                val threads = mutableListOf<Thread>()
                for (i in 1..n) {
                    try {
                        val th = Thread({
                            started.incrementAndGet()
                            runCatching { latch.await(holdMs + 2000, java.util.concurrent.TimeUnit.MILLISECONDS) }
                        }, "probe-t-$i")
                        th.isDaemon = true
                        th.start()
                        threads += th
                        if (i % 10 == 0) Thread.sleep(50) // slow ramp so host can observe cgroup counters
                    } catch (t: Throwable) {
                        failed.incrementAndGet()
                        firstError.compareAndSet("none", "${t.javaClass.simpleName}:${t.message}")
                        // keep trying a few times to ensure limit is actually hit
                        Thread.sleep(50)
                        if (failed.get() > 20) break
                    }
                }
                var waited = 0
                while (started.get() < threads.size && waited < 3000) { Thread.sleep(50); waited += 50 }
                val got = started.get()
                Thread.sleep(holdMs.coerceAtMost(5000))
                latch.countDown()
                threads.forEach { runCatching { it.join(1000) } }
                "THREADS:$got:FAILED:${failed.get()}:TOTAL:${threads.size}:ERR:${firstError.get()}"
            }.getOrElse { "THREADS_FAIL:${it.javaClass.simpleName}:${it.message}" }
            "unix_connect" -> runCatching {
                val addr = java.net.UnixDomainSocketAddress.of(java.nio.file.Path.of(arg))
                java.nio.channels.SocketChannel.open(addr).use { "UNIX_CONNECT_OK" }
            }.getOrElse { "UNIX_CONNECT_DENIED:${it.javaClass.simpleName}:${it.message}" }
            else -> "UNKNOWN:$action"
        }
        return listOf(
            newMovieSearchResponse(
                name = result,
                url = "https://fixture.local/probe?action=$action",
                type = TvType.Movie,
            )
        )
    }

    private fun runThreaded(block: () -> String): String {
        val ref = java.util.concurrent.atomic.AtomicReference("NO_RESULT")
        val th = Thread { ref.set(runCatching(block).getOrElse { "THREAD_ERR:${it.javaClass.simpleName}:${it.message}" }) }
        th.start(); th.join(5000)
        return ref.get()
    }

    private fun runManyThreads(n: Int, block: () -> String): String {
        val results = java.util.concurrent.CopyOnWriteArrayList<String>()
        val threads = (1..n).map { Thread { results += runCatching(block).getOrElse { "THREAD_ERR:${it.javaClass.simpleName}" } } }
        threads.forEach { it.start() }; threads.forEach { it.join(5000) }
        return results.sorted().joinToString(",")
    }

    private fun parseHostPort(arg: String): Pair<String, Int> {
        // Supports host:port and [ipv6]:port
        return if (arg.startsWith("[")) {
            val host = arg.substringAfter("[").substringBefore("]")
            val port = arg.substringAfterLast(":").toInt()
            host to port
        } else {
            val idx = arg.lastIndexOf(":")
            arg.substring(0, idx) to arg.substring(idx + 1).toInt()
        }
    }
}
