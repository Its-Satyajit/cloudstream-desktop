package com.example.cloudstream.desktop.worker

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@Timeout(value = 30, unit = TimeUnit.SECONDS)
class DesktopWorkerLifecycleTest {

    @Test
    fun `close before worker created is idempotent`() {
        val lc = DesktopWorkerLifecycle()
        assertFalse(lc.hasWorker())
        lc.close()
        lc.close() // duplicate
        assertTrue(lc.isClosed())
        assertFalse(lc.hasWorker())
    }

    @Test
    fun `duplicate close after worker creation is safe`() {
        val lc = DesktopWorkerLifecycle()
        // no real worker started; just ensure double-close doesn't throw
        lc.close()
        lc.close()
        assertTrue(lc.isClosed())
    }

    @Test
    fun `getOrCreateWorker rejects after close`() {
        val lc = DesktopWorkerLifecycle()
        lc.close()
        val ex = assertThrows(IllegalStateException::class.java) {
            lc.getOrCreateWorker { throw AssertionError("factory must not run when closed") }
        }
        assertTrue(ex.message!!.contains("closed"))
    }

    @Test
    fun `factory called once for single runtime`() {
        val lc = DesktopWorkerLifecycle()
        val calls = AtomicInteger(0)
        // Use a real WorkerProcessManager but do not start it (close is safe on unstarted manager).
        val cp = System.getProperty("java.class.path").split(java.io.File.pathSeparator).filter { it.isNotBlank() }
        val mgr = WorkerProcessManager(WorkerLaunchConfig(classpath = cp, programArgs = emptyList()))
        val a = lc.getOrCreateWorker { calls.incrementAndGet(); mgr }
        val b = lc.getOrCreateWorker { calls.incrementAndGet(); WorkerProcessManager(WorkerLaunchConfig(classpath = cp, programArgs = emptyList())) }
        assertSame(a, b)
        assertEquals(1, calls.get())
        assertTrue(lc.hasWorker())
        lc.close()
        assertTrue(lc.isClosed())
    }

    @Test
    fun `partial startup failure does not retain worker`() {
        val lc = DesktopWorkerLifecycle()
        val ex = assertThrows(RuntimeException::class.java) {
            lc.getOrCreateWorker { throw RuntimeException("boom") }
        }
        assertEquals("boom", ex.message)
        assertFalse(lc.hasWorker())
        assertFalse(lc.isClosed()) // lifecycle itself still usable
        lc.close()
    }

    @Test
    fun `shutdown hook cannot be installed twice`() {
        val lc = DesktopWorkerLifecycle()
        // Use a fake runtime by installing then expecting failure on same lifecycle.
        // We avoid actually mutating real Runtime by checking the guard via reflection-free path:
        // install on a fresh Runtime isn't possible; instead verify flag behavior by calling close path.
        // Install on real runtime only if we can remove; but easier: test the guard directly.
        // Here we rely on installShutdownHook using Runtime.getRuntime(); to avoid leaking hooks,
        // install then close removes hook.
        val hook = lc.installShutdownHook()
        try {
            assertThrows(IllegalStateException::class.java) { lc.installShutdownHook() }
        } finally {
            runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
            runCatching { lc.close() }
        }
    }
}
