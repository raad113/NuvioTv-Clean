# AI scene hints for editors (nudity, sex, kissing)

## Why
The owner wants scenes found without waiting for community marks. AI can't be
trusted to skip on its own, but it can point editors at likely scenes, so they
mark films faster. Approved by the owner on 2 December 2026 ("yes and try for sex
and kissing as well").

## Goals
- While an **editor** plays a film, the TV checks the picture every few seconds
  and reports likely **nudity**, **sex** and **kissing** to the server as hints.
- Hints appear on the admin page under "Possible scenes to check" (the existing
  hints list), with their kind and time, for an editor to confirm or dismiss.

## Non-goals / anti-goals
- Nothing is ever skipped because of the AI.
- Never runs on normal viewers' TVs (speed, battery, privacy). Editors only, with
  a setting that is off by default.
- No pictures leave the TV: only times and kinds are sent.

## Approach (chosen)
- Detector: **NudeNet 320n** (AGPL-3.0, 12 MB ONNX, from the `nudenet` 3.4.2 wheel;
  its package metadata says MIT, but its licence files are AGPL-3.0, which GPL-3.0
  section 13 allows combining with; the AGPL text ships with the model),
  run with **ONNX Runtime for Android**. It finds exposed and covered body parts
  and male/female **faces**.
- Frames: the frame on screen, copied with Android's `PixelCopy` from the video
  surface (ExoPlayer's SurfaceView; mpv's surface view), every 3 s while playing,
  scaled to 320 px. Skipped while paused or while a scene is being skipped.
- Rules (first version, tuned later with real films):
  - **Nudity:** exposed breast/genitalia/buttocks with score >= 0.5 on 2 of 3
    frames in a row.
  - **Sex:** nudity as above with two or more faces, or exposed parts plus
    covered parts of two people.
  - **Kissing:** two faces, each at least 6 % of the frame's width, whose boxes
    overlap or nearly touch, on 2 frames in a row; no nudity.
  - Neighbouring hits of the same kind merge into one hint (start, end).
- Sent with the existing `POST /api/hints/:imdbId` (kinds `nudity`, `sex`,
  `kissing`, source `ai`), placed on this copy's fingerprint like subtitle hints.
- Sync report lines: "AI hints: N checks, N nudity, N sex, N kissing".

Approaches set aside: a CLIP-style "is this kissing" model (100+ MB, too slow on
TV boxes); checking on the server (it never has the video).

## Constraints
- No Android SDK in the cloud: the build compiles it; rules are pure Kotlin and
  tested locally (`CleanStreamAiHintRules`).
- The model ships inside the app (assets), adding about 12 MB plus ONNX Runtime.
- Must never crash playback: every step in try/catch, CrashRecorder on errors.

## Left to the builder
Exact thresholds, frame interval on slow boxes, the setting's wording.
