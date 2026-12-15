# Nuvio Clean (Android TV app)

A family-friendly fork of NuvioTV Reshaped for Android TV. It skips flagged
scenes (nudity, sex, kissing, violence) and mutes strong language, using skip
data from the project's own skip server, "CleanStream" (repository
`raad113/stremio-cleanstream`). The owner works from a TV remote and a phone,
not a computer: explain things step by step and keep messages plain.

## Working rules

- **Never** put API keys, the admin token, editor keys, `.env` values or the
  server's address in chat, commits, docs or code comments. Keys live only in
  GitHub secrets or the server's `.env`. Don't commit keystores.
- The server address is a build default (`DEFAULT_SERVER_URL` in
  `core/cleanstream/CleanStream.kt`). Users are not shown it: the server row in
  Settings > Nuvio Clean is hidden on purpose. Don't add it back to the README,
  PRIVACY.md or the UI.
- Give times in Pacific time.
- Kotlin can't be compiled in the cloud session (no Android SDK). Every app
  change is compiled by the GitHub build, so push, then check the build (see
  below). Pure Kotlin files (no Android imports) can be tested locally with a
  small standalone Gradle project (Kotlin JVM plugin 2.0.21 from the Gradle
  cache, `gradle test --offline`): `CleanStreamAnchors`, `CleanStreamAligner`,
  `CleanStreamSoundNotes` and their tests were checked this way.
- Android's regex engine is not Java's: `Pattern.UNICODE_CHARACTER_CLASS` (and `(?U)`)
  throws on the TV although JVM tests pass. It broke all subtitle muting from
  25 Nov to 1 Dec 2026. Use `\p{L}`/`\p{N}` instead.
- Don't delete the inherited Reshaped workflows without the owner's explicit
  "yes". Most of them are disabled in the GitHub UI.

## Builds and releases

- Branch `ccr-ec2cc868-lz49fa` is the default branch. A push builds it
  (`.github/workflows/build-nuviotv-clean.yml`). A newer push cancels the
  running build. `[skip ci]` in the commit message skips the build.
- Version `1.0.<build>`, versionCode `100000 + build`, where build = run number
  + 153 (the repository moved in December 2026 and its run count restarted;
  the old repository's last build was 153).
- A compile error shows about 2–3 minutes into the "Unit tests (CleanStream)"
  step. In the job log, grep `e: file://`. A full build takes about 20 minutes.
- **Every build is a Nightly** (a GitHub pre-release, not "latest").
  **Stable** is GitHub's "latest" release. Make a tested nightly stable with the
  "Promote to stable" workflow (`promote-stable.yml`, input: the build number).
  It also marks newer builds as nightlies.
- The Downloader code `2307851` and the in-app Stable channel get the Stable
  build. The in-app channel picker shows Stable and Nightly only (Nightly is
  the old "Beta" channel, and the Tester option was removed).
- GitHub access from the cloud session: only `gh api` (REST) works. The
  repository is `raad113/nuviotv-clean`, a standalone copy (not a fork)
  since December 2026, so GitHub search finds it. The old fork is
  `raad113/NuvioTv-Clean-old` (builds 1-153 and their releases). Five
  inherited Reshaped workflows are switched off in both (issue bots and
  the release mirror).

## Where the Nuvio Clean code is

App code: `app/src/main/java/com/nuvio/tv/`. Nuvio Clean files mostly start
with `CleanStream`, or are marked `NuvioTv-Clean:` in comments.

- `core/cleanstream/CleanStream.kt`: server client (`CleanStreamClient`),
  settings (`CleanStreamSettings`, some per profile), `TimingRef` fingerprints.
- `core/cleanstream/SubtitleProfanity.kt`: swear-word finding in subtitles.
- `core/cleanstream/CleanStreamRules.kt`: the player's skip decisions (which
  scenes a profile skips, the active scene, skip target, marked span, server
  answers), the skips saved on the TV (`CleanStreamSavedSkips`) and `CleanSkip`.
  No Android code: tested by `CleanStreamRulesTest`.
- `core/cleanstream/CleanStreamSoundNotes.kt`: editor hints from
  hearing-impaired subtitles.
- `core/cleanstream/CleanText.kt`: English/Arabic texts (`t(en, ar)`).
- `core/cleanstream/CrashRecorder.kt`: crash and error reports (sent only when
  "Send crash reports" is on, which is the default since December 2026; a repeating error is reported once per 30 min).
  Native crashes, freezes and low-memory kills are read at the next start from
  Android's exit records (`recordSystemExits`, Android 11+; "App closed: ..." reports; the first
start only notes where the records end; reports are trimmed to the newest by file time).
- `ui/screens/player/PlayerRuntimeControllerCleanStream*.kt`: player logic.
  `...CleanStream.kt` (skips, mutes, English subtitle), `...Align.kt` (placing
  scenes on this copy), `...Review.kt` (scene card), `...Resume.kt`,
  `...Diag.kt` (sync report), `...Health.kt` (loading pauses),
  `...Hints.kt`, `...AiMute.kt`, `...SubtitleLanguageGuard.kt`,
  `...SubtitleReleaseMatch.kt`.
- `ui/screens/player/CleanStreamAnchors.kt` (dialogue placement),
  `CleanStreamAligner.kt` (fingerprint/subtitle alignment),
  `CleanStreamShieldKey.kt` (remote keys, glass panels and buttons),
  `CleanStreamTimingDialog.kt`.
- `ui/screens/settings/CleanStreamSettingsScreen.kt`.
- The server's "CleanStream" collection is imported once per profile
  (`CleanStreamFirstRun`); folders the server adds later are added once to
  each profile (`addNewCollectionFolders`, a folder the viewer removed is not
  added again; list new folder ids in `FOLDERS_NEW_SINCE_V1`). New add-on rows
  arrive at each start and each profile switch (a profile can have its own add-on
  list; each list also gets the add-on once, `addAddonOnceForProfile`): `keepAddonCurrent` fetches the CleanStream add-on's
  row list straight away and, if no installed CleanStream add-on is this
  server (or it can't be loaded), replaces it with the server's own address.
- Profile ids are reused after a delete: `CleanStreamFirstRun.forgetProfile` (called
  when a profile is created or deleted) clears Nuvio Clean's per-profile flags and
  settings (keys ending `_<id>`), or a new profile got no Nuvio Clean rows.
  Creating a profile also first pulls the account's profile list (so the new
  profile never takes an account profile's number: it had, and on entering it the
  account's profile replaced it; signed in and the account unreachable after 3 tries =
  nothing is created, "Couldn't reach your Nuvio account"; the new list is pushed with
  3 tries, else the profile is removed again), clears this TV's leftover data
  for the number, and deletes the account's leftover data for it
  (`sync_delete_profile_data`): a new profile had shown a deleted profile's Continue
  Watching (December 2026).
  A profile created in Settings > Profiles (the picker in management mode) leaves the
  TV in the current profile, so a card asks "\"name\" is ready · Open it / Stay here";
  Open it shows the profile picker (`CleanStreamProfileSwitch`, MainActivity runs its
  switch-profile step).
- Home: Nuvio Clean rows first, right after Continue watching (setting; a row
  order saved before December 2026 had them moved to the top once,
  `cleanRowsPlaced`; once the viewer arranges rows in Catalog
  reorder, their order wins and new Nuvio Clean rows go next to the others,
  `cleanRowsArranged`), edited films first in "Recently
  added". Poster shield and release tags: `ui/components/CleanStreamPosterBadges.kt`. Each poster
  follows only its own tag (`derivedStateOf`): reading the whole tag map redrew every poster
  on screen whenever tags arrived for others, a stutter while scrolling (December 2026).

## How it behaves (agreed with the owner)

