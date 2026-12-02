package com.nuvio.tv.core.cleanstream

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * NuvioTv-Clean: asks Home to load its rows again after an editor's choice changed
 * them ("still marking", "finished marking", "not for children"...), so the change
 * shows without closing the app.
 */
object CleanStreamRowsRefresh {
    private val _requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val requests: SharedFlow<Unit> = _requests.asSharedFlow()

    fun request() {
        _requests.tryEmit(Unit)
    }
}
