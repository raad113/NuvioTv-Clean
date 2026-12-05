package com.nuvio.tv.core.cleanstream

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * NuvioTv-Clean: "Open it now" after a profile was created in Settings > Profiles shows
 * the profile picker (MainActivity listens and runs its own "switch profile"). Before,
 * the TV stayed in the old profile, so the owner took its Continue Watching and Library
 * for the new profile's (December 2026).
 */
object CleanStreamProfileSwitch {
    private val _requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val requests: SharedFlow<Unit> = _requests

    fun request() {
        _requests.tryEmit(Unit)
    }
}
