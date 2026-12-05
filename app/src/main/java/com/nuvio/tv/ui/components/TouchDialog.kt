package com.nuvio.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.nuvio.tv.core.cleanstream.CleanStreamTouchTaps

/**
 * NuvioTv-Clean: Compose's Dialog, with taps working on phones (CleanStreamTouchTaps).
 * Used everywhere in place of androidx.compose.ui.window.Dialog.
 */
@Composable
fun TouchDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        val view = LocalView.current
        val context = LocalContext.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { CleanStreamTouchTaps.attachTo(it, context) }
        }
        content()
    }
}
