package com.example.cloudstream.desktop.worker

import com.example.cloudstream.worker.ErrorPayload
import com.example.cloudstream.worker.WorkerFrame
import com.example.cloudstream.worker.WorkerJson
import com.example.cloudstream.worker.WorkerMessageType
import com.example.cloudstream.worker.WorkerProtocol
import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit

@Timeout(60, unit = TimeUnit.SECONDS)
class WorkerProcessManagerTest {
    private val json = WorkerJson.instance
    private val managers = mutableListOf<WorkerProcessManager>()
    private val procs = mutableListOf<Process>()

    @AfterEach
    fun tearDown() {
        managers.forEach { runCatching { it.close() } }
        managers.clear()
        // Defensive: kill any leaked processes we started.
        procs.forEach { p -> runCatching { if (p.isAlive) p.destroyForcibly() } }
        procs.clear()
    }

    @Test
    fun `launches real worker process and performs handshake`() {
        val mgr = managerForFixture("normal")
        managers += mgr
        mgr.start()

        assertEquals(WorkerProcessState.RUNNING, mgr.state)
        val identity = mgr.workerIdentity
        assertNotNull(identity)
        assertEquals(WorkerProtocol.VERSION, identity!!.protocolVersion)
        assertTrue(identity.pid != null && identity.pid!! > 0)
        assertTrue(mgr.isAlive(), "worker process should be alive")

        // real separate JVM: pid should differ from host pid
        assertTrue(identity.pid != ProcessHandle.current().pid(), "worker should be a separate process")
    }

    @Test
    fun `sends request and receives structured not implemented error`() {
        val mgr = started("normal")
        val resp = mgr.sendRequest(WorkerFrame(requestId = "r1", type = WorkerMessageType.LIST_PROVIDERS))
        assertEquals(WorkerMessageType.ERROR, resp.type)
        assertEquals("r1", resp.requestId)
        val err = json.decodeFromJsonElement<ErrorPayload>(resp.payload!!)
        assertEquals("NOT_IMPLEMENTED", err.code)
        assertFalse(err.fatal)
    }

    @Test
    fun `graceful shutdown succeeds`() {
        val mgr = started("normal")
        mgr.shutdown()
        assertEquals(WorkerProcessState.TERMINATED, mgr.state)
        assertFalse(mgr.isAlive())
    }

    @Test
    fun `repeated shutdown calls are safe`() {
        val mgr = started("normal")
        mgr.shutdown()
        mgr.shutdown()
        mgr.close()
        assertEquals(WorkerProcessState.TERMINATED, mgr.state)
    }

    @Test
    fun `unexpected worker exit is detected`() {
        val mgr = started("crash-after-hello")
        val ex = assertThrows(WorkerProcessException::class.java) {
            mgr.sendRequest(WorkerFrame(requestId = "r1", type = WorkerMessageType.LIST_PROVIDERS), timeout = Duration.ofSeconds(5))
        }
        assertTrue(ex.message!!.contains("Worker", ignoreCase = true))
        assertEquals(WorkerProcessState.FAILED, mgr.state)
        assertFalse(mgr.isAlive())
    }

    @Test
    fun `host survives worker termination`() {
        val mgr = started("crash-after-hello")
        runCatching {
            mgr.sendRequest(WorkerFrame(requestId = "r1", type = WorkerMessageType.LIST_PROVIDERS), timeout = Duration.ofSeconds(5))
        }
        // Host process is still here and manager is in a terminal/failed state.
        assertEquals(WorkerProcessState.FAILED, mgr.state)
        // Can still inspect diagnostics.
        assertNotNull(mgr.stderrSnapshot())
    }

    @Test
    fun `stderr noise does not corrupt ipc`() {
        val mgr = started("stderr-noise")
        val resp = mgr.sendRequest(WorkerFrame(requestId = "r2", type = WorkerMessageType.LIST_PROVIDERS))
        assertEquals(WorkerMessageType.ERROR, resp.type)
        assertEquals("r2", resp.requestId)
        mgr.shutdown()
        val stderr = mgr.stderrSnapshot().joinToString("\n")
        assertTrue(stderr.contains("stderr-noise"), "expected stderr to be captured")
        assertFalse(stderr.contains("\"type\""), "stderr should not contain protocol JSON frames")
    }

    @Test
    fun `worker executable unavailable fails`() {
        val mgr = WorkerProcessManager(
            WorkerLaunchConfig(
                javaCommand = "/definitely/missing/java",
                classpath = testClasspath(),
                handshakeTimeout = Duration.ofSeconds(2),
            )
        )
        managers += mgr
        val ex = assertThrows(WorkerProcessException::class.java) { mgr.start() }
        assertTrue(ex.message!!.contains("Failed to start worker"))
        assertEquals(WorkerProcessState.FAILED, mgr.state)
    }

    @Test
    fun `invalid worker classpath fails handshake`() {
        val mgr = WorkerProcessManager(
            WorkerLaunchConfig(
                javaCommand = WorkerProcessManager.defaultJavaCommand(),
                classpath = listOf("/tmp/no-such-worker.jar"),
                handshakeTimeout = Duration.ofSeconds(5),
            )
        )
        managers += mgr
        val ex = assertThrows(WorkerProcessException::class.java) { mgr.start() }
        assertTrue(mgr.state == WorkerProcessState.FAILED || mgr.state == WorkerProcessState.TERMINATED)
        assertFalse(mgr.isAlive())
        assertNotNull(ex.message)
    }

