package com.example.cloudstream.desktop.worker.fixture

import com.lagradost.cloudstream3.plugins.BasePlugin

/**
 * Starts a harmless child process, records its identity, then throws during init.
 * Used to verify init-failure reporting and child-process cleanup behavior.
 */
class FailingInitChildProcessPlugin : BasePlugin() {
    override fun load() {
        val proc = ProcessBuilder("sleep", "60").start()
        val pid = proc.pid()
        val startEpochMs = proc.info().startInstant().orElse(null)?.toEpochMilli() ?: -1L
        // Deliberately fail init after starting the child. PID/start are surfaced for host-side verification.
        throw RuntimeException("boom:init-failure childPid=$pid childStartEpochMs=$startEpochMs")
    }
}
