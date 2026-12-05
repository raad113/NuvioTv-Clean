package com.nuvio.tv.ui.screens.profile

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.ui.components.TouchDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import com.nuvio.tv.R
import com.nuvio.tv.core.cleanstream.CleanStreamSettings
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sync.ProfileSyncService
import com.nuvio.tv.data.local.ProfileLockStateDataStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * NuvioTv-Clean: a grown-up's check before a children's profile changes what Nuvio Clean
 * skips (the owner's choice, December 2026): the main profile's PIN, on the same round
 * dial as the profile PIN. Only when the main profile has a PIN; otherwise nothing to ask.
 */

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface ParentPinDependencies {
    fun profileManager(): ProfileManager
    fun profileSyncService(): ProfileSyncService
    fun profileLockState(): ProfileLockStateDataStore
}

private fun deps(context: Context): ParentPinDependencies? = try {
    EntryPointAccessors.fromApplication(context.applicationContext, ParentPinDependencies::class.java)
} catch (_: Exception) { null }

/**
 * Whether changing "What to skip" on [profileId] needs the main profile's PIN: a
 * children's (skip by itself) profile other than the main one, while the main profile
 * has a PIN.
 */
suspend fun cleanStreamNeedsParentPin(context: Context, profileId: Int): Boolean {
    if (profileId == 1) return false
    val d = deps(context) ?: return false
    val isChildren = !(if (profileId == CleanStreamSettings.currentProfileId) CleanStreamSettings.current.skipWithButton
        else CleanStreamSettings.defaultSkipWithButton(profileId))
    if (!isChildren) return false
    val pins = withTimeoutOrNull(3_000L) { d.profileLockState().pinEnabled.first() }.orEmpty()
    return pins[1] == true
}

/** The main profile's PIN dial. [onUnlocked] after a right PIN, [onCancel] on Back. */
@Composable
fun CleanStreamParentPinGate(onUnlocked: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val d = remember { deps(context) }
    val main = remember { d?.profileManager()?.profiles?.value?.firstOrNull { it.id == 1 } }
    if (d == null || main == null) {
        onCancel()
        return
    }
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val state = remember { ProfilePinOverlayState.Unlock(main) }
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF07090C))) {
            PinFilmStripBackdrop()
            ProfilePinOverlay(
                state = state,
                isWorking = working,
                errorMessage = error,
                onClearError = { error = null },
                onDismiss = onCancel,
                onSubmit = { pin ->
                    if (working) return@ProfilePinOverlay
                    working = true
                    scope.launch {
                        val result = d.profileSyncService().verifyProfilePin(1, pin)
                        working = false
                        result.onSuccess { verify ->
                            if (verify.unlocked) {
                                error = null
                                onUnlocked()
                            } else {
                                error = if (verify.retryAfterSeconds > 0) context.getString(R.string.profile_pin_locked, verify.retryAfterSeconds)
                                else context.getString(R.string.profile_pin_invalid)
                            }
                        }.onFailure {
                            error = context.getString(R.string.profile_pin_verify_error)
                        }
                    }
                },
            )
        }
    }
}
