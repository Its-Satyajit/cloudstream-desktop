// CloudStream Desktop - Platform File System Adapter
// Layer 3: Platform adapters for Linux/Windows

package com.example.cloudstream.platform.filesystem

import kotlinx.serialization.Serializable

/**
 * File system abstraction for cross-platform compatibility
 * 
 * Based on upstream UniFile library design but adapted for desktop
 */
interface FileSystemAdapter {
    
    /**
     * Check if a file exists at the given path
     */
    fun exists(path: String): Boolean
    
    /**
     * Read file contents as bytes
     */
    fun readBytes(path: String): ByteArray?
    
    /**
     * Write file contents
     */
    fun writeBytes(path: String, bytes: ByteArray): Boolean
    
    /**
     * Delete a file
     */
    fun delete(path: String): Boolean
    
    /**
     * List files in a directory
     */
    fun listFiles(path: String): List<FileInfo>
    
    /**
     * Create directory
     */
    fun createDirectory(path: String): Boolean
    
    /**
     * Copy file from source to destination
     */
    fun copy(source: String, destination: String): Boolean
    
    /**
     * Get file size
     */
    fun getFileSize(path: String): Long
}

/**
 * File information structure
 */
@Serializable
data class FileInfo(
    val name: String,
    val path: String,
    val size: Long,
    val isDirectory: Boolean,
    val lastModified: Long
)

/**
 * Platform-specific implementation using java.io.File
 */
class JavaFileAdapter : FileSystemAdapter {
    override fun exists(path: String): Boolean {
        return java.io.File(path).exists()
    }
    
    override fun readBytes(path: String): ByteArray? {
        return try {
            java.io.File(path).readBytes()
        } catch (e: Exception) {
            null
        }
    }
    
    override fun writeBytes(path: String, bytes: ByteArray): Boolean {
        return try {
            java.io.File(path).writeBytes(bytes)
            true
        } catch (e: Exception) {
            false
        }
    }
    
    override fun delete(path: String): Boolean {
        return try {
            java.io.File(path).delete()
        } catch (e: Exception) {
            false
        }
    }
    
    override fun listFiles(path: String): List<FileInfo> {
        return try {
            java.io.File(path).listFiles()?.map { file ->
                FileInfo(
                    name = file.name,
                    path = file.absolutePath,
                    size = file.length(),
                    isDirectory = file.isDirectory,
                    lastModified = file.lastModified()
                )
            } ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }
    
    override fun createDirectory(path: String): Boolean {
        return try {
            java.io.File(path).mkdirs()
        } catch (e: Exception) {
            false
        }
    }
    
    override fun copy(source: String, destination: String): Boolean {
        return try {
            java.nio.file.Files.copy(
                java.nio.file.Paths.get(source),
                java.nio.file.Paths.get(destination),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
            true
        } catch (e: Exception) {
            false
        }
    }
    
    override fun getFileSize(path: String): Long {
        return try {
            java.io.File(path).length()
        } catch (e: Exception) {
            0L
        }
    }
}

/**
 * Default file system adapter instance
 */
object DefaultFileSystem {
    val instance: FileSystemAdapter = JavaFileAdapter()
}