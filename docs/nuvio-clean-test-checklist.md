# Nuvio Clean test checklist

Go through this list on the TV before you make a Nightly build Stable
("Promote to stable"). Each check says what to do with the remote and what
you should see. If something goes wrong, open the timer button in the player
and choose **Send sync report**, then note which check failed.

You need two profiles: one adult profile ("skip with a button") and one
children's profile ("skip by itself"). Use a film that you know has flagged
scenes. One with two scenes close together is best.

## 1. Install and start

1. Install the new Nightly with the Downloader app, or update it from the
   app's update screen (Nightly channel).
2. Open the app and check that the version number (in Settings) matches
   the build you want to test (1.0.<build number>).
3. Open Settings > Nuvio Clean and check that the settings you had before
   are still there.
4. **Reminders window:** a small bell should sit at the top right of Home
   (not while a film plays). If a followed show has a new episode or a
   reminder's day has come, the list under the bell should open by itself
   for about 5 seconds after the opening animation, then shrink back to
   the bell. Press Up from the top row of Home: the list should open with
   the first title lit. Up and Down move inside the list (never to the rows
   behind it), Right reaches ✕ on new items, OK opens the lit title or
   "Open the Schedule", and Back closes the list.
5. **Film reminder in 4K:** in the Schedule, turn on "Remind me" for a film
   that is already out at home and that your add-ons have in 4K. About a
   minute after the app opens, the list should say "Now available
   in 4K" for it. OK should open the film, and the reminder should be gone
   from the Schedule afterwards. A reminded film whose digital
   release date is still ahead should not show "Now available", even if
   your add-ons already list it. New-episode items should show one line of
   the story. If "Add the recommended add-ons?" or the update banner is on
   screen, the list should wait until it is gone.

## 2. Children's profile: scenes are skipped by themselves

1. Switch to the children's profile and start the test film.
2. When the film starts, a short notice should say how many scenes will be
   skipped.
3. Let it play up to a flagged scene. The film should jump past it, and a
   short "Skipped a scene" notice should appear. No scene card should appear,
   and there should be no way to go back.
4. **Scenes close together:** at a spot where two scenes follow each other,
   the app should jump past both at once. You should not see any part of the
   second scene.
5. **A swear word inside a scene:** where a scene also has strong language,
   the scene should still be skipped, not only muted.
6. Rewind to just before a scene you already passed.
   When it plays again, it should be skipped again.
7. **Scrub pictures:** pause, then hold Left or Right to move along the
   timeline across a flagged scene. The small pictures above the bar should
   show a grey "Hidden scene" tile for every moment inside the scene, never a
   picture from it.

8. **Rows:** on the children's profile, the CleanStream rows should not list
   films with strong sexual content (for example 365 Days). On the adult
   profile they are still there.

## 3. Adult profile: the scene card

1. Switch to the adult profile and start the same film.
2. When a scene starts, a card should appear at the bottom right with
   **Skip · Don't skip · ✕**. Left and Right move between the buttons, OK
   presses, and Back closes the card.
3. Press **Skip**. The film should jump past the scene. For about 6 seconds
   the card should show **↩ Go back · ✗ Wrong · ✕**. The film should land a
   moment after the scene ends, and if another scene starts straight after,
   it should be skipped too. Press **Go back** once and check that it returns
   to the start of the scene.
4. At the next scene, press **Don't skip** and let it play. When it ends, the
   card should show **✓ Right · ✗ Wrong · ✕** for about 15 seconds.
5. Press **Wrong**. It should ask "Not a scene / Wrong time". Choose **Wrong
   time** and check that the timing panel opens. Press Back to close it.
6. **Scrub pictures:** scrub across a flagged scene. The pictures should show
   "Hidden scene" there, as on the children's profile.
7. **A swear word inside a scene:** while the card is showing for a scene that
   also has strong language, the swear word should still be muted.

## 4. Muting strong language

1. Turn on English subtitles and play a part of the film with swear words.
   The sound should go quiet for just the swear word and come back straight
   after.
2. Play a part where the subtitle hides a swear word with stars (for example
   "f\*\*\*"). It should be muted too.
3. Turn subtitles off and play a part with swear words again. They should
   still be muted, because the app uses an English subtitle in the
   background. This can take a minute after the film starts.
4. If you use a soundbar with passthrough turned on, the app should tell you
   once that muting doesn't work with passthrough.

## 5. Marking a missed scene

1. On the adult profile, hold OK during a quiet part of the film. A red
   "Marking" tag should appear.
2. Wait a few seconds and press OK. A list should appear: Kissing, Nudity,
   Sex, Violence, Language.
3. Choose **Cancel**. It should say "Cancelled. Nothing was shared."
4. Mark again and this time don't choose anything. After about 10 seconds it
   should be sent as Kissing, and a "Shared ✓" notice should appear.
5. Remove that test mark afterwards on the admin page.

## 6. No internet

1. Play the test film once while online, then stop it.
2. Unplug the network cable or turn Wi-Fi off on the TV box.
3. Start the same film again. It should say "Offline · Using the skips saved
   on this TV" and still skip the scenes.
4. Start a film you have never played before, still offline:
   - On the adult profile it should say that the skips couldn't be loaded
     and that scenes won't be skipped.
   - On the children's profile it should say the same and pause the film.
     It should only play after you press Play.
