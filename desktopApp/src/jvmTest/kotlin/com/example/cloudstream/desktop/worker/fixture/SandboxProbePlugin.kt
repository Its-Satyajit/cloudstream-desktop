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
                val host = arg.substringBefore(":")
                val port = arg.substringAfter(":").toInt()
                Socket().use { s -> s.connect(InetSocketAddress(host, port), 1000); "CONNECT_OK" }
            }.getOrElse { "CONNECT_DENIED:${it.javaClass.simpleName}:${it.message}" }
            "pid" -> "PID:${ProcessHandle.current().pid()}"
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
                val n = arg.toInt()
                val latch = java.util.concurrent.CountDownLatch(1)
                val started = java.util.concurrent.atomic.AtomicInteger(0)
                val threads = (1..n).map {
                    Thread({
                        started.incrementAndGet()
                        runCatching { latch.await(10, java.util.concurrent.TimeUnit.SECONDS) }
                    }, "probe-t-$it")
                }
                threads.forEach { it.isDaemon = true; it.start() }
                // wait for threads to start
                var waited = 0
                while (started.get() < n && waited < 5000) { Thread.sleep(50); waited += 50 }
                val got = started.get()
                latch.countDown()
                threads.forEach { it.join(1000) }
                "THREADS:$got"
            }.getOrElse { "THREADS_FAIL:${it.javaClass.simpleName}:${it.message}" }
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
}
