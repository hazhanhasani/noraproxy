package com.v2ray.ang.ui.main

internal enum class NoraInstallPhase { Awaiting, Ready, Presented }

/** In-memory authority for one installer callback: never restore its token or Intent from disk. */
internal data class NoraInstallLease(
    val sessionId: Int, val token: String, val beta: Boolean, val startedAtMs: Long,
    val phase: NoraInstallPhase = NoraInstallPhase.Awaiting
) {
    fun accepts(id: Int, supplied: String?, now: Long, betaEnabled: Boolean) =
        id == sessionId && id >= 0 && supplied != null && supplied == token &&
            now >= startedAtMs && now - startedAtMs <= MAX_AGE_MS &&
            (!beta || betaEnabled)

    fun ready(): NoraInstallLease? = if (phase == NoraInstallPhase.Awaiting) copy(phase = NoraInstallPhase.Ready) else null
    fun present(): NoraInstallLease? = if (phase == NoraInstallPhase.Ready) copy(phase = NoraInstallPhase.Presented) else null

    override fun toString() = "NoraInstallLease(redacted)"

    companion object { const val MAX_AGE_MS = 15 * 60 * 1000L }
}

internal object NoraInstallerIntentPolicy {
    const val CONFIRM_ACTION = "android.content.pm.action.CONFIRM_INSTALL"

    fun canResolve(action: String?, sessionId: Int, expectedSession: Int, targetPackage: String?,
                   appPackage: String, hasUntrustedPayload: Boolean) =
        action == CONFIRM_ACTION && sessionId >= 0 && sessionId == expectedSession &&
            !targetPackage.isNullOrBlank() && targetPackage != appPackage && !hasUntrustedPayload

    fun canOpen(requestedPackage: String, resolvedPackage: String, exported: Boolean, trustedSystem: Boolean) =
        requestedPackage == resolvedPackage && exported && trustedSystem
}
