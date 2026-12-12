package com.nuvio.tv.core.cleanstream

import org.junit.Assert.assertEquals
import org.junit.Test

class CleanStreamProofRulesTest {
    private val minutes = CleanStreamProofRules.SOON_MS
    private val day = CleanStreamProofRules.LATER_MS

    @Test fun noNetworkTriesAgainSoon() {
        assertEquals(minutes, CleanStreamProofRules.retryAfterMs(CleanStreamProofRules.Failure.Network))
    }

    @Test fun serverTroubleTriesAgainSoon() {
        assertEquals(minutes, CleanStreamProofRules.retryAfterMs(CleanStreamProofRules.Failure.Server(503, null)))
        assertEquals(minutes, CleanStreamProofRules.retryAfterMs(CleanStreamProofRules.Failure.Server(429, null)))
        // The server restarted between the challenge and the answer
        assertEquals(minutes, CleanStreamProofRules.retryAfterMs(CleanStreamProofRules.Failure.Server(400, "challenge expired")))
    }

    @Test fun aTvThatCannotProveItWaitsADay() {
        assertEquals(day, CleanStreamProofRules.retryAfterMs(CleanStreamProofRules.Failure.Server(400, "software_only")))
        assertEquals(day, CleanStreamProofRules.retryAfterMs(CleanStreamProofRules.Failure.Server(400, "untrusted_root")))
        assertEquals(day, CleanStreamProofRules.retryAfterMs(CleanStreamProofRules.Failure.Device))
    }

    @Test fun aRefusedPassIsRenewedAtOnceButNotOverAndOver() {
        val now = 1_000_000_000L
        // The pass the TV has now is the one the server refused, never renewed before
        assertEquals(true, CleanStreamProofRules.renewNow("abc", "abc", 0L, now))
        // Renewed 10 minutes ago and refused again: wait (the TV's id may not match)
        assertEquals(false, CleanStreamProofRules.renewNow("abc", "abc", now - 10 * 60 * 1000L, now))
        assertEquals(true, CleanStreamProofRules.renewNow("abc", "abc", now - minutes, now))
        // A late answer to a request sent with the old pass: the new one stays
        assertEquals(false, CleanStreamProofRules.renewNow("old", "new", 0L, now))
        // No pass sent: nothing to renew
        assertEquals(false, CleanStreamProofRules.renewNow("", "", 0L, now))
    }
}
