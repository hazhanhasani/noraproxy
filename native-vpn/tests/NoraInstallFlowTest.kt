package com.v2ray.ang.ui.main

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NoraInstallFlowTest {
    private val session = NoraInstallLease(41, "opaque-test-token", beta = true, startedAtMs = 100)

    @Test fun onlyExactCurrentSessionAndTokenCanPresentConfirmation() {
        assertFalse(session.accepts(42, "opaque-test-token", 101, true))
        assertFalse(session.accepts(41, "changed", 101, true))
        assertFalse(session.accepts(41, null, 101, true))
        assertFalse(session.accepts(41, "opaque-test-token", 101, false))
        assertFalse(session.accepts(41, "opaque-test-token", 99, true))
        assertFalse(session.accepts(41, "opaque-test-token", 100 + NoraInstallLease.MAX_AGE_MS + 1, true))
        assertTrue(session.accepts(41, "opaque-test-token", 101, true))
        assertNull(session.present())
        val ready = session.ready()!!
        assertNull(ready.ready())
        val presented = ready.present()!!
        assertNull(presented.present())
        assertNull(presented.ready())
        assertTrue(presented.accepts(41, "opaque-test-token", 101, true))
    }

    @Test fun stableIsNotSubjectToBetaOptOutButAlreadyPresentedIsNotPending() {
        val stable = session.copy(beta = false)
        assertTrue(stable.accepts(41, "opaque-test-token", 101, false))
        assertEquals(NoraInstallPhase.Awaiting, stable.phase)
        assertEquals(NoraInstallPhase.Presented, stable.ready()!!.present()!!.phase)
    }

    @Test fun resolvesOnlyExactInstallerActionAndOwnedSessionWithoutForeignPayload() {
        val action = NoraInstallerIntentPolicy.CONFIRM_ACTION
        fun policy(request: String? = action, id: Int = 41, packageName: String? = "os.installer",
                   foreign: Boolean = false) =
            NoraInstallerIntentPolicy.canResolve(request, id, 41, packageName, "app.noraproxy", foreign)
        assertTrue(policy())
        assertFalse(policy(request = "android.intent.action.VIEW"))
        assertFalse(policy(id = 9))
        assertFalse(policy(packageName = null))
        assertFalse(policy(packageName = "app.noraproxy"))
        assertFalse(policy(foreign = true))
        assertFalse(NoraInstallerIntentPolicy.canOpen("os.installer", "other", true, true))
        assertFalse(NoraInstallerIntentPolicy.canOpen("os.installer", "os.installer", false, true))
        assertFalse(NoraInstallerIntentPolicy.canOpen("os.installer", "os.installer", true, false))
        assertTrue(NoraInstallerIntentPolicy.canOpen("os.installer", "os.installer", true, true))
    }
}
