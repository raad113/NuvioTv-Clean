package com.nuvio.tv.core.cleanstream

/**
 * NuvioTv-Clean: when to try proving the genuine app again after a failed try
 * (CleanStreamDeviceProof). Pure Kotlin, tested by CleanStreamProofRulesTest.
 *
 * Trouble that passes (no network yet at boot, the server busy or restarting) is tried
 * again in a few minutes; a TV that can't prove it (no secure chip, not
 * Google-certified, unlocked) waits a day, since the answer won't change.
 */
object CleanStreamProofRules {
    const val SOON_MS = 15 * 60 * 1000L
    const val LATER_MS = 24 * 60 * 60 * 1000L

    sealed class Failure {
        /** No answer at all: no network, a timeout, a bad address. */
        object Network : Failure()
        /** The server answered with an error [code] and, for refusals, its reason. */
        data class Server(val code: Int, val reason: String?) : Failure()
        /** The TV's key store could not make an attested key. */
        object Device : Failure()
    }

    fun retryAfterMs(failure: Failure): Long = when (failure) {
        Failure.Network -> SOON_MS
        Failure.Device -> LATER_MS
        is Failure.Server -> when {
            failure.code != 400 -> SOON_MS
            failure.reason == null || failure.reason == "challenge expired" -> SOON_MS
            else -> LATER_MS
        }
    }
}
