#!/usr/bin/env python3
"""Build SettingsSearchIndex.kt: every setting row's title and where it lives.

NuvioTv-Clean: Settings has a search page. It needs to know every row in every settings page,
including pages that are not open, so this script reads the settings source files, finds each
row (SettingsToggleRow, SettingsActionRow, sliders...), takes its title and works out the page
and the section it sits in from the function it is written in.

Run it from the repository root after adding or renaming settings:

    python3 tools/make_settings_search_index.py

Rows whose title is worked out while the app runs (names of servers, providers...) are left out.
"""
import os
import re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SETTINGS = os.path.join(ROOT, "app/src/main/java/com/nuvio/tv/ui/screens/settings")
OUT = os.path.join(SETTINGS, "SettingsSearchIndex.kt")

# The row composables whose title is shown to the viewer
CALLS = re.compile(
    r"\b(SettingsToggleRow|SettingsActionRow|SliderSettingsItem|ToggleSettingsItem|"
    r"NavigationSettingsItem|ColorSettingsItem|AutoSkipToggle|FormatToggle|RatingOrderToggleRow)\("
)
TITLE = re.compile(
    r"title\s*=\s*(?:"
    r"stringResource\(\s*(?:id\s*=\s*)?R\.string\.(?P<res>[a-z0-9_]+)\s*\)"
    r"|(?:com\.nuvio\.tv\.core\.cleanstream\.CleanText\.)?t\(\s*\"(?P<en>[^\"$]+)\"\s*,\s*\"(?P<ar>[^\"$]+)\"\s*,?\s*\)"
    r"|\"(?P<lit>[^\"$]+)\"\s*[,\n)]"
    r")"
)
# FormatToggle(R.string.title, R.string.subtitle, ...)
POSITIONAL_RES = re.compile(r"^\s*R\.string\.(?P<res>[a-z0-9_]+)")

FULL, ESSENTIAL, ANY = "FULL", "ESSENTIAL", "ANY"

