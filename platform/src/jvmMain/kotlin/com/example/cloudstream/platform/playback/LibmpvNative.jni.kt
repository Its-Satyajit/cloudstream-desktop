package com.example.cloudstream.platform.playback.jni

/**
 * Native JNI bindings for libmpv.
 *
 * Required system dependencies:
 * - Linux: libmpv-dev (apt install libmpv-dev)
 * - Windows: mpv.dll (bundled or system)
 * - macOS: mpv (brew install mpv)
 */
object LibmpvJni {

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

    // Core initialization
    fun mpv_create(): Long = native_mpv_create()
    fun mpv_destroy(handle: Long) = native_mpv_destroy(handle)

    // Media loading
    fun mpv_loadfile(handle: Long, url: String, flags: Int): Int =
        native_mpv_loadfile(handle, url, flags)

    // Playback control
    fun mpv_command(handle: Long, args: Array<String>): Int =
        native_mpv_command(handle, args)

    fun mpv_setproperty_string(handle: Long, name: String, value: String): Int =
        native_mpv_set_property_string(handle, name, value)

    fun mpv_get_property_string(handle: Long, name: String): String? =
        native_mpv_get_property_string(handle, name)

    // Event handling
    fun mpv_wait_event(handle: Long, timeout_us: Long): Long =
        native_mpv_wait_event(handle, timeout_us)

    fun mpv_event_type(event: Long): Int = native_mpv_event_type(event)
    fun mpv_event_data(event: Long): String? = native_mpv_event_data(event)

    // Video output
    fun mpv_vo_chain_repain(handle: Long) = native_mpv_vo_chain_repain(handle)

    // Error codes
    fun mpv_error_string(error: Int): String? = native_mpv_error_string(error)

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
    NONE(0),
    START_FILE(1),
    FILE_LOADED(2),
    SEEK_START(3),
    SEEK_END(4),
    POSITION_UPDATE(5),
    PLAYBACK_STATE_UPDATE(6),
    PLAYBACK_RESTART(7),
    END_FILE(8),
    EVENT_MANGLER(9),
    SHUTDOWN(10),
    LOG_MESSAGE(11),
    FATAL_ERROR(12),
    MEDIA_REMOVED(13),
    UNKNOWN(99);

    companion object {
        fun fromValue(value: Int): MpvEventType = entries.firstOrNull { it.value == value } ?: UNKNOWN
    }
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
