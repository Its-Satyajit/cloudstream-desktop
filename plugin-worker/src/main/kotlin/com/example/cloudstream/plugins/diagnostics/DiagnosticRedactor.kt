// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

/**
 * Centralized credential redaction. Applied before any diagnostic message is
 * persisted, exported, or displayed.
 *
 * Covers: Authorization headers, cookies, bearer/session tokens, passwords,
 * signed URL query parameters, API keys.
 */
object DiagnosticRedactor {
    const val REDACTED = "[REDACTED]"

    // Query parameters that indicate a signed or credential-bearing URL.
    private val SIGNED_QUERY_KEYS = listOf(
        "Signature", "signature", "sig", "token", "access_token", "AuthToken",
        "auth", "key", "api_key", "apikey", "Secret", "secret", "password",
        "Password", "passwd", "session", "jsessionid", "aspsessionid",
        "Expires", "expires", "Policy", "policy", "AWSAccessKeyId",
        "X-Goog-Signature", "X-Goog-Credential", "X-Amz-Signature",
        "X-Amz-Credential", "X-Amz-Security-Token", "hd"
    )

    // Scheme-qualified form: `Authorization: Bearer <credential>`. The scheme word is
    // mandatory so it can never be mistaken for the credential itself.
    private val AUTH_HEADER_REGEX =
        Regex("""(?i)\b(authorization\s*:\s*)(basic|bearer|digest|token)(\s+)([A-Za-z0-9\-._~+/=]{4,})""")

    // Bare form: `Authorization: <credential>` with no scheme word.
    private val AUTH_HEADER_BARE_REGEX =
        Regex("""(?i)\b(authorization\s*:\s*)(?!(?:basic|bearer|digest|token)\b)([A-Za-z0-9\-._~+/=]{4,})""")

    private val COOKIE_REGEX =
        Regex("""(?i)\b(cookie|set-cookie)\s*:\s*[^\r\n]+""")

    private val URL_CREDENTIAL_REGEX =
        Regex("""[A-Za-z][A-Za-z0-9+.\-]*://[^/\s:@]*:[^/\s:@]+@""")

    // The lookahead keeps redaction idempotent: an already-redacted placeholder is not a value.
    private val GENERIC_SECRET_REGEX =
        Regex("""(?i)\b(password|passwd|secret|token|api[_-]?key|access[_-]?key|private[_-]?key|credential)s?\s*[:=]\s*(?!\[REDACTED\])[^\s,;&]+\b""")

    // Provider static credentials (AWS-style access key ids).
    private val ACCESS_KEY_ID_REGEX = Regex("""\b(AKIA|ASIA|AIDA)[A-Z0-9]{16}\b""")

    // Internal network addresses: a diagnostic must not reveal host LAN topology.
    private val PRIVATE_IP_REGEX = Regex(
        """\b(10\.\d{1,3}\.\d{1,3}\.\d{1,3}|172\.(1[6-9]|2\d|3[0-1])\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3})\b"""
    )

    /** Redact credential-looking text. Idempotent. */
    fun redact(input: String?): String {
        if (input.isNullOrBlank()) return ""
        var out = input
        out = AUTH_HEADER_REGEX.replace(out) { m ->
            m.groupValues[1] + m.groupValues[2] + m.groupValues[3] + REDACTED
        }
        out = AUTH_HEADER_BARE_REGEX.replace(out) { m -> m.groupValues[1] + REDACTED }
        out = COOKIE_REGEX.replace(out) { m -> m.groupValues[1] + ": " + REDACTED }
        out = URL_CREDENTIAL_REGEX.replace(out) { m -> m.value.substringBefore("://") + "://" + REDACTED + "@" }
        out = redactQueryParameters(out)
        out = ACCESS_KEY_ID_REGEX.replace(out) { REDACTED }
        out = PRIVATE_IP_REGEX.replace(out) { REDACTED }
        out = GENERIC_SECRET_REGEX.replace(out) { m ->
            val valStr = m.value
            val idx = valStr.lastIndexOf('=')
            val prefix = if (idx >= 0) valStr.substring(0, idx + 1) else valStr.substringBeforeLast(":") + ": "
            prefix + REDACTED
        }
        return out
    }

    /** Redact values of credential-bearing query parameters in URLs. */
    fun redactQueryParameters(input: String): String {
        if (!input.contains('?')) return input
        val qIndex = input.indexOf('?')
        val baseUrl = input.substring(0, qIndex)
        val rest = input.substring(qIndex + 1)
        val queryPart: String
        val fragmentPart: String
        if (rest.contains('#')) {
            queryPart = rest.substringBefore('#')
            fragmentPart = "#" + rest.substringAfter('#')
        } else {
            queryPart = rest
            fragmentPart = ""
        }

        val redactedQuery = queryPart.split('&').joinToString("&") { pair ->
            val keyPart = pair.substringBefore('=')
            if (SIGNED_QUERY_KEYS.any { it.equals(keyPart, ignoreCase = true) }) {
                keyPart + "=" + REDACTED
            } else {
                pair
            }
        }
        return baseUrl + "?" + redactedQuery + fragmentPart
    }
}