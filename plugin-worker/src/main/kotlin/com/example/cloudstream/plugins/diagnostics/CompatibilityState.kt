// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

/**
 * Represents the outcome of a compatibility test.
 * 
 * States indicate what can be concluded about a provider's compatibility:
 * - PASS: The tested capability demonstrably works
 * - PARTIAL: Some capabilities work, others demonstrably do not
 * - FAIL: A reproducible provider/integration failure demonstrated under valid test
 * - BLOCKED_ENV: Environment constraints (network, proxy, missing tooling) prevent valid test
 * - BLOCKED_ANDROID: Required Android-specific APIs/runtime semantics unavailable
 * - NOT_TESTED: No sufficient evidence exists
 * - INCONCLUSIVE: Evidence exists but doesn't clearly establish capability status
 */
enum class CompatibilityState {
    /** The capability works as demonstrated by evidence */
    PASS,
    
    /** Some capabilities work, others fail demonstrably */
    PARTIAL,
    
    /** Reproducible failure under valid test environment */
    FAIL,
    
    /** Environment constraints prevent meaningful test:
     * - Network unavailable or proxy-only network required
     * - External service unavailable ( CAPTCHAs, rate limits, geo-blocks )
     * - Missing tooling (no mpv, missing dependencies)
     * - System resource limits exceeded
     */
    BLOCKED_ENV,
    
    /** Required Android-specific runtime unavailable:
     * - WebView with specific Android configuration
     * - Android DRM/Hardware video path
     * - Android context-based APIs
     */
    BLOCKED_ANDROID,
    
    /** No test executed or insufficient evidence collected */
    NOT_TESTED,
    
    /** Test executed but results don't clearly establish compatibility:
     * - Network returned 0 results but could be query/instance issue
     * - Ambiguous error messages
     * - Mixed signals from different test runs
     */
    INCONCLUSIVE;
    
    /** Returns true if this state represents successful compatibility */
    val isSuccess: Boolean get() = this == PASS || this == PARTIAL
    
    /** Returns true if this state indicates a definitive failure */
    val isDefinitiveFailure: Boolean get() = this == FAIL
    
    /** Returns true if this state indicates environment blocked testing */
    val isEnvironmentBlocked: Boolean get() = this == BLOCKED_ENV || this == BLOCKED_ANDROID
}