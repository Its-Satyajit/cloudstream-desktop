// CloudStream Desktop - Libmpv JNI Bindings
// Direct JNI binding to libmpv native library
// 
// This module provides low-level JNI bindings to libmpv.
// Native library (libmpv.so / mpv.dll / libmpv.dylib) must be installed.

package com.example.cloudstream.platform.playback.jni

import kotlin.js.JsExport

/**
 * Native libmpv interface.
 * 
 * Required system dependencies:
 * - Linux: libmpv-dev (apt install libmpv-dev)
 * - Windows: mpv.dll (bundled or system)
 * - macOS: mpv (brew install mpv)
 * 
 * The native library must be accessible via LD_LIBRARY_PATH (Linux) or
 * included in the application bundle (Windows/macOS).
 */
@JsExport
interface LibmpvNative {
    
    companion object {
        /** Load libmpv native library */
        init {
            try {
                System.loadLibrary("mpv")
            } catch (e: UnsatisfiedLinkError) {
                throw RuntimeException(
                    "Failed to load libmpv. Please ensure libmpv is installed:\n" +
                    "  Linux: sudo apt install libmpv-dev\n" +
                    "  Windows: Include mpv.dll with the application\n" +
                    "  macOS: brew install mpv\n" +
                    "Error: ${e.message}",
                    e
                )
            }
        }
    }
    
    // Core initialization
    fun mpv_create(): Long
    fun mpv_destroy(handle: Long)
    
    // Media loading
    fun mpv_loadfile(handle: Long, url: String, flags: Int): Int
    
    // Playback control
    fun mpv_command(handle: Long, args: Array<String>): Int
    fun mpv_setproperty_string(handle: Long, name: String, value: String): Int
    fun mpv_getproperty_string(handle: Long, name: String): String?
    
    // Event handling
    fun mpv_wait_event(handle: Long, timeout_us: Long): Long
    fun mpv_event_type(event: Long): Int
    fun mpv_event_data(event: Long): String?
    
    // Video output
    fun mpv_vo_chain_repain(handle: Long)
    
    // Error codes
    fun mpv_error_string(error: Int): String?
}

/**
 * Native JNI bindings for libmpv.
 * This object contains all native method declarations.
 */
object LibmpvJni : LibmpvNative {
    
    init {
        LibmpvNative.companion.init()
    }
    
    override fun mpv_create(): Long = native_mpv_create()
    override fun mpv_destroy(handle: Long) = native_mpv_destroy(handle)
    
    override fun mpv_loadfile(handle: Long, url: String, flags: Int): Int = 
        native_mpv_loadfile(handle, url, flags)
    
    override fun mpv_command(handle: Long, args: Array<String>): Int =
        native_mpv_command(handle, args)
    
    override fun mpv_setproperty_string(handle: Long, name: String, value: String): Int =
        native_mpv_set_property_string(handle, name, value)
    
    override fun mpv_getproperty_string(handle: Long, name: String): String? =
        native_mpv_get_property_string(handle, name)
    
    override fun mpv_wait_event(handle: Long, timeout_us: Long): Long =
        native_mpv_wait_event(handle, timeout_us)
    
    override fun mpv_event_type(event: Long): Int = native_mpv_event_type(event)
    override fun mpv_event_data(event: Long): String? = native_mpv_event_data(event)
    
    override fun mpv_vo_chain_repain(handle: Long) = native_mpv_vo_chain_repain(handle)
    override fun mpv_error_string(error: Int): String? = native_mpv_error_string(error)
    
    // Native method declarations
    private external fun native_mpv_create(): Long
    private external fun native_mpv_destroy(handle: Long)
    private external fun native_mpv_loadfile(handle: Long, url: String, flags: Int): Int
    private external fun native_mpv_command(handle: Long, args: Array<String>): Int
    private external fun native_mpv_set_property_string(handle: Long, name: String, value: String): Int
    private external fun native_mpv_get_property_string(handle: Long, name: String): String?
    private external fun native_mpv_wait_event(handle: Long, timeout_us: Long): Long
    private external fun native_mpv_event_type(event: Long): Int
    private external fun native_mpv_event_data(event: Long): String?
    private external fun native_mpv_vo_chain_repain(handle: Long)
    private external fun native_mpv_error_string(error: Int): String?
}

/**
 * Event types from libmpv.
 */
enum class MpvEventType(val value: Int) {
    NONE = 0,
    START_FILE = 1,
    FILE_LOADED = 2,
    SEEK_START = 3,
    SEEK_END = 4,
    POSITION_UPDATE = 5,
    PLAYBACK_STATE_UPDATE = 6,
    PLAYBACK_RESTART = 7,
    END_FILE = 8,
    EVENT_MANGLER = 9,
    SHUTDOWN = 10,
    LOG_MESSAGE = 11,
    FATAL_ERROR = 12,
    MEDIA_REMOVED = 13,
    PLAYBACK_RESTART = 14,
    UNKNOWN = 99
}

/**
 * Playback state constants.
 */
object MpvPlaybackState {
    const val NONE = -1
    const val PLAYING = 2
    const val PAUSED = 3
    const val BUFFERING = 4
    const val ENDED = 5
    const val STOPPED = 6
}