# AI Scene Hints Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** While an editor plays a film, the TV checks the picture every 3 s with NudeNet and sends likely nudity, sex and kissing to the server as hints for editors to confirm.

**Architecture:** Pure-Kotlin rules (`CleanStreamAiHintRules`) turn per-frame detections into merged hints; an Android part grabs frames with `PixelCopy` and runs NudeNet 320n through ONNX Runtime; the player sends results through the existing `POST /api/hints/:imdbId` with `source: "ai"`, which the server stores beside (not over) subtitle hints.

**Tech Stack:** Kotlin, ONNX Runtime Android (`com.microsoft.onnxruntime:onnxruntime-android:1.17.3`), NudeNet 320n ONNX (AGPL-3.0, from the `nudenet` 3.4.2 wheel), Node/Express server.

**Spec:** `docs/superpowers/specs/2026-12-02-ai-scene-hints-design.md`

## Global Constraints

- Nothing is ever skipped because of the AI.
- Runs only with an editor key AND the setting "Find possible scenes with AI (editors)" on; off by default.
- No pictures leave the TV: only times, kinds and the copy's fingerprint.
- Frame every 3 s while playing, scaled to 320 px; not while paused or during a skip.
- Nudity: exposed breast/genitalia/buttocks score >= 0.5 on 2 of 3 frames in a row.
- Sex: nudity as above with >= 2 faces.
- Kissing: 2 faces each >= 6 % of frame width, boxes overlapping or within 2 % of the frame width, on 2 frames in a row, no nudity.
- Errors never stop playback: try/catch, `CrashRecorder.recordHandled`.
- Avoid `Pattern.UNICODE_CHARACTER_CLASS` (Android regex).

## Review Focus

- A slow TV box: one detection must not start while the previous one runs (skip the frame instead).
- The editor seeks backwards: frames are keyed by position, so rules must sort by time and not merge across a gap > 9 s.
- mpv engine or no video surface: frame grab returns null, nothing is reported, no crash.
- The same copy sends subtitle hints and AI hints: neither replaces the other on the server.
- Model fails to load (missing asset, unsupported device): feature turns itself off for the session with one sync-report line.

---

### Task 1: Server keeps AI hints beside subtitle hints, and knows "nudity"

**Files:**
- Modify: `/home/user/stremio-cleanstream/src/api/routes.js` (HINT_KINDS ~1042, POST /hints ~1050-1080)
- Modify: `/home/user/stremio-cleanstream/src/admin/adminPage.js` (hint label ~252, accept ~284)
- Test: `/home/user/stremio-cleanstream/test/hints.test.js`

**Interfaces:**
- Produces: `POST /api/hints/:imdbId` body `{ ref, hints: [{startMs,endMs,kind,notes}], source?: "ai"|"subtitle" }`; kinds `kissing|sex|nudity|other`. Stored entries `{ refId, source, hints, updatedAt }`; a post replaces only the entry with the same `refId` AND `source` (missing source = `"subtitle"`).

- [ ] **Step 1: Write the failing test** `test/hints.test.js`: extract the replace rule as `mergeHintEntries(stored, entry)` exported from a new `src/community/hints.js`; assert that merging `{refId:'r1',source:'ai'}` into `[{refId:'r1',source:'subtitle'}]` keeps both, and merging `{refId:'r1',source:'ai'}` into `[{refId:'r1',source:'ai'}]` keeps one (the new one, first).
- [ ] **Step 2: Run** `npm test` → FAIL (module missing).
- [ ] **Step 3: Implement** `mergeHintEntries(stored: object[], entry: object): object[]` in `src/community/hints.js`; use it in the route; add `'nudity'` to `HINT_KINDS`; accept `source` only as `'ai'` else `'subtitle'`; notes for AI hints are `['AI']`.
- [ ] **Step 4: Admin page:** label `nudity` as `nudity?`, add `AI` tag when `source === 'ai'`; accepting a nudity hint creates category `nudity`, severity `medium`. Run the admin parse check from CLAUDE.md.
- [ ] **Step 5: Run** `npm test` → all pass. **Commit** "Hints: AI hints kept beside subtitle hints; nudity kind".

### Task 2: Pure rules turn detections into hints

**Files:**
- Create: `app/src/main/java/com/nuvio/tv/core/cleanstream/CleanStreamAiHintRules.kt` (no Android imports)
- Test: `app/src/test/java/com/nuvio/tv/core/cleanstream/CleanStreamAiHintRulesTest.kt`

**Interfaces:**
- Produces:
  - `data class AiBox(val label: String, val score: Float, val x: Float, val y: Float, val w: Float, val h: Float)` (fractions of the frame, 0..1)
  - `data class AiFrame(val positionMs: Long, val boxes: List<AiBox>)`
  - `enum class AiFrameKind { NUDITY, SEX, KISSING, NONE }`
  - `object CleanStreamAiHintRules { fun classify(frame: AiFrame): AiFrameKind; fun hints(frames: List<AiFrame>): List<CleanStreamSoundNotes.Hint> }` — hint kinds `"nudity"`, `"sex"`, `"kissing"`, notes `listOf("AI")`.
- NudeNet labels used: exposed `FEMALE_BREAST_EXPOSED`, `FEMALE_GENITALIA_EXPOSED`, `MALE_GENITALIA_EXPOSED`, `BUTTOCKS_EXPOSED`, `ANUS_EXPOSED`; faces `FACE_FEMALE`, `FACE_MALE`.

