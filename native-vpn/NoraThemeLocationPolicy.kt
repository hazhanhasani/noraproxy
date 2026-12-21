package com.v2ray.ang.ui.main

import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.floor
import kotlin.math.max

internal object NoraThemeLocationPolicy {
    const val PROVIDER_TIMEOUT_MS = 8_000L
    const val REVIEW_FIX_MS = 5_000L

    suspend fun sample(
        resumed: () -> Boolean,
        allowed: () -> Boolean,
        elapsedMs: () -> Long,
        timeoutMs: Long = PROVIDER_TIMEOUT_MS,
        acquire: suspend () -> NoraThemeForegroundFix?
    ): NoraThemeForegroundFix? {
        if (!resumed() || !allowed()) return null
        val candidate = try {
            withTimeoutOrNull(timeoutMs) { acquire() }
        } catch (_: SecurityException) {
            null // Permission may be revoked between the permission check and provider call.
        } catch (_: IllegalArgumentException) {
            null // A network provider may not exist on some devices.
        }
        if (!resumed() || !allowed() || !NoraThemeGeography.isUsable(candidate, elapsedMs())) return null
        candidate ?: return null
        // Discard provider-level precision before returning an in-memory fix. Enlarge
        // uncertainty for both axes so rounding cannot increase geographic confidence.
        fun coarse(value: Double) = floor(value * 100 + 0.5) / 100
        return NoraThemeForegroundFix(
            coarse(candidate.latitude), coarse(candidate.longitude),
            max(1_000.0, candidate.accuracyMeters + 800.0), candidate.observedAtElapsedMs
        ).takeIf { NoraThemeGeography.isUsable(it, elapsedMs()) }
    }
}
