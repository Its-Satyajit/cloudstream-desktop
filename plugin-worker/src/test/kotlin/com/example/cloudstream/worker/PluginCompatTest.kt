package com.example.cloudstream.worker

import android.content.Context
import com.lagradost.cloudstream3.plugins.Plugin
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PluginCompatTest {
    class TestPlugin : Plugin() {
        var ctx: Context? = null
        override fun load(context: Context) { ctx = context }
    }

    @Test
    fun pluginLoadReceivesNonNullContextAndFallsBackShape() {
        val p = TestPlugin()
        p.load(Context())
        assertNotNull(p.ctx)
        // also ensure base no-arg load exists
        p.load()
        assertTrue(true)
    }
}
