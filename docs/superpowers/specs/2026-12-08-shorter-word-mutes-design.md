# Shorter word mutes from subtitles

## Why

The owner says muting silences too much: one swear word should mute one or two words, not a whole
stretch of dialogue. Today a subtitle line that contains a swear word is muted from the moment the
line appears until it disappears, plus 250 ms on each side (`SubtitleProfanity.findMutes`,
`SUBTITLE_MUTE_PAD_MS`). A line often lasts 3-6 s and can hold two sentences, so one word mutes the
whole line.

## Goal

Mute only the part of the line where the word is spoken, about a second around it.

Anti-goal: letting the swear word be heard. When the guess is unsure (a short line), mute the whole
line as before.

## Approaches

1. **Place the word by its position in the text (chosen).** Speech runs at a fairly steady pace,
   so a word that starts halfway through the line's text is spoken about halfway through the
   line's time. This is light and works for every film and TV.
2. **Listen to the audio for the exact word.** This is precise, but speech recognition all film long
   was judged too heavy for TV boxes earlier ("Things tried and set aside").
3. **Shorten only the padding.** This is simple, but the whole line is still muted.

The owner picked 1 (8 December 2026).

## Design

- `SubtitleProfanity.findMutes` returns one mute per swear word instead of one per line. The
  word's share of the line's visible text (formatting removed, as for matching) gives its start and
  end within the line's time.
- Each mute is padded by 400 ms before and after the word. It is at least 700 ms long, and it never
  goes outside the line.
- Lines of 2 s or less are muted whole, because a guess inside them gains little and risks the word.
- Words whose mutes touch or overlap become one mute.
- All three subtitle sources use it, because they all call `findMutes`: the shown subtitle, the
  English subtitle placed on this copy, and the video's own subtitle tracks. The speech-sync mutes
  (`...AiMute.kt`) go through it as well.
- Word mutes from the skip data are marked by hand and are not changed.
- The sync report's "Mutes:" lines also give the average mute length.

## Left to the builder

Exact padding values may be tuned after tests. They are set as named constants in
`SubtitleProfanity`.

## Testing

Unit tests in `SubtitleProfanityTest`: a word at the end of a 5 s line is muted near the end only; two
words far apart in one line give two mutes; a short line is muted whole; mutes never leave their line.