5. Turn the internet back on while that film is open. Within a few minutes
   a "Skips loaded" notice should appear.

## 7. Profile PIN

1. Open the profile screen and pick a profile that has a PIN.
2. **No keyboard should open.** The four boxes show only lines, and a round
   wheel under them shows the numbers **1 2 3**.
3. Press ▼ to see 4 5 6, again for 7 8 9 (with 0 shown under it). ▲ goes
   back up.
4. On a row, ◄ enters the left number, OK the middle one, ► the right one.
   On the 7 8 9 row, ▼ enters 0. The box gets a dot. Nothing on the screen
   shows which number was entered.
5. Press Back once: it deletes the last number. With none entered, Back
   closes the lock.
6. After the fourth number, the profile should open (or say the PIN is
   wrong and clear the boxes).
7. Set a new PIN the same way. It asks for it twice.

## 8. Other things to check

0. **Chosen artwork (editor key needed):** hold OK on a poster and choose
   "change poster (for everyone)". Pick another picture: the poster changes,
   also in other rows and on the details page. "Change background" does the
   same for the backdrop; "original pictures" brings back the originals.

0. **Progress bar:** on a film with flagged scenes, bring up the controls. Red
   stretches mark the scenes and small yellow marks the muted words, with
   "Nuvio Clean · N scenes · N muted words" above the bar.

0. **Starter add-ons** (needs at least one on the admin page): on a profile
   that was never asked, Home asks "Add the recommended add-ons?". "Add them"
   adds them (Settings > Add-ons); after a restart or an update it is not
   asked again.

0. **New rows:** after an update, force-stop the app once (Android Settings >
   Apps > Nuvio Clean > Force stop) and open it again. The "CleanStream"
   collection should have a "Marked, Not Confirmed Yet" folder, and the home
   screen a "CleanStream - Marked, not confirmed yet" row.

1. **Resume:** stop a film partway, then open it again. The card should offer
   **Continue / Start over**, and both should work.
2. **Arabic:** switch the Nuvio Clean language to Arabic. The notices and the
   scene card should be in Arabic. Switch back afterwards.
3. **Arabic subtitle:** pick an "Arabic" subtitle that is really in another
   language. The app should switch once to a real Arabic subtitle.
4. **Home screen:** the Nuvio Clean rows should be at the top (if that setting
   is on), and edited films should show the shield on their poster.
5. **Sync report:** in the player, press the timer button and choose **Send
   sync report**. Check that it arrives on the admin page and has a "Skips:"
   line.

## 9. Added in December 2026

1. **Opening animation:** open the app. The play logo's outline traces round in
   light and fills, "nuvio clean" rises under it, a light sweeps across, "Made with
   ♥ by Raad" shows at the bottom, then it zooms away (about 3.5 s) with the chosen
   sound (Settings > Nuvio Clean > Opening sound: Shimmer, Chime, Off; pressing the
   row plays it). Press Home on the remote and open the app again: it plays again.
   Any button skips it and does nothing else. Play a film in an outside player and
   come back: no opening. A correct PIN goes straight into the app (no curtains).
   Settings > Nuvio Clean > Opening animation Off: nothing plays.
2. **New profile:** create one. It asks "Who is this profile for?" (Family /
   Adults). The picture picker starts with Cute animals, Characters,
   Cinema and Fun. After about 10 seconds the new profile has the CleanStream
   folders and rows, even if a profile was deleted before.
3. **Children's rows:** on a children's profile, Titanic, The Terminator and Get
   Out appear in the CleanStream rows; 365 Days does not.
4. **Folder pictures:** Directors show faces; Franchises and Family & Animation
   show film posters; Streaming shows the services' logos.
5. **Editors only:** mark a scene in a new film. The film leaves the rows. At
   90 % of the film a card asks "Finished marking this film?"; Done brings it
   back to the rows (also by itself at 95 % with no answer).
6. **Muting with an Arabic subtitle:** play a film with English swearing and an
   Arabic subtitle. The English swear words are muted.

7. **AI scene hints (editors only):** in Settings > Nuvio Clean turn on "Find
   possible scenes with AI (editors)". Play a part of a film with a known kissing
   or nudity scene that isn't marked yet, for a few minutes. Within about a minute
   the admin page (Find a film) lists it under "Possible scenes to check" with
   "AI". The sync report has "AI hints:" lines.

8. **AI scenes (test setting):** in Settings > Nuvio Clean turn on "Find scenes
   with AI (test)". Play a film (a single file, not live TV) that has no marked scenes
   but has a known kiss and a nude scene. On a Family profile the kiss is skipped by
   itself and the nude scene is blurred over the whole screen (sound plays on, "scene
   hidden" at the top). On an Adults profile the scene card says "Kissing · AI". The red
   marks on the progress bar show the AI's scenes up to about a minute ahead (only as
   far as the player has downloaded). Play for 20 minutes and check that the film does
   not stutter. Send a sync report: its "AI filter:" line says "from the disk cache".
   Then try a live channel or an HLS stream: the line says "from the screen", and a
   flagged picture is blurred (nothing is skipped). Turn the setting off and check that
   Settings > Playback's disk cache setting is as it was.

## When everything passes

Run the "Promote to stable" workflow on GitHub with the build number of this
Nightly.
