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
}
