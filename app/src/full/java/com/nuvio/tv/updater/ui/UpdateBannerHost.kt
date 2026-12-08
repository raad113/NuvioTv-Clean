package com.nuvio.tv.updater.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nuvio.tv.updater.UpdateUiState

@Composable
fun UpdateBannerHost(
    state: UpdateUiState,
    onDismissBanner: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismissUnknownSources: () -> Unit,
    onOpenUnknownSources: () -> Unit,
    onFeedbackShown: () -> Unit,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showReleaseNotes by remember { mutableStateOf(false) }
    val bannerFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(state.update?.tag) {
        showReleaseNotes = false
    }

    LaunchedEffect(state.feedbackMessage) {
        val message = state.feedbackMessage ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        onFeedbackShown()
    }

    DisposableEffect(lifecycleOwner, state.showUnknownSourcesDialog) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && state.showUnknownSourcesDialog) {
                onInstall()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A newer release takes the banner; otherwise it can report the release that was just installed automatically.
    val update = state.update ?: state.installedUpdate
    val showBanner = state.showBanner && update != null

    Column(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = showBanner,
            enter = expandVertically(
                expandFrom = Alignment.Top,
                animationSpec = tween(durationMillis = 300)
            ) + fadeIn(animationSpec = tween(durationMillis = 180)),
            exit = shrinkVertically(
                shrinkTowards = Alignment.Top,
                animationSpec = tween(durationMillis = 240)
            ) + fadeOut(animationSpec = tween(durationMillis = 150))
        ) {
            update?.let {
                UpdateBanner(
                    state = state,
                    update = it,
                    isInstalledUpdate = state.update == null,
                    autoDismissPaused = showReleaseNotes,
                    onDownload = onDownload,
                    onInstall = onInstall,
                    onShowReleaseNotes = { showReleaseNotes = true },
                    onDismiss = onDismissBanner,
                    primaryFocusRequester = bannerFocusRequester
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                // NuvioTv-Clean: Up from the top of any screen goes to the banner's main button. The banner
                // spans the top of the screen, but its buttons sit at the right, so Up from the left side
                // found nothing or went to the side menu, and reaching it took Left or Right first.
                // Runs after the screen's own key handling, and only when Up has nowhere else to go.
                .onKeyEvent { event ->
                    if (!showBanner || event.type != KeyEventType.KeyDown || event.key != Key.DirectionUp) {
                        false
                    } else if (focusManager.moveFocus(FocusDirection.Up)) {
                        true
                    } else {
                        runCatching { bannerFocusRequester.requestFocus() }.isSuccess
                    }
                }
        ) {
            content()
        }
    }

    if (showReleaseNotes && update != null) {
        UpdateReleaseNotesDialog(
            update = update,
            onDismiss = { showReleaseNotes = false }
        )
    }

    if (state.showUnknownSourcesDialog) {
        UpdateUnknownSourcesDialog(
            onOpenSettings = onOpenUnknownSources,
            onDismiss = onDismissUnknownSources
        )
    } else {
        ReshapedMigrationHost(state = state, onDownload = onDownload) // Nuvio RS hook
    }
}
