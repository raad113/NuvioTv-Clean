# Shorter Word Mutes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Mute about a second around each swear word in a subtitle line instead of the whole line.

**Architecture:** `SubtitleProfanity.findMutes` places each match by its share of the line's visible text and returns one padded mute per word, clamped to the line. All callers already go through it.

**Tech Stack:** Kotlin, JUnit 4 (`app/src/test`), run by the GitHub build ("Unit tests (CleanStream)"; no Android SDK in the cloud session).

**Spec:** `docs/superpowers/specs/2026-12-08-shorter-word-mutes-design.md`

## Global Constraints

- Padding of 400 ms before and after the word; a mute is at least 700 ms long; it never leaves its line.
- Lines of 2 s or less are muted whole.
- Mutes that touch or overlap are merged.
- No `UNICODE_CHARACTER_CLASS` / `(?U)` (Android's regex refuses it).
- Skip-data word mutes are unchanged.

## Review Focus

- A line with two speakers ("- Hi. - Fuck off.") puts the word in the second half: the mute must fall late in the line.
- A word hidden with stars ("f***ing") is matched by the star pattern; its mute must cover the match's position like any other word.
- Arabic text (right-to-left) is still placed by character order, which is the spoken order.
- A line whose text is only the swear word must give a mute over the whole short span, never an empty or negative one.
- Existing callers that map mute times through a subtitle sync (`map(m.startMs)`) must still get times inside the line.

---

### Task 1: Per-word mutes in `findMutes`

**Files:**
- Modify: `app/src/main/java/com/nuvio/tv/core/cleanstream/SubtitleProfanity.kt` (`findMutes`, new constants)
- Modify: `app/src/main/java/com/nuvio/tv/ui/screens/player/PlayerRuntimeControllerCleanStream.kt` (sync report "Mutes:" line gives the average mute length)
- Test: `app/src/test/java/com/nuvio/tv/core/cleanstream/SubtitleProfanityTest.kt`

**Interfaces:**
- Produces: `SubtitleProfanity.findMutes(cues: List<Cue>, extraWords: String): List<CleanSkip>` (unchanged signature; now one entry per word or merged group) and constants `WORD_PAD_MS = 400L`, `MIN_WORD_MUTE_MS = 700L`, `WHOLE_LINE_MAX_MS = 2_000L`.

- [ ] **Step 1: Write the failing tests** in `SubtitleProfanityTest`:
  - `wordAtEndOfLongLineIsMutedNearTheEnd`: cue 0-5000 "Well, I have to say that was really fucking good" gives one mute with `startMs >= 3_000` and `endMs <= 5_000`.
  - `twoWordsFarApartGiveTwoMutes`: cue 0-6000 "Shit, I told you this a hundred times already, you bastard" gives 2 mutes.
  - `shortLineIsMutedWhole`: cue 1000-2800 "Oh shit, run!" gives one mute 1000-2800.
  - `mutesStayInsideTheirLine`: for every mute from the above cues, `startMs >= cue.startMs && endMs <= cue.endMs && endMs - startMs >= 700`.
  - `onlyTheWordIsALongLine`: cue 0-3000 "Fuck!" gives one mute inside 0-3000 at least 700 ms long.
  - Keep the existing tests unchanged (their lines are 2 s or shorter).
- [ ] **Step 2: Implement.** In `findMutes`, for each cue: `clean(text)` collapsed to single spaces is the visible text; if `endMs - startMs <= WHOLE_LINE_MAX_MS`, return the whole cue as before. Otherwise, for each regex match, `from = start + dur * m.start() / len` and `to = start + dur * m.end() / len`, padded by `WORD_PAD_MS` and widened to `MIN_WORD_MUTE_MS` around its middle, then clamped to the cue. Merge overlapping mutes in the cue. Label stays "Strong language", channel "audio".
- [ ] **Step 3: Sync report.** Where `cleanDiag("Mutes: ... from the shown subtitle ...")` is logged, append `avg N.N s` (the mean of `endMs - startMs`) when the list is not empty.
- [ ] **Step 4: Push and check the build.** Push to `ccr-ec2cc868-lz49fa`. Expected: the "Unit tests (CleanStream)" step passes, and no `e: file://` appears in the log.
- [ ] **Step 5: Update CLAUDE.md** ("Muting" paragraph: one mute per word, placed by its position in the line) and commit with the code.
