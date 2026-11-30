# Nuvio Clean: build details

Nuvio Clean is an unofficial, modified version of [NuvioTV Reshaped](https://github.com/DavidVamaiotu/NuvioTV-Reshaped)
(itself a community fork of [NuvioTV](https://github.com/NuvioMedia/NuvioTV)) for Android TV.
It skips flagged scenes and mutes strong language, using skip data from the project's
[CleanStream](https://github.com/raad113/stremio-cleanstream) server. It is not made or
supported by the Nuvio or Reshaped teams. How to install and use it is in the [README](./README.md).

## What it changes

* App name "Nuvio Clean" and app ID `com.nuviotvclean.tv`, so it installs next to the
  official app and Reshaped.
* The player skips or mutes the scenes in the skip data, shows the scene card on adult
  profiles, skips silently on children's profiles, and lets viewers mark missed scenes by
  holding OK. Strong language is also muted from subtitles.
* The last skip list loaded for each title is kept on the TV. If the server can't be
  reached, that copy is used. If there is none, the app says that nothing will be skipped,
  keeps trying in the background, and pauses children's profiles until someone presses Play.
* Settings > Nuvio Clean holds the filter levels, the per-profile choices (skip with a
  button or by itself, muting), the safety margin, the language (English or Arabic), the
  editor key and crash reports.
* The in-app updater only looks at this repository's releases, never official Nuvio's or
  Reshaped's. It offers two channels: Stable and Nightly.
* The CleanStream add-on's warning subtitle tracks are hidden, because the app skips by itself.

The Nuvio Clean code is in `app/src/main/java/com/nuvio/tv/`. Its files mostly start with
`CleanStream`, or are marked `NuvioTv-Clean:` in comments. The skip decisions are in
`core/cleanstream/CleanStreamRules.kt`, which has no Android code so it can be unit tested.

## Builds and releases

* `.github/workflows/build-nuviotv-clean.yml` builds the APKs on every push to the
  default branch. It runs the Nuvio Clean unit tests first (`com.nuvio.tv.core.cleanstream.*`).
  `[skip ci]` in a commit message skips the build.
* Each build is version `1.0.<build number>` and is published as a **Nightly**
  (a GitHub pre-release).
* After a nightly has been tested on a TV (see [the test checklist](./docs/nuvio-clean-test-checklist.md)),
  the **Promote to stable** workflow (`promote-stable.yml`, input: the build number) makes it the
  **Stable** release. The Downloader code and the app's Stable channel get that build.

## Keys and signing

Service keys are not in the repository. They go in repository secrets as one `KEY=value`
per line:

* `NUVIO_CLEAN_KEYS`: the project's own keys (`TMDB_API_KEY`, `TRAKT_CLIENT_ID`,
  `SIMKL_CLIENT_ID`, `SIMKL_APP_NAME`, optional `MDBLIST_CLIENT_ID`).
* `NUVIOTV_FAMILY_LOCAL_PROPERTIES`: other settings, for example the Nuvio account keys
  `NUVIO_SUPABASE_URL`, `NUVIO_SUPABASE_ANON_KEY` and `NUVIO_SUPABASE_FALLBACK_URL`.

So that updates install over the old version, every build is signed with the same key, from
two more secrets (their names keep the earlier "FAMILY" spelling):
`NUVIOTV_FAMILY_KEYSTORE_BASE64` (the keystore file, base64 encoded, key alias
`nuviotvfamily`) and `NUVIOTV_FAMILY_KEYSTORE_PASSWORD`. Keep a copy of the keystore
somewhere safe: without it, future builds can't update an installed Nuvio Clean.

## Licence

NuvioTV is licensed under the GNU GPL v3, and so is this modified version (see `LICENSE`).
