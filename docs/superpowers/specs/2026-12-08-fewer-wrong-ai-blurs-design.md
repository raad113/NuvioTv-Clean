# Fewer wrong AI blurs

## Why

The AI scene filter sometimes blurs two heads that are simply close together (talking, hugging,
whispering) as kissing, and bare chests, swimwear or dark bedroom shots as nudity or sex. The owner's
rule (8 December 2026): **a wrong blur on an innocent moment is worse than a missed kiss.** When the
AI is unsure, it must not blur. On children's profiles an AI kissing or sex scene is skipped, so a
wrong guess there jumps the film.

## Goals

- Kissing is flagged only when the pictures clearly and steadily show a kiss.
- Nudity and sex are flagged only when a second model confirms bare body parts.

Non-goals: catching more real scenes, and changing how a flagged scene is blurred, skipped or carded.

## Approaches

1. **Stricter rules and better comparisons (chosen).** Raise the bar for kissing, require several
   pictures in a row, and add "close but not kissing" descriptions to the head.
2. **Second check by NudeNet for nudity and sex (chosen, with 1).** NudeNet is already in the app.
   It is poor at faces in profile, so it doesn't help with kissing.
3. **The TV remembers "Not a scene" pictures at once.** Left for later. It only helps after a mistake
   was already corrected.

The owner picked 1 and 2 together.

## Design

### Kissing (rules, `CleanStreamSceneRules`, pure Kotlin)
- Kissing threshold 0.5 → **0.6**.
- A kissing scene needs **3 pictures over the threshold** within one run (pictures at most `JOIN_MS`
  apart). A single strong picture is no longer enough for kissing (the single-picture rule stays for
  sex, and for nudity at 0.95).
- `blurSpans` uses the same threshold, so the blur follows.
- Cost, accepted by the owner: a kiss of a second or two may be missed.

### Better comparisons (head v4)
- New "safe" descriptions of faces close together without a kiss (e.g. two people whispering,
  foreheads touching, cheek to cheek in a hug, arguing face to face, a man and a woman looking into
  each other's eyes). Each is kept only if, on the test photos (`smtest`), real kisses keep their
  kissing score and nude paintings keep their nudity score, as was done for v3.
- Built into the app as `assets/scenes/scene_head_4.json` (`firstHeadName "4"`). The server's
  `sceneHeadPrompts.json` gets the same file. Saved AI pictures scored by v3 are not used (as before).

### Body check for nudity and sex (NudeNet)
- When a picture scores over the threshold for nudity or sex, the same (brightened) picture is checked
  with NudeNet (`CleanStreamNudeNet.detectTiled`) on the AI thread before the scores are kept.
- **Nudity** stays only if NudeNet finds an exposed body part at **0.4** or more.
- **Sex** stays if NudeNet finds an exposed part at **0.25** or more, or if the sex score is **0.85**
  or more. Sex under the sheets shows no bare parts, so a very sure sex score still counts.
- Otherwise, that picture's nudity or sex score is lowered to just under its threshold (it counts as
  clean for that kind). Saved pictures keep the lowered score.
- From the screen, the blur waits for the check (about a second later on real nudity). From the disk
  cache, the check happens ahead of the screen, so there is no delay.
- If NudeNet can't run (its safety flag, a load error), the picture is kept as scored (no change from
  today).

### Report
"AI filter: N nudity/sex picture(s) cleared by the body check" and the head version ("v4").

## Left to the builder
- The exact wording of the new safe descriptions, chosen by the photo test.
- Where the body check sits in the scoring path, as long as both the screen and the disk-cache paths
  use it.

## Testing
- `CleanStreamSceneRulesTest`: 2 kissing pictures at 0.7 give no scene; 3 give a scene; 3 at 0.55 give
  none; one sex picture at 0.8 still gives a scene.
- A pure function for the body check (`CleanStreamSceneRules.bodyCheck(scores, boxes)`), tested:
  nudity is lowered with no exposed box; kept with one at 0.5; sex is kept at 0.9 without boxes.
- Photo test of head v4 against v3 (scores in the commit message).
