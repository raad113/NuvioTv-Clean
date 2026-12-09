# Fewer Wrong AI Blurs Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Stop the AI scene filter from blurring close heads as kissing, and nudity/sex without bare body parts.

**Architecture:** Stricter kissing rules and a pure body-check function in `CleanStreamSceneRules`; a v4 prompt head built and photo-tested with the scratchpad `smtest` tools; NudeNet called on flagged pictures in the scoring path.

**Tech Stack:** Kotlin (JUnit, run locally in a standalone Gradle project and by the GitHub build), Python (head building).

**Spec:** `docs/superpowers/specs/2026-12-08-fewer-wrong-ai-blurs-design.md`

## Global Constraints

- Kissing threshold 0.6; 3 pictures per kissing scene; no single-picture kissing.
- Nudity is kept with an exposed box ≥ 0.4. Sex is kept with an exposed box ≥ 0.25 or a sex score ≥ 0.85. Otherwise the score is lowered to just under its threshold.
- NudeNet failure = keep the scores as they are.
- No picture leaves the TV.

## Review Focus

- A blur already on screen when a later picture is lowered by the body check must lift as usual (the same blurSpans path).
- Saved pictures scored by v3 must not load under v4 (head tag check).
- Pictures read from the disk cache and from the screen must both pass the body check.
- A slow NudeNet (several seconds) must not stall the screen loop beyond one check.
- Kissing pictures exactly at 0.6 count (>=).

---

### Task 1: Rules (`CleanStreamSceneRules`)
- [ ] Tests in `CleanStreamSceneRulesTest`: `twoKissingPicturesAreNotAScene` (2 at 0.7, 2 s apart → no scene); `threeKissingPicturesAreAScene` (3 at 0.7 → one KISSING scene); `kissingUnderNewThresholdIsIgnored` (3 at 0.55 → none); `oneStrongSexPictureStillCounts` (1 sex 0.8 → SEX scene); `bodyCheckLowersNudityWithoutBareParts`, `bodyCheckKeepsNudityWithBarePart` (box 0.5), `bodyCheckKeepsVerySureSex` (sex 0.9, no boxes). Update existing tests that relied on 2-picture kissing.
- [ ] Implement: `THRESHOLDS[KISSING] = 0.60f`, `const val KISSING_MIN_PICTURES = 3`, the single-picture rule not applied to kissing, and `fun bodyCheck(scores: Map<AiSceneKind, Float>, boxes: List<AiBox>): Map<AiSceneKind, Float>`.
- [ ] Run the local Gradle tests; all pass.

### Task 2: Head v4
- [ ] Add the candidate safe prompts to `smtest/p6.json`, build `h6.json`, and compare it with `h5.json` using `eval.py` on `img/`. Keep only prompts that leave kisses and nude paintings scoring as before.
- [ ] Copy the result to `assets/scenes/scene_head_4.json` (delete `scene_head_3.json`), set `BUILT_IN_HEAD`/`firstHeadName` to 4, update `tools/make_scene_model.py` PROMPTS, and update the server's `src/community/sceneHeadPrompts.json`.

### Task 3: Body check in the app
- [ ] In `PlayerRuntimeControllerCleanStreamAiScenes.kt`, after scoring a picture (screen and disk cache), when nudity ≥ its threshold or sex ≥ its threshold, run `CleanStreamNudeNet.detectTiled` on the same bitmap and apply `bodyCheck`. Count the pictures cleared, and add "N picture(s) cleared by the body check" to `cleanAiScenesSummary`.
- [ ] Update CLAUDE.md, commit both repos, push, check the build (`e: file://`).
