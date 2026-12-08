package com.example.cloudstream.desktop.worker

import java.io.Closeable
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Application-level owner for the desktop plugin worker.
 *
 * Owns at most one [WorkerProcessManager] per application runtime, installs a JVM
 * shutdown hook for normal JVM termination, and provides idempotent, bounded cleanup.
 */
class DesktopWorkerLifecycle : Closeable {
    private val managerRef = AtomicReference<WorkerProcessManager?>(null)
    private val closed = AtomicBoolean(false)
    private val hookInstalled = AtomicBoolean(false)

    @Volatile
    private var shutdownHook: Thread? = null

    /** Returns the existing worker or creates one via [factory]. At most one manager per runtime. */
    fun getOrCreateWorker(factory: () -> WorkerProcessManager): WorkerProcessManager {
        check(!closed.get()) { "DesktopWorkerLifecycle is closed" }
        managerRef.get()?.let { return it }
        synchronized(this) {
            check(!closed.get()) { "DesktopWorkerLifecycle is closed" }
            managerRef.get()?.let { return it }
            val created = factory()
            managerRef.set(created)
            if (closed.get()) { // close() raced with creation
                managerRef.getAndSet(null)?.let { runCatching { it.close() } }
                throw IllegalStateException("DesktopWorkerLifecycle closed during worker creation")
            }
            return created
        }
    }

    /** Registers a JVM shutdown hook once. Safe to call before any worker is created. */
    @Synchronized
    fun installShutdownHook(runtime: Runtime = Runtime.getRuntime()): Thread {
        check(!hookInstalled.get()) { "Shutdown hook already installed" }
        val hook = Thread({
            runCatching { close() }
        }, "cloudstream-worker-lifecycle-shutdown")
        shutdownHook = hook
        runtime.addShutdownHook(hook)
        hookInstalled.set(true)
        return hook
    }

    /** Idempotent, bounded cleanup. Safe to call from normal exit and shutdown hook. */
    override fun close() {
        if (!closed.compareAndSet(false, true)) {
            // already closed; still best-effort ensure manager is closed
            managerRef.get()?.let { runCatching { it.close() } }
            return
        }
        val mgr = synchronized(this) { managerRef.getAndSet(null) }
        mgr?.let { runCatching { it.close() } }
        // Best-effort hook removal (no-op if running inside the hook).
        val hook = shutdownHook
        if (hook != null && Thread.currentThread() !== hook) {
            runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
        }
    }

    fun isClosed(): Boolean = closed.get()
    fun hasWorker(): Boolean = managerRef.get() != null
    fun workerOrNull(): WorkerProcessManager? = managerRef.get()
}
