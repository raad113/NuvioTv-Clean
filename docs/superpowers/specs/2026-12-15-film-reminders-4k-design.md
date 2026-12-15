# Film reminders by a real 4K stream, episode story line, waiting behind pop-ups

Approved by the owner on 15 December 2026 (option 2 for HD).

## Why
A film's digital date often comes before any add-on has a stream, so "Out at home today" was
sometimes not true. nuvio-native-legacy asks the add-ons instead; the owner wants that, but in 4K.

## What the viewer sees
- A film with "Remind me" stays in the Schedule until it can be watched. Every 6 hours, while the
  app is open and no film is playing, the TV asks the installed add-ons (stream add-ons only, not
  local plugins) for that film. A stream whose name says 2160p / 4K / UHD = "Now available in 4K".
  Streams without 4K start a 14-day clock; after 14 days still without 4K = "Now available in HD".
- The reminders window lists it as a new item ("Now available in 4K"), and opens for 5 s as for any
  new item. Open goes to the film and removes the reminder; ✕ also removes it.
- Film reminders no longer appear on their TMDB date; only the stream check brings them.
- New-episode items get one line of the episode's story (episode overview only, 1 line).
- The window does not open while the "Add the recommended add-ons?" question, the "What to skip"
  question or the update banner is on screen; it opens once they are gone.

## Approaches
1. Full stream search (`getStreamsFromAllAddons`): includes local plugins and server sources;
   heavy for a background check. Not chosen.
2. Ask each stream add-on directly (`getStreamsFromAddon`, 20 s each). Chosen: light, add-ons only,
   as the legacy app.

## Rules (pure, `CleanStreamScheduleRules`, tested)
- `streamHeight(text)` reuses `CleanStreamBestCopy.describe`.
- `filmCheck(prev, bestHeight, anyStream, now)`: 4K found -> UHD; any stream -> HD clock starts,
  HD after `HD_WAIT_MS` (14 days); a found result stays.
- `notices(..., available)`: reminded films only when `available` has them, with no day limit.
- `outAtHomeSince(releases)`: date kept for a reminded film TMDB already counts as out at home.

## Change after build 275 (the owner)
"Just number 1 without checking the add-ons": a reminded film comes on its digital (at home) date,
never before, and the add-ons are not asked. `CleanStreamFilmWatch`, `filmCheck` and the 4K/HD rules
were removed. The story line and waiting behind pop-ups stay.
