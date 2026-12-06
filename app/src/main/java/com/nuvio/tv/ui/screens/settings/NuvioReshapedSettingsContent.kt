@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.data.local.PlayerPreference
import com.nuvio.tv.data.local.PlayerSettings
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * The Nuvio Reshaped settings category: everything the fork adds on top of NuvioTV, in one place,
 * split into groups that open in place like Nuvio's Playback page. A closed group composes nothing.
 * NuvioTv-Clean: shown only in Essential mode now; otherwise each group sits in the section people
 * look for it in (the owner's choice, December 2026), see [reshapedGroups].
 */
@Composable
internal fun NuvioReshapedSettingsContent(
    initialFocusRequester: FocusRequester?,
) {
    val host = rememberReshapedGroups()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    SettingsSearchAutoScroll(listState) // NuvioTv-Clean: settings search
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
    ) {
        item(key = "nuvio_reshaped_header") {
            SettingsDetailHeader(
                title = stringResource(R.string.settings_nuvio_reshaped),
                subtitle = stringResource(R.string.settings_nuvio_reshaped_description),
            )
        }
        reshapedGroups(host, ReshapedGroupIds.ALL, firstFocus = initialFocusRequester)
    }
}

/** NuvioTv-Clean: which Reshaped groups go in which settings section. */
internal object ReshapedGroupIds {
    val PLAYBACK = listOf("subtitles", "seek_previews", "formats", "streams")
    val LAYOUT = listOf("home", "live_tv")
    val TRACKING = listOf("sync")
    val ADVANCED = listOf("diagnostics")
    val ALL = PLAYBACK + LAYOUT + TRACKING + ADVANCED
}

/** NuvioTv-Clean: what a section needs to show Reshaped groups: player settings and open groups. */
internal class ReshapedGroupsHost(
    val playerSettings: PlayerSettings,
    val openGroups: List<String>,
    val toggle: (String) -> Unit,
) {
    val builtInPlayer: Boolean get() = playerSettings.playerPreference != PlayerPreference.EXTERNAL
}

@Composable
internal fun rememberReshapedGroups(viewModel: PlaybackSettingsViewModel = hiltViewModel()): ReshapedGroupsHost {
    val playerSettings by viewModel.playerSettings.collectAsStateWithLifecycle(initialValue = PlayerSettings())
    var openGroups by rememberSaveable { mutableStateOf(emptyList<String>()) }
    return ReshapedGroupsHost(playerSettings, openGroups) { id ->
        openGroups = if (id in openGroups) openGroups - id else openGroups + id
    }
}

/** The Reshaped groups [ids], each a row that opens in place, added to a section's list. */
internal fun LazyListScope.reshapedGroups(
    host: ReshapedGroupsHost,
    ids: List<String>,
    firstFocus: FocusRequester? = null,
) {
    val playerSettings = host.playerSettings
    val builtInPlayer = host.builtInPlayer
    fun group(
        id: String,
        @StringRes title: Int,
        @StringRes description: Int,
        icon: ImageVector,
        focusRequester: FocusRequester? = null,
        rows: LazyListScope.() -> Unit,
    ) {
        val open = id in host.openGroups
        item(key = "reshaped_group_$id") {
            val groupTitle = stringResource(title)
            // NuvioTv-Clean: the settings search opens the group its row is in
            SettingsSearchOpenSection(groupTitle, open) { host.toggle(id) }
            SettingsActionRow(
                title = groupTitle,
                subtitle = stringResource(description),
                value = stringResource(if (open) R.string.layout_open else R.string.layout_closed),
                onClick = { host.toggle(id) },
                leadingIcon = icon,
                trailingIcon = if (open) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                modifier = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier,
            )
        }
        if (open) IndentedRows(this).rows()
    }
    ids.forEachIndexed { index, id ->
        val focus = if (index == 0) firstFocus else null
        when (id) {
            "subtitles" -> group("subtitles", R.string.reshaped_group_subtitles, R.string.reshaped_group_subtitles_description,
                Icons.Default.Subtitles, focusRequester = focus) {
                autoSyncSettingsItems(enabled = builtInPlayer)
                subtitleFontSettingsItems()
                autoSyncBubbleSettingsItems(enabled = builtInPlayer) // Nuvio RS hook: AutoSync bubble
            }
            "seek_previews" -> group("seek_previews", R.string.reshaped_group_seek_previews, R.string.reshaped_group_seek_previews_description,
                Icons.Default.Slideshow, focusRequester = focus) {
                seekPreviewSettingsItems()
                seekrKeySettingsItems()
            }
            "formats" -> group("formats", R.string.reshaped_formats_header, R.string.reshaped_group_formats_description,
                Icons.Default.SurroundSound, focusRequester = focus) {
                reshapedFormatsSettingsItems(playerSettings) // Nuvio RS: Arc sound and picture formats
            }
            "streams" -> group("streams", R.string.reshaped_group_streams, R.string.reshaped_group_streams_description,
                Icons.Default.Speed, focusRequester = focus) {
                connectionSpeedSettingsItems()
                autoSourceRecoverySettingsItems(playerSettings)
            }
            "home" -> group("home", R.string.reshaped_group_home, R.string.reshaped_group_home_description,
                Icons.Default.Home, focusRequester = focus) {
                netflixUiSettingsItems()
                pillNavSettingsItems()
            }
            "live_tv" -> group("live_tv", R.string.settings_live_tv_title, R.string.reshaped_group_live_tv_description,
                Icons.Default.LiveTv, focusRequester = focus) {
                liveTvSettingsItems()
            }
            "sync" -> group("sync", R.string.reshaped_sync_sign_in_title, R.string.reshaped_group_sync_description,
                Icons.Default.CloudSync, focusRequester = focus) {
                reshapedSyncSettingsItems()
            }
            "diagnostics" -> group("diagnostics", R.string.reshaped_group_diagnostics, R.string.reshaped_group_diagnostics_description,
                Icons.Default.BugReport, focusRequester = focus) {
                autoSyncDiagnosticsSettingsItems(enabled = builtInPlayer)
                audioSyncDiagnosticsSettingsItems(enabled = builtInPlayer)
            }
        }
    }
}

/** Indents the rows of an open group under its header, as Nuvio's collapsible sections do. */
private class IndentedRows(private val scope: LazyListScope) : LazyListScope by scope {
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        scope.item(key, contentType) {
            val itemScope = this
            Box(Modifier.padding(start = NuvioTheme.spacing.lg)) { itemScope.content() }
        }
    }
}
