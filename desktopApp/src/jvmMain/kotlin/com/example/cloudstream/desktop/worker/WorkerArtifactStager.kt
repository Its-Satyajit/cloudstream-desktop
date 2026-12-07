package com.example.cloudstream.desktop.worker

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

data class StagedArtifact(
    val originalPath: Path,
    val stagedPath: Path,
    val sha256: String,
    val sizeBytes: Long,
    val stagingRoot: Path,
)

object WorkerArtifactStager {
    private const val MAX_BYTES: Long = 32L * 1024L * 1024L

    fun stageJar(source: File, stagingRoot: File): StagedArtifact {
        val root = stagingRoot.canonicalFile.toPath().toAbsolutePath().normalize()
        Files.createDirectories(root)
        require(Files.isDirectory(root)) { "Staging root is not a directory: $root" }

        val src = source.toPath().toAbsolutePath().normalize()
        require(Files.exists(src)) { "Artifact does not exist: $src" }
        require(Files.isRegularFile(src)) { "Artifact is not a regular file: $src" }
        require(!Files.isSymbolicLink(src)) { "Symlinked artifact is not allowed: $src" }

        val canonical = source.canonicalFile.toPath().toAbsolutePath().normalize()
        // Reject if canonicalization escapes a user-expected path in a weird way? The root check is on staging destination;
        // for source we require regular file + no symlink. Also enforce extension and size.
        val ext = (src.fileName?.toString() ?: "").substringAfterLast('.', "").lowercase()
        require(ext == "jar") { "Only .jar fixture artifacts are allowed" }

        val size = Files.size(canonical)
        require(size > 0 && size <= MAX_BYTES) { "Artifact size out of bounds: $size" }

        val sha256 = sha256Hex(canonical.toFile())
        val stagedName = "fixture-${sha256.take(12)}.jar"
        val stagedPath = root.resolve(stagedName).toAbsolutePath().normalize()

        // Ensure staged path is inside root (no escape).
        require(stagedPath.startsWith(root)) { "Staged path escapes staging root" }
        require(!Files.exists(stagedPath) || Files.isRegularFile(stagedPath)) { "Staged target is not a regular file" }

        Files.copy(canonical, stagedPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        val stagedCanonical = stagedPath.toFile().canonicalFile.toPath().toAbsolutePath().normalize()
        require(stagedCanonical.startsWith(root)) { "Staged canonical path escapes staging root" }
        require(Files.isRegularFile(stagedCanonical)) { "Staged artifact is not a regular file" }
        require(!Files.isSymbolicLink(stagedCanonical)) { "Staged artifact is a symlink" }

        val stagedSha = sha256Hex(stagedCanonical.toFile())
        require(stagedSha == sha256) { "Staged artifact hash mismatch" }

        return StagedArtifact(
            originalPath = src,
            stagedPath = stagedCanonical,
            sha256 = stagedSha,
            sizeBytes = Files.size(stagedCanonical),
            stagingRoot = root,
        )
    }

    fun cleanup(stagingRoot: File) {
        val root = runCatching { stagingRoot.canonicalFile.toPath() }.getOrNull() ?: return
        if (Files.exists(root)) {
            root.toFile().deleteRecursively()
        }
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