# Function the row is written in -> (category, section title resource, mode, reshaped group, via)
PLACES = {
    # Playback (full mode): collapsible sections
    "PlaybackPlayerSection": ("PLAYBACK", "playback_section_player_title", FULL),
    "PlaybackSkipSegmentsSection": ("PLAYBACK", "playback_section_skip", FULL),
    "PlaybackPlayerInterfaceSection": ("PLAYBACK", "playback_section_interface", FULL),
    "PlaybackStreamSelectionSection": ("PLAYBACK", "playback_section_stream_selection", FULL),
    "PlaybackUpNextSection": ("PLAYBACK", "playback_section_up_next", FULL),
    "PlaybackAudioSection": ("PLAYBACK", "audio_section", FULL),
    "PlaybackSubtitlesSection": ("PLAYBACK", "playback_section_subtitles", FULL),
    "PlaybackVideoSection": ("PLAYBACK", "video_section", FULL),
    "PlaybackBufferNetworkSection": ("PLAYBACK", "playback_section_buffer_network", FULL),
    "CustomBufferControls": ("PLAYBACK", "playback_section_buffer_network", FULL),
    "DiskCacheControls": ("PLAYBACK", "playback_section_buffer_network", FULL),
    "ParallelNetworkControls": ("PLAYBACK", "playback_section_buffer_network", FULL),
    "PlaybackP2pSection": ("PLAYBACK", "settings_p2p_title", FULL),
    "EssentialPlaybackSettingsContent": ("PLAYBACK", None, ESSENTIAL),
    # Layout: collapsible sections
    "LayoutHomeLayoutSection": ("LAYOUT", "layout_section_home", ANY),
    "LayoutHomeContentSection": ("LAYOUT", "layout_section_content", ANY),
    "LayoutSidebarSection": ("LAYOUT", "layout_section_sidebar", ANY),
    "DiscoverLocationRow": ("LAYOUT", "layout_section_sidebar", ANY),
    "LayoutContinueWatchingSection": ("LAYOUT", "layout_section_continue_watching", ANY),
    "LayoutFocusedPosterSection": ("LAYOUT", "layout_section_focused", ANY),
    "LayoutPosterCardSection": ("LAYOUT", "layout_section_card_style", ANY),
    "LayoutCardDepthSection": ("LAYOUT", "settings_card_depth_title", ANY),
    "CardDepthStyleControls": ("LAYOUT", "settings_card_depth_title", ANY),
    "LayoutCustomPosterSection": ("LAYOUT", "layout_custom_poster_title", ANY),
    "LayoutDetailPageSection": ("LAYOUT", "layout_section_detail", ANY),
    "LayoutStreamsSection": ("LAYOUT", "layout_section_streams", ANY),
    # Pages without sections
    "ThemeSettingsContent": ("APPEARANCE", None, ANY),
    "AmbientModeSettingsCard": ("APPEARANCE", None, ANY),
    "ContentDiscoveryHub": ("CONTENT_DISCOVERY", None, ANY),
    "TrackingSettingsOverview": ("TRACKING", None, ANY),
    "AboutSettingsContent": ("ABOUT", None, ANY),
    "UpdateChannelSettings": ("ABOUT", None, ANY),
    "ProfileSettingsContent": ("PROFILES", None, ANY),
    "CleanStreamSettingsContent": ("NUVIO_CLEAN", None, ANY),
    "AdvancedSettingsContent": ("ADVANCED", None, FULL),
    "EssentialAdvancedSettingsContent": ("ADVANCED", None, ESSENTIAL),
    "IntegrationSettingsContent": ("INTEGRATION", None, ANY),
}
# Pages opened from a row of the Integrations page: the search moves to that row
VIA = {
    "DebridSettingsContent": ("res", "debrid_title"),
    "TmdbSettingsContent": ("text", "TMDB"),
    "MDBListSettingsContent": ("res", "mdblist_title"),
    "RatingOrderToggleRow": ("res", "mdblist_title"),
    "AnimeSkipSettingsContent": ("text", "Anime-Skip"),
}
# Nuvio Reshaped groups: rows that open in place inside Playback, Layout, Tracking, Advanced
GROUP_OF = {
    "autoSyncSettingsItems": "subtitles",
    "audioSyncFallbackSettingsItems": "subtitles",
    "subtitleFontSettingsItems": "subtitles",
    "autoSyncBubbleSettingsItems": "subtitles",
    "seekPreviewSettingsItems": "seek_previews",
    "seekrKeySettingsItems": "seek_previews",
    "TorboxPreviewConnectionItem": "seek_previews",
    "reshapedFormatsSettingsItems": "formats",
    "connectionSpeedSettingsItems": "streams",
    "autoSourceRecoverySettingsItems": "streams",
    "netflixUiSettingsItems": "home",
    "pillNavSettingsItems": "home",
    "liveTvSettingsItems": "live_tv",
    "reshapedSyncSettingsItems": "sync",
    "autoSyncDiagnosticsSettingsItems": "diagnostics",
    "audioSyncDiagnosticsSettingsItems": "diagnostics",
}
GROUPS = {  # group -> (category in full mode, group title)
    "subtitles": ("PLAYBACK", "reshaped_group_subtitles"),
    "seek_previews": ("PLAYBACK", "reshaped_group_seek_previews"),
    "formats": ("PLAYBACK", "reshaped_formats_header"),
    "streams": ("PLAYBACK", "reshaped_group_streams"),
    "home": ("LAYOUT", "reshaped_group_home"),
    "live_tv": ("LAYOUT", "settings_live_tv_title"),
    "sync": ("TRACKING", "reshaped_sync_sign_in_title"),
    "diagnostics": ("ADVANCED", "reshaped_group_diagnostics"),
}
# Section and group rows themselves, so "subtitles" also finds the Subtitles section
SECTION_ROWS = [
    ("PLAYBACK", r, FULL) for r in [
        "playback_section_player_title", "playback_section_stream_selection", "playback_section_up_next",
        "playback_section_skip", "playback_section_interface", "audio_section", "playback_section_subtitles",
        "video_section", "playback_section_buffer_network", "settings_p2p_title",
    ]
] + [
    ("LAYOUT", r, ANY) for r in [
        "layout_section_home", "layout_section_content", "layout_section_sidebar",
        "layout_section_continue_watching", "layout_section_focused", "layout_section_card_style",
        "settings_card_depth_title", "layout_custom_poster_title", "layout_section_detail", "layout_section_streams",
    ]
]
# Nuvio Clean's "What to skip" rows (their title comes from kindName(kind))
CLEAN_KINDS = [
    ("Kissing", "التقبيل"), ("Sex scenes", "المشاهد الجنسية"), ("Nudity", "العري"),
    ("Violence", "العنف"), ("Strong language", "الألفاظ البذيئة"),
    ("Drugs and alcohol", "المخدرات والكحول"), ("Frightening scenes", "المشاهد المخيفة"),
]