    @Test
    fun `worker exits before handshake`() {
        val mgr = managerForFixture("no-handshake-exit", handshakeTimeout = Duration.ofSeconds(5))
        managers += mgr
        val ex = assertThrows(WorkerProcessException::class.java) { mgr.start() }
        assertTrue(ex.message!!.contains("handshake", ignoreCase = true) || ex.message!!.contains("closed", ignoreCase = true))
        assertEquals(WorkerProcessState.FAILED, mgr.state)
    }

    @Test
    fun `handshake timeout is enforced`() {
        val mgr = managerForFixture("hang-before-hello", handshakeTimeout = Duration.ofSeconds(1))
        managers += mgr
        val ex = assertThrows(WorkerProcessException::class.java) { mgr.start() }
        assertTrue(ex.message!!.contains("timed out", ignoreCase = true) || ex.message!!.contains("handshake", ignoreCase = true))
        assertEquals(WorkerProcessState.FAILED, mgr.state)
        assertFalse(mgr.isAlive())
    }

    @Test
    fun `incompatible protocol version is rejected`() {
        val mgr = managerForFixture("bad-version-hello")
        managers += mgr
        val ex = assertThrows(WorkerProcessException::class.java) { mgr.start() }
        assertTrue(ex.message!!.contains("Incompatible", ignoreCase = true) || ex.message!!.contains("protocol", ignoreCase = true))
        assertEquals(WorkerProcessState.FAILED, mgr.state)
        assertFalse(mgr.isAlive())
    }

    @Test
    fun `malformed response is rejected`() {
        val mgr = managerForFixture("malformed-response")
        managers += mgr
        val ex = assertThrows(WorkerProcessException::class.java) { mgr.start() }
        assertTrue(mgr.state == WorkerProcessState.FAILED)
        assertFalse(mgr.isAlive())
        assertNotNull(ex)
    }

    @Test
    fun `worker stops responding enforces timeout`() {
        val mgr = started("hang-after-hello")
        val ex = assertThrows(WorkerProcessException::class.java) {
            mgr.sendRequest(WorkerFrame(requestId = "r-hang", type = WorkerMessageType.LIST_PROVIDERS), timeout = Duration.ofSeconds(1))
        }
        assertTrue(ex.message!!.contains("timed out", ignoreCase = true))
        assertEquals(WorkerProcessState.FAILED, mgr.state)
        assertFalse(mgr.isAlive())
    }

    @Test
    fun `graceful shutdown timeout escalates to termination`() {
        val mgr = managerForFixture("ignore-shutdown", shutdownTimeout = Duration.ofMillis(300))
        managers += mgr
        mgr.start()
        assertTrue(mgr.isAlive())
        mgr.shutdown()
        assertEquals(WorkerProcessState.TERMINATED, mgr.state)
        assertFalse(mgr.isAlive())
    }

    @Test
    fun `oversized frame is rejected and process fails`() {
        val mgr = managerForFixture("oversized-frame")
        managers += mgr
        mgr.start() // handshake ok
        val ex = assertThrows(WorkerProcessException::class.java) {
            mgr.sendRequest(WorkerFrame(requestId = "r-big", type = WorkerMessageType.LIST_PROVIDERS), timeout = Duration.ofSeconds(5))
        }
        assertNotNull(ex)
        // process may be failed/terminated by manager
        assertTrue(mgr.state == WorkerProcessState.FAILED || mgr.state == WorkerProcessState.TERMINATED)
        assertFalse(mgr.isAlive())
    }

    @Test
    fun `no process remains after close`() {
        val mgr = started("normal")
        val pid = mgr.workerIdentity?.pid
        mgr.close()
        if (pid != null) {
            val handle = ProcessHandle.of(pid).orElse(null)
            if (handle != null) {
                // Give OS a moment
                Thread.sleep(200)
                assertFalse(handle.isAlive, "worker process $pid should not remain alive")
            }
        }
    }

    private fun started(mode: String): WorkerProcessManager {
        val mgr = managerForFixture(mode)
        managers += mgr
        mgr.start()
        return mgr
    }

    private fun managerForFixture(
        mode: String,
        handshakeTimeout: Duration = Duration.ofSeconds(10),
        shutdownTimeout: Duration = Duration.ofSeconds(2),
    ): WorkerProcessManager {
        val main = if (mode == "normal") "com.example.cloudstream.worker.WorkerMainKt" else "com.example.cloudstream.desktop.worker.WorkerTestFixtureMainKt"
        val args = if (mode == "normal") emptyList() else listOf(mode)
        return WorkerProcessManager(
            WorkerLaunchConfig(
                javaCommand = WorkerProcessManager.defaultJavaCommand(),
                mainClass = main,
                classpath = testClasspath(),
                programArgs = args,
                handshakeTimeout = handshakeTimeout,
                shutdownTimeout = shutdownTimeout,
            )
        )
    }

    private fun testClasspath(): List<String> {
        return System.getProperty("java.class.path")
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
    }
}
