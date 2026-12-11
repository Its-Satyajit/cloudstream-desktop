// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class DiagnosticRedactorTest {

    @Test
    fun `redacts authorization header`() {
        val input = "Authorization: Bearer abc123def456"
        val output = DiagnosticRedactor.redact(input)
        assertTrue(output.contains("[REDACTED]"))
        assertTrue(output.contains("Authorization: Bearer"))
        assertFalse(output.contains("abc123def456"))
    }

    @Test
    fun `redacts basic auth header`() {
        val input = "Authorization: Basic dXNlcjpwYXNz"
        val output = DiagnosticRedactor.redact(input)
        assertTrue(output.contains("[REDACTED]"))
        assertFalse(output.contains("dXNlcjpwYXNz"))
    }

    @Test
    fun `redacts cookie header`() {
        val input = "Cookie: session=abc123; theme=dark"
        val output = DiagnosticRedactor.redact(input)
        assertTrue(output.contains("[REDACTED]"))
        assertFalse(output.contains("abc123"))
    }

    @Test
    fun `redacts set-cookie header`() {
        val input = "Set-Cookie: session=abc123; Path=/; HttpOnly"
        val output = DiagnosticRedactor.redact(input)
        assertTrue(output.contains("[REDACTED]"))
        assertFalse(output.contains("abc123"))
    }

    @Test
    fun `redacts URL with embedded credentials`() {
        val input = "https://user:secret@example.com/path"
        val output = DiagnosticRedactor.redact(input)
        assertTrue(output.contains("[REDACTED]"))
        assertFalse(output.contains("user:secret"))
        assertTrue(output.contains("https://[REDACTED]@example.com/path"))
    }

    @Test
    fun `redacts query parameter signature`() {
        val input = "https://api.example.com/data?Signature=abc123&other=value"
        val output = DiagnosticRedactor.redact(input)
        assertTrue(output.contains("Signature=[REDACTED]"))
        assertFalse(output.contains("Signature=abc123"))
        assertTrue(output.contains("other=value"))
    }

    @Test
    fun `redacts multiple signed query parameters`() {
        val input = "https://api.example.com/data?token=abc123&key=secret&normal=value"
        val output = DiagnosticRedactor.redact(input)
        assertTrue(output.contains("token=[REDACTED]"))
        assertTrue(output.contains("key=[REDACTED]"))
        assertTrue(output.contains("normal=value"))
    }

    @Test
    fun `redacts query parameter with fragment`() {
        val input = "https://api.example.com/data?access_token=secret#section"
        val output = DiagnosticRedactor.redact(input)
        assertTrue(output.contains("access_token=[REDACTED]"))
        assertTrue(output.contains("#section"))
    }

    @Test
    fun `redacts generic secret patterns`() {
        val input = "password=secret123, api_key=abc456, access_key=xyz789"
        val output = DiagnosticRedactor.redact(input)
        assertTrue(output.contains("password=[REDACTED]"))
        assertTrue(output.contains("api_key=[REDACTED]"))
        assertTrue(output.contains("access_key=[REDACTED]"))
        assertFalse(output.contains("secret123"))
        assertFalse(output.contains("abc456"))
        assertFalse(output.contains("xyz789"))
    }

    @Test
    fun `handles null and empty input`() {
        assertEquals("", DiagnosticRedactor.redact(null))
        assertEquals("", DiagnosticRedactor.redact(""))
        assertEquals("", DiagnosticRedactor.redact("   "))
    }

    @Test
    fun `redacts case-insensitive query keys`() {
        val input = "https://api.example.com/data?SIGNATURE=abc&Signature=def&signature=ghi"
        val output = DiagnosticRedactor.redact(input)
        assertTrue(output.contains("SIGNATURE=[REDACTED]"))
        assertTrue(output.contains("Signature=[REDACTED]"))
        assertTrue(output.contains("signature=[REDACTED]"))
    }

    @Test
    fun `preserves non-credential query parameters`() {
        val input = "https://api.example.com/data?page=1&limit=10&sort=name"
        val output = DiagnosticRedactor.redact(input)
        assertEquals(input, output)
    }

    @Test
    fun `redacts in complex log line`() {
        val input = """2024-01-15 10:30:45 INFO [HttpClient] GET https://api.example.com/videos?token=secret123&page=1 Authorization: Bearer abcdef"""
        val output = DiagnosticRedactor.redact(input)
        assertTrue(output.contains("token=[REDACTED]"))
        assertTrue(output.contains("page=1"))
        assertTrue(output.contains("Authorization: Bearer [REDACTED]"))
        assertFalse(output.contains("secret123"))
        assertFalse(output.contains("abcdef"))
    }

    @Test
    fun `idempotent redaction`() {
        val input = "Authorization: Bearer token123"
        val once = DiagnosticRedactor.redact(input)
        val twice = DiagnosticRedactor.redact(once)
        assertEquals(once, twice)
    }

    @Test
    fun `idempotent redaction of signed query urls`() {
        // Regression: the generic secret pass used to re-match the redaction placeholder
        // and append a stray bracket to the already-redacted value.
        val input = "fetch https://cdn.example.com/v.mp4?token=abc123&sig=def456&quality=hd"
        val once = DiagnosticRedactor.redact(input)
        val twice = DiagnosticRedactor.redact(once)
        assertEquals("fetch https://cdn.example.com/v.mp4?token=[REDACTED]&sig=[REDACTED]&quality=hd", once)
        assertEquals(once, twice)
        assertFalse(once.contains("]]"))
        assertFalse(once.contains("abc123"))
        assertFalse(once.contains("def456"))
    }

    @Test
    fun `redactQueryParameters only`() {
        val input = "https://api.example.com/data?token=secret&page=1"
        val output = DiagnosticRedactor.redactQueryParameters(input)
        assertTrue(output.contains("token=[REDACTED]"))
        assertTrue(output.contains("page=1"))
    }

    @Test
    fun `redactQueryParameters without query`() {
        val input = "https://api.example.com/data"
        val output = DiagnosticRedactor.redactQueryParameters(input)
        assertEquals(input, output)
    }

    @Test
    fun `redactQueryParameters with fragment`() {
        val input = "https://api.example.com/data?token=secret#fragment"
        val output = DiagnosticRedactor.redactQueryParameters(input)
        assertTrue(output.contains("token=[REDACTED]"))
        assertTrue(output.contains("#fragment"))
    }
}