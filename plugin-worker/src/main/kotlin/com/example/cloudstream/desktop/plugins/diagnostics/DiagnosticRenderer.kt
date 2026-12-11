package com.example.cloudstream.desktop.plugins.diagnostics

import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import java.util.regex.Pattern

object DiagnosticRenderer {

    private val json = Json { prettyPrint = true }

    // Redaction patterns - order matters, more specific first
    // Using raw strings ("""...""") to avoid backslash escaping issues
    private val redactionPatterns = listOf(
        // Signed URLs with query params containing tokens/sigs
        Pattern.compile("""(https?://[^\s]*[?&](token|key|sig|signature|auth|secret|password|api[_-]?key|access[_-]?token)[^\s]*)""", Pattern.CASE_INSENSITIVE),
        // Cookies
        Pattern.compile("""(cookie|set-cookie)\s*[:=]\s*[^\s;]+""", Pattern.CASE_INSENSITIVE),
        // Authorization headers - match entire value including bearer tokens
        Pattern.compile("""authorization\s*[:=]\s*[^\r\n]*""", Pattern.CASE_INSENSITIVE),
        // Bearer tokens (standalone, not in Authorization header)
        Pattern.compile("""bearer\s+[A-Za-z0-9\-_=]+""", Pattern.CASE_INSENSITIVE),
        // JWT tokens
        Pattern.compile("""eyJ[A-Za-z0-9\-_=]+\.[A-Za-z0-9\-_=]+\.[A-Za-z0-9\-_=]+"""),
        // Generic tokens in URLs
        Pattern.compile("""(https?://[^\s]*[?&]([^=]+)=(eyJ|ya29|[A-Za-z0-9\-_]{20,})[^\s]*)""", Pattern.CASE_INSENSITIVE),
        // Private IPs
        Pattern.compile("""\b(10\.\d{1,3}\.\d{1,3}\.\d{1,3}|172\.(1[6-9]|2\d|3[0-1])\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3})\b"""),
        // AWS/GCP/Azure specific patterns
        Pattern.compile("""(AKIA|ASIA|AIDA)[A-Z0-9]{16}"""),
        Pattern.compile("""GOOGLE_APPLICATION_CREDENTIALS\s*=\s*[^\s]+"""),
    )

    fun redact(text: String): String {
        var result = text
        for (pattern in redactionPatterns) {
            result = pattern.matcher(result).replaceAll { m ->
                val matched = m.group()
                // Show first 4 and last 4 chars for context, redact middle
                if (matched.length > 12) {
                    "${matched.substring(0, 4)}***REDACTED***${matched.substring(matched.length - 4)}"
                } else {
                    "***REDACTED***"
                }
            }
        }
        return result
    }

    fun renderHuman(diagnostics: CompatibilityDiagnostics): String {
        val sb = StringBuilder()
        val statusIcon = when (diagnostics.overallStatus) {
            CapabilityStatus.PASS -> "✅"
            CapabilityStatus.PARTIAL -> "⚠️"
            CapabilityStatus.BLOCKED_ANDROID -> "🔒"
            CapabilityStatus.BLOCKED_ENVIRONMENT -> "🚫"
            CapabilityStatus.FAIL -> "❌"
            CapabilityStatus.INCONCLUSIVE -> "❓"
            CapabilityStatus.NOT_TESTED -> "⏸️"
        }

        sb.append("$statusIcon ${diagnostics.provider} v${diagnostics.version} — ${diagnostics.overallStatus.name}\n")
        sb.append("   Repo: ${diagnostics.repo}\n")
        sb.append("   Artifact: ${diagnostics.artifactSha256.substring(0, 16)}... (${diagnostics.artifactSize} bytes)\n")
        sb.append("   Preflight: ${diagnostics.preflightStatus}")
        if (diagnostics.preflightReasons.isNotEmpty()) {
            sb.append(" (reasons: ${diagnostics.preflightReasons.joinToString(", ")})")
        }
        sb.append("\n")

        for (cap in diagnostics.capabilities) {
            val capIcon = when (cap.status) {
                CapabilityStatus.PASS -> "  ✓"
                CapabilityStatus.FAIL -> "  ✗"
                CapabilityStatus.BLOCKED_ANDROID -> "  🔒"
                CapabilityStatus.BLOCKED_ENVIRONMENT -> "  🚫"
                CapabilityStatus.PARTIAL -> "  ⚠"
                CapabilityStatus.INCONCLUSIVE -> "  ?"
                CapabilityStatus.NOT_TESTED -> "  -"
            }
            sb.append("$capIcon ${cap.capability}: ${cap.status.name}")
            if (cap.errorMessage != null) {
                sb.append(" — ${redact(cap.errorMessage)}")
            }
            sb.append("\n")
        }

        if (diagnostics.androidRefs.isNotEmpty()) {
            sb.append("   Android refs: ${diagnostics.androidRefs.take(5).joinToString(", ")}${if (diagnostics.androidRefs.size > 5) " ... (+${diagnostics.androidRefs.size - 5} more)" else ""}\n")
        }
        if (diagnostics.nativeRefs.isNotEmpty()) {
            sb.append("   Native refs: ${diagnostics.nativeRefs.take(5).joinToString(", ")}${if (diagnostics.nativeRefs.size > 5) " ... (+${diagnostics.nativeRefs.size - 5} more)" else ""}\n")
        }
        if (diagnostics.dynamicRefs.isNotEmpty()) {
            sb.append("   Dynamic refs: ${diagnostics.dynamicRefs.take(5).joinToString(", ")}${if (diagnostics.dynamicRefs.size > 5) " ... (+${diagnostics.dynamicRefs.size - 5} more)" else ""}\n")
        }

        sb.append("   Evidence: ${redact(diagnostics.evidence)}\n")
        sb.append("   Command: ${redact(diagnostics.command)}\n")
        sb.append("   Reproduced: ${diagnostics.reproduced}\n")
        return sb.toString()
    }

    fun renderJson(diagnostics: CompatibilityDiagnostics): String {
        // Create a copy with redacted evidence
        val redactedDiagnostics = diagnostics.copy(
            evidence = redact(diagnostics.evidence),
            capabilities = diagnostics.capabilities.map { it.copy(
                evidence = it.evidence?.let { redact(it) },
                errorMessage = it.errorMessage?.let { redact(it) },
            ) },
            command = redact(diagnostics.command),
        )
        return json.encodeToString(redactedDiagnostics)
    }

    fun renderJsonUnsafe(diagnostics: CompatibilityDiagnostics): String {
        // For internal/debug use only - no redaction
        return json.encodeToString(diagnostics)
    }
}