def kstr(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$") + '"'


def scan():
    rows = []
    for name in sorted(os.listdir(SETTINGS)):
        if not name.endswith(".kt") or name == os.path.basename(OUT):
            continue
        src = open(os.path.join(SETTINGS, name), encoding="utf-8").read()
        funs = [(m.start(), m.group(1)) for m in re.finditer(
            r"^(?:internal |private |public )?fun (?:[A-Za-z<>.]+\.)?([A-Za-z0-9_]+)\(", src, re.M)]
        for m in CALLS.finditer(src):
            if src[max(0, m.start() - 4):m.start()] == "fun ":
                continue  # the definition, not a use
            before = [n for p, n in funs if p < m.start()]
            fn = before[-1] if before else ""
            depth, i = 1, m.end()
            while depth and i < len(src):
                depth += {"(": 1, ")": -1}.get(src[i], 0)
                i += 1
            call = src[m.end():i]
            t = TITLE.search(call) or POSITIONAL_RES.search(call)
            if not t:
                continue
            g = t.groupdict()
            title = ("res", g["res"]) if g.get("res") else \
                ("pair", g["en"], g["ar"]) if g.get("en") else \
                ("text", g["lit"]) if g.get("lit") else None
            if title:
                rows.append((fn, title))
    return rows


def entry(category, title, section=None, mode=ANY, group=None, via=None):
    parts = ["SettingsCategory." + category]
    if title[0] == "res":
        parts.append("titleRes = R.string." + title[1])
    elif title[0] == "pair":
        parts.append("en = " + kstr(title[1]))
        parts.append("ar = " + kstr(title[2]))
    else:
        parts.append("en = " + kstr(title[1]))
    if section:
        parts.append("sectionRes = R.string." + section)
    if mode != ANY:
        parts.append("mode = SettingsSearchMode." + mode)
    if group:
        parts.append("group = " + kstr(group))
    if via:
        parts.append(("viaRes = R.string." + via[1]) if via[0] == "res" else ("viaText = " + kstr(via[1])))
    return "    SettingsSearchEntry(" + ", ".join(parts) + "),"


def main():
    lines, seen, skipped = [], set(), set()

    def add(line):
        if line not in seen:
            seen.add(line)
            lines.append(line)

    for category, res, mode in SECTION_ROWS:
        add(entry(category, ("res", res), mode=mode))
    for group, (category, res) in GROUPS.items():
        add(entry(category, ("res", res), group=group))
    for en, ar in CLEAN_KINDS:
        add(entry("NUVIO_CLEAN", ("pair", en, ar)))
    for fn, title in scan():
        if fn in GROUP_OF:
            group = GROUP_OF[fn]
            category, res = GROUPS[group]
            add(entry(category, title, section=res, group=group))
        elif fn in VIA:
            add(entry("INTEGRATION", title, via=VIA[fn]))
        elif fn in PLACES:
            category, section, mode = PLACES[fn]
            add(entry(category, title, section=section, mode=mode))
        else:
            skipped.add(fn)

    with open(OUT, "w", encoding="utf-8") as out:
        out.write(
            "package com.nuvio.tv.ui.screens.settings\n\n"
            "import com.nuvio.tv.R\n\n"
            "// NuvioTv-Clean: made by tools/make_settings_search_index.py; run it again after adding settings.\n"
            "// Every settings row the search page can find, with its page and section.\n"
            "internal val SETTINGS_SEARCH_INDEX: List<SettingsSearchEntry> = listOf(\n"
        )
        out.write("\n".join(lines))
        out.write("\n)\n")
    print(f"{len(lines)} settings written to {os.path.relpath(OUT, ROOT)}")
    if skipped:
        print("Left out (not mapped to a page): " + ", ".join(sorted(skipped)))


if __name__ == "__main__":
    main()