**Scene card (adult profiles, "skip with a button").** It appears at the
bottom right and takes focus: Left/Right move between buttons, OK presses, Back
closes. While a scene plays: **Skip · Don't skip · ✕**. After Skip, for 6 s:
**↩ Go back · ✗ Wrong · ✕**. After a watched scene, for 15 s: **✓ Right ·
✗ Wrong · ✕**. Wrong asks "Not a scene / Wrong time" (Wrong time opens the
timing panel). Viewers only judge a scene after seeing it.
"✓ Right" and "Not a scene" are sent only after 6 s: meanwhile the card shows "you said Right ·
↩ Undo · ✕" (Undo brings the question back; ✕, Back, a new title or leaving sends it now,
`cleanPendingAnswer`). Every card button ignores OK for its first second (shown dimmed,
`GLASS_BUTTON_ARM_MS`): the owner pressed OK meant for "Not a scene" on the blur card just as
it changed to "Right / Wrong" (December 2026).

**Children's profiles ("skip by itself").** Every flagged scene, unconfirmed
ones too, is skipped silently with a short "Skipped a scene". No card and no
going back. Exception: one viewer's own unconfirmed mark (`forChildren: false`
from the server) waits until a second viewer or an editor agrees; its word
mutes still apply. "Disputed" scenes (viewers said "Not a scene"; votes never
remove a scene) are still skipped, and adults are no longer asked about them.
Children's profiles don't see erotic films/shows (like 365 Days; Titanic,
Terminator and Get Out stay, with their scenes skipped) in the Nuvio Clean rows
and folders (server `GET /api/not-for-children`: strong sexual content in the
skip data that TMDB tags as erotic, plus editors' choices; kept on the TV;
filtered where add-on rows load, `CleanStreamChildrenFilter`). Editors hold OK on
a poster: "not for children" / "fine for children" (for everyone).
Create Profile asks "Who is this profile for? Family / Adults" (was "Children & family", too long)
(Family preselected; `setSkipWithButtonFor`), its language, and "PIN (password): No PIN / Add a PIN" (Add a PIN opens the usual Set-PIN dial right after Create; the owner's request); the main profile (id 1)
starts with the scene card. Profiles that existed before December 2026 kept the
scene card (a one-time step on first start, `keepExistingSkipModesOnce`).
In a watch party only the host controls playback: a children's profile that
joined someone else's party is muted but does not skip (the owner's choice,
December 2026; don't change it).

**Marking a missed scene.** Hold OK to start (red "Marking" tag), press OK to
end, then choose Kissing, Nudity, Sex, Violence or Language (Language is saved
as a mute). Cancel sends nothing. With no choice after 10 s it is sent as
Kissing. Kissing is category `sex`, severity `low`.

**Progress bar.** The player's progress bar shows each flagged scene as a red
stretch and each word mute from the skip data as a small yellow mark, with
"Nuvio Clean · N scenes · N muted words" above it (`CleanStreamSkipMarks`).

**Chosen artwork.** A trusted editor holds OK on a poster: "change poster
(for everyone)" / "change background (for everyone)" open a picker with TMDB's
pictures for the title (`CleanStreamArtworkPicker`), "original pictures" undoes
it. Every app loads the choices (server `GET /api/artwork`, kept on the TV) and
an image-loader interceptor shows the chosen picture wherever the original
would appear (`CleanStreamArtwork`); Continue Watching, which keeps the
pictures saved when the title was watched, asks for the choice directly
(`continueWatchingImageModel`). The owner chose this over covering
artwork automatically.

**Scrub pictures.** On every profile, a scrub-preview frame inside a flagged
scene (confirmed or not, with the safety margin) is drawn as a grey "Hidden
scene" tile; the Preview Sync panel hides its picture when a scene is near.

**Profile PIN.** The owner's design, after Google TV: the code boxes show
only lines and dots. A round "remote dial" under them (look A of the mock-ups,
the owner's pick: numbers where they are pressed, the middle one in a centre
button, 0 at the bottom, row dots beside it; clear glass with a bright rim and white numbers with a soft shadow, the posters showing through (the owner's choice, December 2026; grey and green were tried and dropped); behind it, and behind the profile choice too, three strips of family film
posters slide like film in a projector, `PinFilmStripBackdrop`, from the server's
TMDB "Family" row mixed with new PG/PG-13 "Action (PG-13)" and "Drama (PG-13)" rows, without films not for children) shows one row: 1 2 3, 4 5 6 or
7 8 9 (with 0 under it). ▲/▼ change the row (stopping at 1 2 3 and 7 8 9, no wrapping round); ◄ enters the row's left number,
OK the middle one, ► the right one; ▼ on the 7 8 9 row enters 0. The wheel stays on its row after a number is entered; only ▲/▼ move it. Nothing shows which one was entered.
After a correct PIN, or straight away when a profile without a PIN is chosen, the app opens (the curtain welcome, `ProfileWelcomeOverlay`, was removed in December 2026: the opening animation replaced it, the owner's choice). Back deletes one (with none entered it closes). The boxes are plain white lines that change at once (no theme-coloured ring, no
cross-fade), the blinking cursor is read only when drawing, and the dial keeps its space when
hidden after the 4th number: the dial and boxes had flickered on each press (December 2026). After
the 4th number the boxes stay filled while the PIN is checked, and the PIN screen stays until the
app moves on (closing it at once showed the profile cards for a moment). No on-screen keyboard on a
TV: the overlay takes the remote's keys itself and the hidden text field is
focused only after a tap (touch screens). Number keys still work.

**Opening animation (the owner's choice, December 2026: "like Netflix and Prime Video", our own logo,
colours and sound).** Each time the app comes to the screen (a fresh start, or back from another app or
the TV's home screen; the owner: "every run"), about 3.5 s over everything (`CleanStreamOpeningIntro`,
drawn in Compose, no video): the night-blue stage with the banner's teal glow, the play mark's outline
traces round in light and fills (green to teal, white arrow), "nuvio" and "clean" rise under it, a light
flare sweeps, "Made with ♥ by Raad" (Arabic "صُنع بـ ♥ بواسطة رعد") fades in at the bottom, then it zooms
towards the viewer and the app is underneath. Not after coming back from something the app opened
itself (outside player, installer, sign-in pages: `startActivityForResult` in MainActivity and
`ExternalPlayerLauncher` call `CleanStreamOpening.onOwnLaunch`; counts when the app is covered within
10 s) and not when the screen is redrawn for a language change (`CleanStreamOpening`, pure Kotlin,
tested). Any button (or a tap) skips it; keys are caught in `dispatchKeyEvent`, so it never takes focus,
and the skipping key's key-up is used up too. Settings > Nuvio Clean: "Opening animation" On/Off (whole
TV; turning it on shows it) and "Opening sound": Shimmer (default, `tools/make_opening_sound.py`, timed to
it), Chime or Off (`CleanStreamWelcomeSound`). Saudi-style and real-oud sounds were tried and dropped
for the old welcome; Mohammed Abdu and stock-video sounds were declined for copyright.

**Profile pictures.** Besides Nuvio's own, the avatar picker has Nuvio Clean's set
first (Cute animals, Characters, Cinema, Fun: 60 Fluent Emoji from the skip server,
`GET /api/avatars`; ids `nuvioclean-<id>`; `CleanStreamAvatars`, kept on the TV). No
famous film characters (copyright): the Characters tab has generic ones (astronaut,
ninja, wizard, princess...).

**Starter add-ons.** The owner lists plain add-on addresses on the server's
admin page ("Starter add-ons"; the server refuses any with settings or keys).
On Home the app asks once per add-on set (the main one, or a profile with its
own add-ons) "Add the recommended add-ons?" (Add them / No thanks; Back = no).
The answer is kept on the TV and survives updates; with no list on the server
nothing is asked yet (`CleanStreamStarterAddons`).

**Muting.** Strong language comes from the skip data (including unconfirmed;
the server only sends word mutes when the Language filter isn't Off, so its
default is High), from the shown subtitle, and from an English subtitle fetched in
the background (OpenSubtitles' Stremio add-on) and placed on this copy, and from the video's own English/Arabic subtitle tracks
(their text as the player loads the film ahead of the screen, AutoSync's `EmbeddedSubtitleCueStore`;
video times, no lining up, nothing extra downloaded; `...CleanStreamEmbeddedMutes.kt`). Before
December 2026 a built-in subtitle on screen with no English subtitle online (a new episode,
Nocturne S1E7) muted nothing. Subtitle mutes are one per swear word, not the whole line (the owner's
request, December 2026: a 3-6 s line was muted for one word): the word's place in the line's text gives
its time in the line, padded 0.4 s each side, at least 0.7 s, never outside the line; lines of 2 s or
less are muted whole (`SubtitleProfanity.findMutes`, `WORD_PAD_MS`; the sync report's "Mutes:" lines give
the average length). Lining the English words up (`CleanStreamAligner`) counts its votes in one table
of shift bins: until build 283 it made a list of every vote (millions of objects), about 5 s of full work on a
computer for one film's words, and the runs started again every few seconds while the last were still working;
the TV dropped pictures on every copy, AI and subtitles off (I Play Rocky). Same answers, about 15 times
faster (checked on 520 cases); mute runs go one at a time (`cleanMuteJob`, only the newest waiting run goes on). On by
default for every profile. A "safety margin" setting (default 1 s) pads skips
and mutes. **Mute button** (the owner's request, December 2026): in the player controls, after the timing
button, on adults' profiles only: switches all word muting off for this film (icon amber, "Muting off for this
film") and on again; each new film starts with muting on (`toggleCleanStreamMute`, `cleanMuteOff`; report:
"(switched off with the mute button)").

**Editors.** An editor key (created on the server's admin page) makes marks,
votes and timing fixes count straight away. Holding OK on a poster offers
"confirm all scenes" or "mark scenes unconfirmed", and "change poster" /
"change background" (see Chosen artwork). An editor's first mark on a film
keeps it out of the Nuvio Clean rows until the editor chooses "finished
marking" in the poster menu ("still marking" hides it again;
`CleanStreamEditing`, server `editing.js`); its marks are skipped meanwhile.
While playing such a film, at 90 % the editor gets a card "Finished marking this
film? ✓ Done · ✎ Still working" (Back = no answer); with no answer, 95 % counts as
finished (`PlayerRuntimeControllerCleanStreamFinish.kt`, the owner's rule). For a show
the card comes only on its last episode out so far (no next episode, or it hasn't
aired; for a minute): "Finished marking the whole show? ✓ Done · ✎ Not yet", and
nothing happens by itself (95 % of one episode had put a half-marked show in the rows).
**AI scene hints (editors).** Setting "Find possible scenes with AI (editors)" (off
by default, shown only with an editor key). **Paused while "Find scenes with AI (test)" is on** (both at once made NudeNet
3-5 s a check, the scene filter 2.4 s a picture and the disk-cache reader too slow, Troy, build 241). While playing, the frame on screen is
copied every 3 s (`PixelCopy`, ExoPlayer only, not mpv) and checked on the TV with
NudeNet 320n (`assets/nudenet`, AGPL-3.0, ONNX Runtime; `CleanStreamNudeNet`). The APK holds one
`libonnxruntime.so`, sherpa-onnx's 1.28.2 (onnxruntime-android 1.28.2 isn't on Maven, so
the app uses 1.28.0); the build rewrites the version label `libonnxruntime4j_jni.so` asks
for to match it (`patchOrtJniVersion` in `app/build.gradle.kts`, after native libs are
merged). Without it the check never ran: "cannot locate symbol OrtGetApiBase" (build 184). `proguard-rules.pro` keeps
`ai.onnxruntime.**`: its native code finds those classes by name, and R8 renaming them crashed
the app at the first check (build 187). Safety step: until the check has worked 3 times on an app
version, a flag is saved around each model load/run; found still set at the next check = the
app closed during it and Android 11+ recorded a crash or freeze since (not a swipe-away or
low-memory closing), so the AI setting is turned off and an error report is sent. Rules
in `CleanStreamAiHintRules` (pure Kotlin, tested): nudity = exposed parts >= 0.4 on
2 of 3 frames, or one frame >= 0.5 (the owner's choices, December 2026: 0.5 -> 0.4 after Troy reached 0.44; single frame 0.6 -> 0.5 after Troy's 6:19 scene gave one frame at 0.57); sex = nudity with 2 faces; kissing = 2 big, sure faces (each at least 10 % of the width, score 0.6) touching or overlapping at the same height on 3 checks in a row (build 214 showed many wrong kissing cards from two people side by side; the card's "AI card:" report line now says what was seen). Frames almost black (brightest parts under 30, `BLACK_FRAME_HIGH`) are not brightened and not even checked (counted as clean checks; in Troy 76 of 129 frames were, and checks came only every 7 s, build 218), others brightened at most 4 times (brightened noise looked like skin). The report gives "black (not checked)", "ms a check" and "one check every N s".
The checks run one at a time on a background-priority thread of their own (`cleanAiDispatcher`, also used by the AI scene filter's scoring) and ONNX Runtime uses two threads for NudeNet (they inherit that priority): with its default (every core) the owner felt the film lag (build 218), with one thread a check took about 4 s (build 220); the report gives "ms a check". Wide films are checked in square parts (frame copied 320 px high; left, right and middle for
2.39:1, boxes merged; padding the whole frame made people too small), and after a frame with any
exposed part the next check comes in 1 s instead of 3 s. The report's "AI hints:" lines also say
what was seen (frames with faces, dark copies, best exposed score) (December 2026, after Troy's
6:45 scene went unnoticed). A second look by the big model (NudeNet 640m, about 100 MB, the owner's
choice; **switched off since build 218**, `BIG_MODEL_ENABLED = false` in `CleanStreamNudeNet`, the owner's choice: 16-24 s a look on a Google TV Streamer and it found nothing in Troy; no download while off): downloaded once (first from this repository's pre-release `ai-model-nudenet-640m`, made by the "Mirror AI model" workflow; NudeNet's own link gave the TV only 45 KB in build 211) into the app's files when the AI setting is
on (not in the APK; `ensureBigModel`), loaded from the file, and run only when the small model sees
any exposed part: the frame is copied again 640 px high and the square around that part is checked;
it runs on the side (one look at a time; 16-20 s a look on a Google TV Streamer, so the 3 s / 1 s checks go on) and its exposed parts are only added to that frame, which can then bring the card (build 216 waited for it and let its "nothing" replace the small model's finding: Troy's scene was missed). Report: "big model ..." with looks, ms
each and best score; also the average colour of the copies (Dolby Vision can come out green/purple). Dark frames (brightest parts under 180 of 255) are brightened (see above) before both checks ("brightened N"). Hints (not already in the skip data) go to `POST /api/hints` with `source: "ai"`
and show on the admin page as "nudity? / sex scene? / kissing? · AI". Nothing is
skipped because of them; no picture leaves the TV. Sync report: "AI hints:" lines.
While watching, a possible scene (2 of the last 3 checks) shows a card "AI: possible
kissing · ✂ Mark it · ✗ Not a scene · ✕" (15 s, quiet for 30 s after): Mark it starts
marking from where the AI first saw it (minus 1 s) with the kind chosen already, the
editor presses OK at the end; Not a scene keeps it out of the hints (owner's choice).
**AI scenes ahead of playback (test setting, December 2026).** The owner's plan: for films nobody
marked yet. Setting "Find scenes with AI (test)" (whole TV, off by default; turning it off on a
children's profile needs the parent PIN). **No second connection** (the owner's rule: extra data,
debrid connection limits, it can stop the film). While the switch is on, the player's disk cache
(`SimpleCache` in `PlayerMediaSourceFactory`, off by default) is on for each playback
(`vodCacheEnabled = viewer's setting || aiScenesEnabled`; the viewer's own setting is never changed).
`CleanStreamCacheFrameReader`, a paused ExoPlayer of its own (own thread, **software decoders first** so
the film keeps the TV's decoder, audio and text off, ImageReader YUV; when the software decoder can't decode
the film, e.g. 4K Dolby Vision "Decoder failed: c2.android.hevc.decoder" in build 227, the TV's own decoder is
tried (Dolby Vision read as its HEVC picture; `READER_TV_DECODER_ENABLED`: off in builds 248-251 for a sound drift that turned out to be the TV, on again since build 252, the owner's choice); an error in the film's player while it is used turns that off
for good on this TV, `cleanstream_ai_reader`/`hardware_disturbed`); when the reader can't open the film, the screen is used meanwhile
and the reader is tried again every minute, up to 8 rounds (`READER_ROUNDS`; the source is asked for again each round, every second round the cache file holding the most data is tried, `cacheOnlySourceFullest`, and a failed round logs what the cache holds and where, `cacheOnlyState`; build 236 failed all rounds; build 252 too after a resume: the inherited cache trimming behind the playhead deleted the file's header, so the first 16 MB are never trimmed since build 253, `VOD_CACHE_KEEP_HEAD_BYTES`), not when no decoder can read
the film (build 229 tried once while the player was still loading: "PlaceholderDataSource cannot be opened"). With the TV's
decoder the pictures are never read straight from memory (build 231 closed with a native crash on a Google
TV Streamer doing that): the decoder draws into a `SurfaceTexture` and OpenGL draws it 224 px high and reads
it back (`CleanStreamGlFrameGrabber`, works with any decoder format, 10-bit too). A picture exactly the same as the one
before (a late picture of the previous read) is waited out for 2 s, then skipped as unknown, never counted
as clean (`Result.Same`; Troy build 243 had runs of three identical scores and the blur lifted inside the
scene at 7:13); the report says "N repeated picture(s) skipped". While the reader uses the TV's
decoder, 20 dropped pictures of the film within 30 s stop it for that playback (screen instead, no more
rounds; `cleanAiHardwareDrops`, `...CleanStreamHealth.kt`): the owner saw sound and picture drift apart
(Troy, build 246); the report's "Playback:" line gives "dropped pictures N". If the film still drops 20 pictures within 30 s while the AI filter runs any other way (from the
screen), the AI filter stops for the rest of that film, keeping what it found, with a note on screen ("The film was
stuttering, so the AI scene check stopped for this film...", the owner's request; the editors' AI hint checks
stop the same way, `cleanAiHintsStutterStopped`, after build 282) (`cleanAiStutterStopped`,
`stopCleanStreamAiForStutter`; the owner's choice after I Play Rocky, build 277: 4K, 6 s a picture from the
screen, 146 dropped pictures in 3 minutes, a tiny freeze every 2 s). A flag is kept while the
TV's decoder is in use (`hardware_running`); found set at the next reader start with an Android crash record
since = never again on this TV (`hardware_disturbed`) and an error report. Software pictures that won't come
as 8-bit are read as P010 (Android 13+, `useP010`); the report names the reader's decoder and how pictures are
read ("first picture read ahead"), opens the film through
`cacheOnlySource()`: a `CacheDataSource` with no upstream (Media3 puts `PlaceholderDataSource` there),
so it can only read what the player already downloaded and never touches the network. It opens at the playing position
(at 0:00 it failed after every resume: "PlaceholderDataSource cannot be opened", build 226), with 3 tries 5 s apart. It decodes one
key frame every 2 s of film (`NEXT_SYNC`; exact frames in between when key frames are more than 5 s
apart and reading keeps up), never past the main player's buffered position minus 5 s, up to 60 s
ahead of the screen; data not in the cache = wait and retry, never fetch; a seek restarts it.
**Fallback "from the screen"** (HLS/DASH, live TV, not enough free space, a reader that can't open, 15
cache misses in a row, over 4 s a picture): the picture on screen is copied once a second
(`grabCleanStreamFrame`, PixelCopy, ExoPlayer only) and scored; it can't look ahead, so every flagged
kind the profile doesn't allow is **blurred** (nothing is skipped, no card) until the picture is clean.
**Blur follows the shots** (`CleanStreamSceneRules.blurSpans`, both ways): it lifts after two clean pictures in a
row (a cutaway, Troy 5:40 had been blurred whole) and one clean-looking picture keeps it (it had flickered,
Troy 13:17). From the screen the newest blurred part stays until two clean pictures are seen (up to 15 s,
`SCREEN_BLUR_TAIL_MS`); within 30 s of a flagged picture the screen is checked twice a second (when a
check takes under 350 ms; the wait counts from the last check's start, so slow checks don't stretch it;
the report gives "N ms each" and "picture back at") and the blur is updated as soon as a picture is scored (it came back 1-2 s late
after cutaways, build 227), the blur still lifting only after clean pictures over at least 3 s (`minCleanMs`, `SCREEN_MIN_CLEAN_MS`; 6 s in builds 243-248 was too long after a scene, the owner said; 1 s until build 242 let
one or two clean-looking pictures inside Troy's scene show it again for a few seconds); the filter scores on its own low-priority thread (`cleanAiSceneDispatcher`), because
waiting behind the NudeNet checks made the blur lift and come back (Troy 6:00, build 226). The report's
"from the screen, because ..." gives the reason (`cacheOnlyWhyNot`).
From the disk cache the newest blurred part is open-ended too (stays until clean pictures come, at most
15 s past the newest picture), and blurred parts at most 12 s apart with no picture at all between them are
joined (`BRIDGE_MS`; a clean picture in between keeps the gap), and from the disk cache parts at most 15 s apart are
joined even with clean pictures between them, the newest part staying until the pictures are 15 s past it
(`JOIN_AHEAD_MS`, `joinMs`; close-ups of faces inside Troy's scene scored clean and the blur lifted at 7:12, build 245): with sparse key frames on a 4K Dolby Vision
copy the reader saw one picture every 2.8 s and the blur lifted inside Troy's scene (build 238). From the disk cache the blur is also woken exactly at its next start or end within 3 s
(`timeCleanStreamAiBlur`), not only on progress ticks (about a second late, Troy 6:00, build 236);
"blurred from X (planned from Y)" shows any delay, and the report lists every picture of the last
4 minutes with its kissing/nudity/sex scores ("AI pictures", * = over its line). The sync report says "AI filter: from the disk cache" or "from the screen". Every picture is brightened
first when dark (`brightenCleanStreamFrame`, as for NudeNet; "brightened N"). Pictures are 224 px high; TinyCLIP ViT-40M/32 (MIT, int8 ONNX, `CleanStreamSceneModel`) gives an
embedding, the head (text prompts per class) gives safe/kissing/nudity/sex scores; the first head is built into the app since December 2026 (`assets/scenes/scene_head_4.json`; v4 (December 2026, after two heads close together were blurred as kissing): 8 "safe" descriptions of faces close without a kiss (talking closely, arguing face to face, cheek to cheek, looking into each other's eyes, coworkers talking...): on test photos "people talking in an office" 88 -> 65 for kissing, real kisses kept (82, 94, 99); whispering and foreheads touching were dropped because they took a wedding kiss 97 -> 65 / 88; v3 (build 254): 14 everyday "safe" look-alikes (hugging, dancing, ballet, a bikini at the beach, makeup, a mother with a baby, a doctor, yoga, Greek soldiers in armour, a campfire...): on test photos a bikini 32 -> 0 for nudity and a ballroom dance 13 -> 0 for kissing, every nude painting and kiss kept; "an evening dress" and "faces close in conversation" were dropped because they took a nude painting's and a kiss's scores; v2: 12 more "safe" look-alikes such as bare-chested fighters, wrestlers, athletes and swimmers, after Troy 8:30 scored 88 as sex; on test photos the look-alikes dropped, e.g. a shirtless man 71 -> 39 and a swimmer 66 -> 0, while nude paintings kept their scores; the server's `sceneHeadPrompts.json` is the same file; the downloaded `scene_head.json` v1 is only a fallback; report "first (..., v4)"; saved AI pictures from another head version are not used);
wider than 1.9:1 is scored in 3 squares, the middle one first: from the screen a flagged middle blurs at once (`onMiddle`), the sides only add to it (each square about 0.6 s on a Google TV Streamer, a picture 1.7 s, Troy build 254). With the TV's decoder the reader took 4.5 s a picture on that TV and fell back to the screen (build 254). The model files are not in the APK: downloaded once from the
skip server (see Genuine app; before build 264 from the public `scene-model-1` release, since removed) and checked by size and SHA-256; rebuild with `tools/make_scene_model.py`. Rules in
`CleanStreamSceneRules` (pure Kotlin, tested): a kind's pictures over its threshold (kissing 0.6,
nudity 0.5, sex 0.45) within 6 s are one scene, a single picture needs 0.75 (nudity 0.95, `SINGLE_FRAME_NUDITY_SCORE`:
a bare-chested fighter scored 0.91 on one picture, Troy 10:13, build 243); **sex needs 2 pictures** and one is never enough
(Clayface, December 2026: clay and skin textures gave 35 one-picture "sex" scenes, some at 0.9; a flagged picture next to the
run across a gap of up to 12 s with no picture in it counts too, for films with few key frames); **kissing needs 3 pictures** over its line in one run
and one picture is never enough (`KISSING_MIN_PICTURES`; the owner's rule, December 2026: a wrong blur on an innocent moment is
worse than a missed kiss; two heads close together had been blurred). **Body check:** a picture over the line for nudity or sex is
also looked at by NudeNet (`detectTiled` on the same brightened picture, `scoreCleanStreamAiPicture`, screen and disk cache, the
early middle-part blur waits for it): nudity stays only with an exposed part >= 0.4, sex only with one >= 0.25 (a sex score >= 0.85 alone was enough until Clayface),
otherwise that score is lowered just under its line (`CleanStreamSceneRules.bodyCheck`, tested); NudeNet failing = scores kept.
Report: "body check N (cleared N nudity/sex picture(s))"; a scene starts just after
the last clean picture and ends at the next clean one; the safety margin is added. **Nudity is blurred**
over the whole screen (the owner's choice; `CleanStreamAiBlurOverlay`: a 32 px live copy (twice a second; from the screen it reuses the AI's own picture, `cleanAiScreenSmall`: 7 copies a second of a 4K Dolby Vision picture made it fall behind the sound for moments, build 248) stretched and
blurred, dark cover when it can't be copied; the subtitle line on screen is drawn again on top of it, from `subtitleCueTracker`, the owner's request) on every profile that doesn't
allow nudity. On adults' profiles (`skipWithButton`) the blur brings a card "Hidden by AI. Wrong? · ✗ Not a scene · ✕"
(`CleanStreamBlurCardPanel`): Not a scene unblurs that AI scene for this playback (`cleanAiNotScenes`) and
teaches the AI it was clean; children's profiles get no card. **Kissing and sex** become unconfirmed `CleanSkip`s with `ai = true` (`cleanAiSceneSkips`,
not overlapping the skip data): Skip kinds are skipped by themselves (children), Ask kinds get the
scene card "Kissing · AI" (adults, the owner's choice); "✓ Right" sends it as the viewer's mark,
"✗ Wrong" (and "Not a scene" on the blur card) stops it, keeps it out of the hints this TV sends and reports it
on this copy's fingerprint (`reportCleanStreamOwnAiWrong`): an editor's answer removes it for everyone. Before
build 267 Wrong on this TV's own AI scene only stopped it for that playback and it was still sent and shared
(Clayface: none of the editor's answers reached the server). AI scenes show on the progress bar and hide scrub pictures.
A model download that gets a web page or the wrong size is reported ("got a web page ...").
Safety flag around model load/run as for NudeNet. No picture leaves the TV.
**Remembered AI pictures (the owner's choice, December 2026).** The scored pictures within 30 s of any score
>= 0.3 are saved on the TV per title, file name and size (`PlayerRuntimeControllerCleanStreamAiSaved.kt`,
`files/cleanstream_ai_saved`, newest 200 films, once a minute and when the film stops; with the AI head
version, other versions' scores are not used; "Not a scene" ranges too). The next viewing of that copy loads
them first, so the blur from the screen is on time (`timeCleanStreamAiBlur`); switching between screen and disk
cache keeps them. The AI's scenes also go to `POST /api/hints` (`source: "ai"`, note "AI scene filter, score
N, M pictures"; the server shares only scenes of 2 or more pictures; replaces that copy's AI list) for an editor to turn into real scenes. Report: "N remembered from an earlier viewing".
**Shared AI scenes (the owner's choice, December 2026: every TV, every profile, even with the AI off).**
The AI scenes TVs send as hints come back to every TV with the skip list (`aiScenes`, each with the
refId of the copy it was seen on; `PlayerRuntimeControllerCleanStreamAiShared.kt`). Each TV places
them on its own copy: the same copy as they are, another version by subtitle timing
(`CleanStreamAligner.transformAt`), else by frame rate, else as they are when the lengths differ by
1.5 s at most; a scene that can't be placed is left out (retried every 30 s for 5 min while this
copy's timing loads). They are blurred from start to end with the margin, known ahead (adults: every
kind not allowed; children: nudity blurred, kissing/sex skipped; validation mode: nothing), and show
on the progress bar. "Not a scene" on the blur card or "✗ Wrong" on the card stops one for this
playback and sends `POST /api/ai-scenes/:id/wrong`: an editor's answer removes it for everyone, else
two TVs. Sync report: "Shared AI scenes: ...".
**Validation mode (editors, December 2026, the owner's approach A).** Settings > Nuvio Clean > Editors,
"Validation mode (editors)", whole TV, off by default, shown only with an editor key. In effect only on
adults' profiles (`skipWithButton`; `CleanStreamConfig.cleanValidating()`); children's profiles keep skipping
and blurring. Nothing is skipped or blurred (skip data confirmed or not, disputed too, AI kissing/sex/nudity);
word mutes still apply. An amber "Validation mode" tag shows top left for 3 s when the film starts and every 15 min
(the owner's request; it slides in and fades out, hidden while the controls show) and, while a scene plays, names it ("Scene: Nudity · AI", "Kissing · confirmed / marked"); the scene card is hidden
while it plays (`hidden = validating`) and after it asks ✓ Right · ✗ Wrong · ✕ as usual (answers sent and teach
the AI). AI scenes found from the screen (not the disk cache) get no card, only no blur. Sync report:
"Validation mode: ...".
**AI scenes on adults are blurred (the owner's choice, build 233: "I liked it to test what I see").** On
adults' profiles (not in validation mode, `cleanAiBlursAll()`) every AI kind not allowed (kissing, sex, nudity)
is blurred shot by shot, from the disk cache too, whether set to Skip or Ask, with the blur card; AI scenes are
never skipped or carded there (`cleanAiSceneSkips(forActions = true)` is empty). Children's profiles: AI
kissing/sex skipped, nudity blurred. Setting "AI scenes on adults' profiles" (whole TV, shown on every TV since build 257 because shared AI scenes reach TVs with the AI off, `aiBlurAll`,
default "Blur them (test mode)"): "Follow What to skip" brings back build 232's behaviour on adults: Skip
kinds skipped, Ask kinds carded ("Kissing · AI"), and AI nudity on Ask gets the "Hide it" card
(`cleanNudityAsks()`, `hideInstead`; blurred only after Hide it, `cleanAiHideScenes`).
"Test the AI alone (editors)" (Settings > Nuvio Clean > Editors, whole TV, off by default; in effect only
with the AI switch on, an editor key and an adults' profile, `cleanAiAlone()`): films play as if nobody had
marked them (the skip data's scenes are dropped in `useCleanStreamSkips`, word mutes kept), so the owner
sees only what the AI hides. Applies from the next time a film starts.
**Teaching the AI (December 2026, the owner's choices: editors only, new versions used automatically).**
On TVs with an editor key, while the AI scene filter runs, each picture's embeddings (one per square
part, one byte per number) are kept (newest 900, `cleanTeachFrames`). Examples go to `POST /api/teach`
(`CleanStreamClient.teach`; embeddings, the answer, title, file name and size; never a picture or
link): "✓ Right" on the scene card and marks with OK (kissing/nudity/sex) as that kind; "Not a scene"
on the scene card or the NudeNet AI card as "safe"; confirmed scenes of the skip data once read
("confirmed"); a clean moment every 3 min, 90 s from any scene, on films with confirmed scenes
("background"). Up to 12 pictures per moment, a second trimmed at each end (`CleanStreamSceneTeaching`,
pure Kotlin, tested; `PlayerRuntimeControllerCleanStreamTeach.kt`). The server trains a new head each
night and serves it at `GET /api/scene-head` only when it tests better; the TV checks every 6 h when the
filter starts (`CleanStreamSceneModel.refreshHead`, saved as `scene_head_trained.json`, "version 0" =
back to the first head). Sync report: "AI head ..." and "teaching: N example(s) sent".
Editors can also choose "hide from all rows (for everyone)" in the poster menu: the
title never appears in any Nuvio Clean row, even when clean ("show in the rows
again" undoes it; server `blockedTitles`); its scenes still play skipped.
Every editor decision can be undone on the admin page.

**Genuine app (the owner's choice, December 2026).** The skip server's code is private and only the
genuine app may change shared data or get the AI's trained parts. At start (background thread,
`NuvioApplication`) `CleanStreamDeviceProof` asks the server for a one-time challenge, makes an
AndroidKeyStore EC key with it (`setAttestationChallenge`) and sends the key's attestation chain to
`POST /api/device/register`; the server checks it against Google's roots, the package
`com.nuviotvclean.tv` and the release signing certificate, and gives a pass (30 days) sent as
`X-CleanStream-Token` with every skip-server request, the trained-head check and the model download.
Again every 7 days; after a failure a day later (15 min for network or server trouble). When the server answers any request with `X-CleanStream-Proof: renew` (it no longer accepts the pass, e.g. after a reset), the pass is dropped and a new one asked for at once, at most once every 15 min (`checkAnswer`, `CleanStreamProofRules.renewNow`); a model download refused that way is tried once more with the new pass, and a failed download shows the server's reason ("model file missing on the server"). TVs that can't prove it (no secure chip, not
Google-certified, old versions) keep working; with the server's admin switch on, their marks, votes,
timing fixes and AI hints are held (count for no one else). The scene model comes only from the server
(`/api/scene-model/<file>`, proven TVs and editors only; the public GitHub release `scene-model-1` was
removed after build 263 became Stable; TinyCLIP's licence is in `assets/scenes/TINYCLIP_LICENSE.txt`); a refusal shows "Not available on this TV" on the AI test setting. Sync
report: "Genuine app: proven until ... / not proven: <why>".

**Connection check.** Once a minute the app makes three tiny requests (the
internet, TMDB's picture host, the skip server). A problem seen twice in a row
shows a short note at the top for 15 s (repeated every 10 min while it lasts,
"Connection is back" once fixed); it never takes focus
(`CleanStreamConnectionCheck`, `CleanStreamConnectionNote`). Added after a VPN
silently stopped every poster loading.

**Server can't be reached.** The last skip list loaded for each title and
filter setting is saved on the TV (up to 300) and used offline ("Offline ·
Using the skips saved on this TV"). With nothing saved, the app says scenes
won't be skipped, retries for about 9 minutes, and pauses children's profiles
once until someone presses Play. 404 counts as "no scenes"; any other failure
is a failure. The sync report has a "Skips:" line.

**Testing.** Before promoting a nightly, go through
`docs/nuvio-clean-test-checklist.md` on the TV.

**App language (English / Arabic).** Asked once at the first start ("Choose your
language · اختر لغتك", `CleanStreamFirstLanguageQuestion`; Back keeps English) and
changeable in Settings > Nuvio Clean > App language. One choice
(`CleanStreamLanguage`) sets Nuvio's own app language (`app_locale`/`locale_tag`,
same as Appearance > Language), Nuvio Clean's texts (`arabic`), each profile's TMDB
information language when the profile opens (Arabic also turns TMDB information on;
`CleanStreamFirstRun.applyLanguageToProfile`) and the Nuvio Clean row names
(translated by catalog id in `AddonRepositoryImpl.applyDisplayNames`); the screen
is recreated. Each profile can have its own language: chosen in Create Profile
("Language: English / العربية") or in Settings while it is open
(`setForProfile`); opening a profile with another language switches the app and
redraws the screen (`applyForProfile`, `recreateRequests` in MainActivity). A profile
without its own language uses the first start's answer (`setDefault`), else English;
before, it kept the last profile's language. Appearance > Language also sets Nuvio
Clean's language for the open profile (`followAppLanguage`). Collection and folder
names from the server are translated when drawn (`CleanStreamTitles`, by English name;
names the viewer made stay as they are). The opening animation is drawn left to right in every
language (in Arabic the mirrored layout had moved the old welcome's curtains over the sign). Not
translated yet: Nuvio Clean's settings screen texts, Trakt list names inside folders.

**Stream screen (choosing a copy).** A ratings box under the title: MDBList's ratings
(IMDb, Rotten Tomatoes, Metacritic, Letterboxd...) only when the profile has its own
MDBList key in Settings, else TMDB's score; and the US age rating with its age
("PG-13 · 13+", `CleanStreamAgeRating`; the owner's choice: each user's own key, US
rating). "Best for this TV" (`CleanStreamBestCopy`, pure Kotlin, tested): the stream that
is the copy the scenes were marked on (same size, or same release name; server
`GET /api/copies/:id`, the app sends the file name and size, never a link, with marks
and confirmations), that this TV can show (`CleanStreamDeviceCaps`: screen size, HDR10,
Dolby Vision, 4K HEVC/AV1 decoders) and this internet can play (size / running time
against a 3 MB speed test from the server, `GET /api/speed`, kept 30 min). Too slow
beats marked. It is moved first in the list with "★ Best for this TV · reasons"; the
viewer still chooses (the owner's choice). **Turned off for now** (the owner's choice,
December 2026, after it picked a copy that froze and one whose subtitles wouldn't sync):
`BEST_FOR_THIS_TV_ENABLED = false` in `StreamScreenViewModel`; the plan to bring it back
is to let freezes and failed subtitle syncs count against a copy, shared via the server. A copy whose loading got stuck (20 s, nothing loaded
ahead) twice at the same spot is remembered on the TV (`CleanStreamStalledCopies`, name and
size only), never recommended again, and the player opens the sources list once with "This
copy keeps stopping at m:ss" (`...CleanStreamHealth.kt`). In-app updates fall back to
github.com's pages when the GitHub API answers 403/429 (60 requests an hour per home
connection; `UpdateRepository`). The update banner at the top (`app/src/full/.../updater/ui/UpdateBanner*.kt`): Up from the top
of any screen goes to its main button (its buttons sit at the right, so Up from the left had found
nothing and it took Left or Right first); its buttons are grey until focused, then the accent
colour with a ring (the Download button was always blue and looked chosen); Install asks Android
to skip its own "install this update?" screen (`USER_ACTION_NOT_REQUIRED`, Android 12+, works once
this app installed the version being replaced), because that screen focuses Cancel (December 2026).

**Schedule (side menu > Schedule, and Home's "Coming up" row).** After the "Agenda" of
`nuvio-native-legacy` (the owner's request, December 2026). Followed titles = the open
profile's Library plus shows it watched in the last 4 months (up to 120); dates from TMDB
in the profile's language: a show's next episode (or the one out in the last week, or
"not announced" / "ended"), a film's US release, then its digital (at home) date
(`CleanStreamSchedule`, rules in `CleanStreamScheduleRules`, pure Kotlin, tested). The
screen (`ui/screens/schedule/`): the focused title large on the left (episode picture,
episode, when, network, Nuvio Clean shield line), on the right a List (Out this week /
Today / Tomorrow / This week / Later / Not announced / Ended) or a Month grid. OK: Open
(goes to that episode) and "Remind me". A TV app gets no notifications while closed, so a
reminder shows in the **reminders window** (the owner's design, December 2026;
`ui/components/CleanStreamNoticeBell.kt`, replaced the Home reminder card): a small glass bell at
the top right of every screen but the player, with the number of new items. It lists reminders whose
day has come and new episodes of followed shows (the episode out in the last 3 days is kept in
`Entry.latest` after TMDB moves on), each for 3 days, with Open and ✕ (`CleanStreamScheduleRules.notices`,
reminders and closed items per profile on the TV), then "In your Schedule": the Schedule's own titles
from tomorrow on, soonest first (`CleanStreamScheduleRules.upcoming`; the owner found it empty on a day
with nothing new and asked for the Schedule itself), and "Open the Schedule · N more". It opens by itself
for 5 s each time the app comes to the screen (after the opening animation, `CleanStreamOpening.opens`),
once the Schedule has loaded and has something to show (build 271 opened while still searching, for 15 s,
too long; the owner), and for 5 s when a new item appears (a film playing: after it stops); it never takes
focus by itself. It is small (at most 330 dp wide, 4 rows, episode and day on one line). It never takes the
screen's focus: once opened for the remote, MainActivity hands the arrows, OK and Back to it
(`CleanStreamNoticeBell.handleKey`, the key-up of a used key is swallowed too) and it draws its own highlight.
Builds 271-272 moved focus into it, and Home pulled focus back to its rows whenever they refreshed (opening the
list refreshes the Schedule, so "Coming up" changed); the owner could choose nothing. nuvio-native-legacy's
reminder card reads the keys the same way. Up/Down move, Right reaches ✕ on new items, OK opens, Back closes. No button
is on every remote, so Up from the top of any screen opens it for the remote (the update banner first when
shown), and Guide / Info / Bookmark / Notifications keys do too on remotes that have one (not Menu: that is the
poster menu). TMDB gives days, not times, so an item arrives when its day comes (checked at
midnight while the app is open). **Film reminders come on the digital (at home) date** (the owner's choice, December 2026, after
nuvio-native-legacy): a followed film (every film in the profile's Library, with or without "Remind me"; the
owner after build 277) comes into the window once TMDB's digital date has come, never before and
never while only in cinemas (`CleanStreamScheduleRules.outAtHome`; the home date is the US digital date, else
the earliest digital date of any country, else a disc date, `homeDate`: after build 277 "I Play Rocky" was missed), highlighted in gold ("🎬 Released · now at home", gold
glow and border; the owner's request after build 276) for 3 days from that date or until opened or closed
(`NOTICE_DAYS`); a reminded film stays in the Schedule after its date for those days (`outAtHomeSince`). Open goes to the film and takes it out of the window (and ends any reminder), ✕ does too (`finishFilmReminder`). Builds 274-275
also asked the add-ons every 6 hours for a 4K stream (`CleanStreamFilmWatch`); the owner dropped that: "just the
date, without checking the add-ons". New-episode items show one line of the episode's story (`episodeOverview`). The window
waits while "Add the recommended add-ons?", "What to skip" or the update banner is on screen (`busy`), and a
window shown by itself steps aside when one appears. Home's "Coming up" row
(up to 14, placed after the Nuvio Clean rows, `HomeViewModelCleanSchedule.kt`).
A "My Library" row (Settings > Nuvio Clean, per profile, on by default (the owner's choice); newest
added first, up to 30; "See all" opens Library) goes next to it.
Moving between Home rows: the inherited fast scroll (`DpadFastScrollModifier`) now starts
only after 4 key repeats (a slightly long press had started it and it landed on a row of its
own choosing), the My Library row rebuilds Home only when its titles change.
Nuvio Clean rows keep their place while Home loads (the owner's idea): Home remembers, per
profile, the Nuvio Clean rows it showed once loading finished, and at the next start shows a
grey loading row (the same `PlaceholderCatalog` other rows get) for each one not there yet;
the real row replaces it in place (`HomeViewModelCleanReservedRows.kt`, Modern layout). Each
remembered row also keeps the other row it came after, so a viewer's own row order is kept
(no loading row when its place isn't on screen yet); the list is cleared once no Nuvio Clean
row shows.
"Coming up" and "My Library" are kept the same way (shown as soon as they have titles; their
loading row stays until the Schedule or the library has loaded; the owner asked for all Nuvio
Clean rows to behave like the others).

**What to skip, per profile.** Filter levels are per profile since December 2026
(`level_<category>_<profile>`, falling back to the old whole-TV `level_<category>`).
Each kind (Kissing, Sex scenes, Nudity, Violence, Strong language, Drugs and alcohol,
Frightening scenes) is **Skip** (by itself), **Ask** (the scene card, only for that kind)
or **Allow**; strong language is Mute or Allow (the owner's choice). Saved as levels plus
the card's kinds (`askKinds`, `ask_kinds_<profile>`; without a saved choice: every kind on
adults' profiles, none on children's, so older profiles behave as before). The player
skips "Skip" kinds by itself on every profile (unconfirmed ones too, as on children's) and
leaves "Ask" kinds to the card (`CleanStreamRules.asks`, scene kind from category and
severity: kissing = `sex`/`low`). Create Profile has "What to skip" (follows Family = Skip /
Adults = Ask until changed); profiles made before are asked once on Home
(`CleanStreamFilterFirstRunQuestion`, Cancel keeps their levels); the kind rows in
Settings > Nuvio Clean change it. "Allow kissing, skip sex" = Sex at Medium
(`CleanStreamFilterChoices`, pure Kotlin, tested; dialog `CleanStreamFilterDialog`).
Settings > Nuvio Clean shows one row per kind right after Nuvio Clean on/off, each
Skip / Ask / Off (strong language Mute / Off), the same choices as the dialog (the old
Off/Low/Medium/High levels are no longer shown; the owner's choice), and "How
scenes are handled" became "Who is this profile for? Family / Adults", which no longer
changes skipping (it saves the card's kinds first) and only sets the children's
protections (adult films out of the rows, pause when skips can't load, parent PIN).
The owner agreed, December 2026.
**Parent PIN:** on a children's profile (not the main one), the one-time question and the
Settings rows that weaken protection (Nuvio Clean on/off, Family / Adults, the kind
rows, subtitle muting) ask for the main profile's PIN first, on the same
dial (`CleanStreamParentPinGate`); only when the main profile has a PIN. "Later" asks again
at the next app start (the owner's choice).

**Settings layout (the owner's choice, December 2026).** Settings > Nuvio Clean is grouped under
headings: What to skip · this profile / Language, sound and Home / Helping out / Editors, and is in
English and Arabic. The inherited "Nuvio Reshaped" section is shown only in Essential mode; otherwise
its groups sit where people look for them (`reshapedGroups`, `ReshapedGroupIds` in
`NuvioReshapedSettingsContent.kt`): subtitles, scrub pictures, formats and streams in Playback; Home
and Live TV in Layout; sync in Tracking; diagnostics in Advanced.

**Settings search (the owner's request, December 2026).** "Search" is the first item of the Settings
menu (Settings still opens on the first real page). Typing lists matching settings at once, each with
its page and section ("Playback › Subtitles"); the start of the title ranks first, then the start of
any word, then text inside a word; accents, Arabic letter forms and "ال" are ignored
(`SettingsSearchMatch.kt`, tested). Choosing one opens the page, opens its collapsible section or
Reshaped group (`SettingsSearchOpenSection`), scrolls lazy pages down until the row appears
(`SettingsSearchAutoScroll`) and moves focus to it (`settingsSearchFocus`, hooked into
`SettingsToggleRow`, `SettingsActionRow`, sliders and colour rows by title). Rows on the Debrid, TMDB,
MDBList and Anime-Skip pages move to that page's row on Integrations. The list of rows is
`SettingsSearchIndex.kt`, made by `tools/make_settings_search_index.py` from the settings source:
**run it again after adding or renaming a setting** (rows whose title is worked out at run time, like
server names, are left out).

**Cast and crew pages.** Moving along the filmography, the film takes over the top of the page
(background picture, logo or name, year, age rating, rating, genres, running time, the person's
part, story; `CastDetailFilmHero.kt`, the owner's pick). The person shows first when the page opens;
leaving the row or Back brings them back. Only acting, directing and writing credits, newest first,
titles without a poster last; talk-show guest spots and "Herself" parts are left out. Actor folders in
shared collections whose list is gone show the person's films from TMDB (`loadPersonFallback`).

**About screen.** Shows the owner's contact email and the repository address (github.com/raad113/NuvioTv-Clean), the owner's request.

**Other.** Resume card "Continue / Start over". Arabic option for all Nuvio
Clean texts. An "Arabic" subtitle that isn't Arabic script (built-in tracks
only) switches once to an Arabic add-on subtitle. Among subtitles in the
preferred language, the one whose name best matches the video's release
(2160p/4K, Remux, DV, group...) is picked; the subtitle menu lists them best match
first (`rankedByRelease`). When AutoSync can't match a subtitle, the next best in
the same language is tried (up to 2 more per video) and AutoSync runs on it too (before
build 223 it was shown unsynced), and one that synced is
remembered for that film and file and chosen first next time
(`PlayerRuntimeControllerSubtitleBestMatch.kt`). Subtitle AutoSync is on by default. Every AutoSync start, message and "no match" reason (no subtitle track, couldn't read the video's
own subtitles, no fit = another version, too weak, couldn't download) goes in the sync report as "AutoSync:"
steps (after build 277 the report said nothing about why no subtitle synced). AutoSync's own INFO/WARN/ERROR lines are always kept in a short log (last 60, no
subtitle text; `AutoSyncDebugLog.briefReport`) and added at the end of the sync report as "AutoSync details"
(after build 285 AutoSync started and never finished on I Play Rocky, and nothing said why).

## Timing: how scenes are placed on the viewer's copy

1. Scenes with a **fingerprint** (`refId`: line times of the copy they were
   marked on) are aligned to this copy's fingerprint (built-in subtitle line
   times, or the shown subtitle once synced).
2. Scenes **without** a fingerprint (mostly imported VideoSkip data) are placed
   **by dialogue**: the data names swear words near each scene ("anchors"),
   which are found in the English subtitle (`CleanStreamAnchors`, with a
   whole-film straight-line fit that follows the real film speed, and local
   fits only where nearby words disagree), then the English subtitle is
   aligned to this copy. Otherwise: frame rate, then shared timing
   corrections, then the shift of the nearest placed scenes.
3. This TV's own timing adjustment is added on top (scenes without a
   fingerprint only).
4. Before the alignment finishes, the shift learned for this copy last time
   (per title and file) is used, else the shared correction.

Accuracy limit: imported scenes were marked by hand, so their own start and
end can be 1–2 s off; no sync fixes that. Editors fix such scenes by marking
them again.

The **sync report** (timer button > Send sync report) explains every step.
The owner pastes it from the admin page; read it before guessing. It shows the
selected subtitle, the sync, this copy's fingerprint, how each scene was
placed, mutes, hints, loading pauses (connection problems) and any "Error in"
lines.

## Nightly crash check (the owner's choice, December 2026)

A scheduled task starts a fresh cloud session every day at about 2 AM Pacific. It reads the crash
and error reports received since the last check from the server's read-only feed (`GET
/api/reports-feed?since=`, key `REPORTS_TOKEN`, saved as a network secret of this cloud environment,
never in chat or files), groups repeats, sets aside old versions whose problem is already fixed, reads
scrambled names with the build's code map (release asset `NuvioTv-Clean-<build>-mapping.txt`, since
build 261), finds the cause, fixes it ("fix by itself", the owner's choice), runs the local tests,
pushes to the default branch (a Nightly) and checks the build. It never promotes to Stable, never
changes the server, and changes no code when the cause isn't clear (it reports the analysis instead).
The last report time handled is kept in `docs/crash-check-state.json`. It notifies the owner only when
something was found.

## Things tried and set aside

- **Sound behind the picture (December 2026, builds 246-250)**: on every film, AI off, audio delay 0,
  no Bluetooth, under a second late. A TV restart fixed it: the TV's own sound had got stuck.
  Ask for a restart first next time. The sync report's "Playback:" line now gives the sound format,
  audio delay and output.

- **AI listening for swear words** (Reshaped's speech recognition): stage 1 is
  in the app (uses only words already heard, costs nothing) but rarely runs,
  because the speech engine stops once AutoSync succeeds. Keeping it listening
  all film was judged too heavy for TV boxes. Subtitle-based muting is the
  chosen approach.
- **Auto-skipping from hearing-impaired subtitles**: tested on real files; most
  free English subtitles have no sound notes, and the notes are vague. Kept
  only as **editor hints** (admin page "Possible scenes to check"); nothing is
  skipped because of them.

## Plans for later

- Phones (the owner's choice, December 2026: option B, the TV app made phone-friendly,
  Android only; Windows through an Android player such as BlueStacks). Step 1 done:
  landscape on non-TV devices (`MainActivity`), PIN wheel numbers and arrows tappable.
  Step 2: taps everywhere. TV buttons (tv-material) ignore touch, so on a non-TV device a
  short tap presses the deepest pressable item under the finger, found in the Compose
  semantics tree (`CleanStreamTouchTaps`, hooked in `MainActivity.dispatchTouchEvent`; Compose
  dialogs are separate windows, so every `Dialog` is `TouchDialog`, which hooks its window).
  Next steps wait for the owner's notes after trying it on a phone.
- Phone app (touch) and Windows, probably based on `DavidVamaiotu/NuvioMobile-Reshaped`
  (Kotlin Multiplatform; the owner would fork it).
- LG webOS and Samsung Tizen via `raad113/nuvio-native-legacy`.
- All on the same skip server.
- Audio description tracks as an editor-hint source (speech recognition once
  per film, opt-in), if the subtitle hints prove useful.