- [ ] **Step 1: Write failing tests:** `exposedBreastIsNudity` (one box 0.7 → NUDITY); `lowScoreIsNothing` (0.3 → NONE); `nudityWithTwoFacesIsSex`; `twoCloseFacesAreKissing` (faces w=0.1 at x=0.40 and x=0.49 → KISSING); `twoFarFacesAreNothing` (x=0.1 and x=0.7 → NONE); `hintsNeedTwoOfThree` (frames NUDITY, NONE, NUDITY at 0/3/6 s → one nudity hint 0–6 s; a single NUDITY frame → no hint); `gapSplitsHints` (NUDITY at 0,3 s and 20,23 s → two hints); `unsortedFramesAreSorted`.
- [ ] **Step 2: Run** locally in `/tmp/claude-0/kt` (copy both files, `gradle test -q --offline`) → FAIL.
- [ ] **Step 3: Implement.** Kissing proximity: horizontal gap between the two face boxes <= 0.02 (negative = overlap) and vertical centres within 0.15. Merge consecutive same-kind frames no more than 9 s apart; a run qualifies with >= 2 frames of that kind among any 3 consecutive frames; hint = first to last qualifying frame + 3 s.
- [ ] **Step 4: Run** tests → PASS. **Commit** "AI hint rules (pure Kotlin)".

### Task 3: NudeNet on the TV

**Files:**
- Create: `app/src/main/assets/nudenet/320n.onnx` (from the wheel, unchanged) and `app/src/main/assets/nudenet/LICENSE` (NudeNet's AGPL-3.0 text)
- Create: `app/src/main/java/com/nuvio/tv/core/cleanstream/CleanStreamNudeNet.kt`
- Modify: `app/build.gradle.kts` (dependency `com.microsoft.onnxruntime:onnxruntime-android:1.17.3`; `androidResources { noCompress += "onnx" }`)

**Interfaces:**
- Consumes: `AiBox` (Task 2).
- Produces: `object CleanStreamNudeNet { fun detect(context: Context, bitmap: Bitmap): List<AiBox>? }` — null when the model can't run (then callers stop for the session).

- [ ] **Step 1: Implement** loading once (`OrtEnvironment`, session from asset bytes), preprocessing to the model's input (320x320 RGB float, letterboxed, /255, NCHW, input name read from the session), and decoding YOLOv8 output `[1, 22, 2100]` (4 box values + 18 class scores, labels in NudeNet's order from `nudenet.py`), score >= 0.25, NMS IoU 0.45, boxes converted back to frame fractions. All wrapped in runCatching.
- [ ] **Step 2: Verify** the label order and output shape against `nudenet.py` in the wheel (`/tmp/claude-0/.../scratchpad/nn/x/nudenet/nudenet.py`) and check the decode with Python `onnxruntime` on one test image if available; note the result in the commit message.
- [ ] **Step 3: Push** and check the build compiles (grep `e: file://`). **Commit** "NudeNet detector (ONNX Runtime)".

### Task 4: Grab frames while an editor plays, send hints

**Files:**
- Create: `app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeControllerCleanStreamAiHints.kt`
- Modify: `PlayerRuntimeControllerCleanStream.kt` (call from the tick, after `checkCleanStreamFinish`)
- Modify: `core/cleanstream/CleanStream.kt` (setting `aiHintsEnabled`, default false, with setter)
- Modify: `ui/screens/settings/CleanStreamSettingsScreen.kt` (toggle shown only with an editor key: "Find possible scenes with AI (editors)" / "البحث عن مشاهد محتملة بالذكاء الاصطناعي (للمحررين)")
- Modify: `PlayerRuntimeController.kt` (state: last grab time, busy flag, frames list, disabled flag)

**Interfaces:**
- Consumes: `CleanStreamNudeNet.detect`, `CleanStreamAiHintRules.hints`, `CleanStreamClient.sendHints(serverUrl, contentId, hints, ref, source = "ai")` (add the `source` parameter, default `"subtitle"`), `cleanLocalRef` fingerprint.
- Produces: `internal fun PlayerRuntimeController.checkCleanStreamAiHints(positionMs: Long)`.

- [ ] **Step 1: Implement frame grab** `grabVideoFrame(): Bitmap?` with `PixelCopy.request(surfaceView, bitmap, listener, mainHandler)` on the ExoPlayer SurfaceView (`resolveVideoSurfaceView`), bitmap 320 px wide keeping aspect; mpv or no surface → null.
- [ ] **Step 2: Implement the tick:** only with editor key + setting + playing + not inside a skip; every 3 s; skip if busy; detect on `Dispatchers.Default`; append `AiFrame`; every 60 s and when playback stops, compute hints and send the new ones (keep sent ranges to avoid repeats); sync-report line `AI hints: N checks, N nudity, N sex, N kissing`.
- [ ] **Step 3: Push**, check the build, **commit** "AI scene hints while editors watch".

### Task 5: Notes

- [ ] Update both CLAUDE.md files (feature, setting, server storage by source) and the test checklist (section 9: turn on the setting, play a film with a known scene, check "Possible scenes to check"). **Commit** with `[skip ci]` if nothing else changes.
