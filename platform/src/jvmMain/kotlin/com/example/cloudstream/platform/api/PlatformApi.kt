// CloudStream Desktop - Platform API Layer
// Layer 2: High-level platform abstraction (above adapters)
// 
// This module provides clean, testable interfaces for platform-specific functionality
// that the shared/domain layer can depend on.

package com.example.cloudstream.platform.api

import com.example.cloudstream.platform.filesystem.FileInfo
import com.example.cloudstream.platform.filesystem.FileSystemAdapter
import com.example.cloudstream.platform.filesystem.JavaFileAdapter
import com.example.cloudstream.platform.notifications.NotificationAdapter
import com.example.cloudstream.platform.notifications.NotificationAdapterFactory
import com.example.cloudstream.platform.playback.MediaPlayer
import com.example.cloudstream.platform.playback.MediaPlayerFactory

/**
 * Main platform API entry point.
 * Provides access to all platform-specific functionality.
 */
class PlatformApi(
    val fileSystem: FileSystemAdapter = JavaFileAdapter(),
    val notifications: NotificationAdapter = NotificationAdapterFactory.create(),
    val mediaPlayer: MediaPlayer = MediaPlayerFactory.createForUrl("")
) {
    
    companion object {
        @Volatile
        private var INSTANCE: PlatformApi? = null
        
        fun getInstance(): PlatformApi {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: PlatformApi().also { INSTANCE = it }
            }
        }
    }
}

/**
 * Notification service facade.
 */
interface NotificationService {
    fun show(title: String, message: String)
    fun showWithAction(title: String, message: String, actionUrl: String)
    fun clearAll()
}

/**
 * File service facade.
 */
interface FileService {
    fun exists(path: String): Boolean
    fun readBytes(path: String): ByteArray?
    fun writeBytes(path: String, bytes: ByteArray): Boolean
    fun listFiles(path: String): List<FileInfo>
}

/**
 * Media service facade.
 */
interface MediaService {
    fun createPlayer(): MediaPlayer
    fun isSupportedFormat(url: String): Boolean
}
