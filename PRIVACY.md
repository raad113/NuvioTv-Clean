# Nuvio Clean privacy policy

*Last updated: 6 December 2026*

Nuvio Clean is a free, non-commercial, unofficial Android TV app based on the open-source Nuvio and Nuvio Reshaped apps. It adds family-friendly scene skipping. This policy explains what data the app and its skip server handle. The app has no ads, no analytics and no tracking, and nothing is ever sold.

## Scene skipping (the Nuvio Clean server)

Skip data comes from the CleanStream server run for this project.

**When you watch something**, the app asks the server for the skips of that title. The request contains the title's IMDb or TMDB id and your filter settings. To show poster tags, it also sends the ids of the titles on screen. The skip list it gets back is kept on your TV, so the title can still be skipped when the server can't be reached. It stays in the app's own storage on the TV and is not sent anywhere. Uninstalling the app or clearing its data removes it.

**When you share, confirm or report a scene** (marking with OK, the scene card's Right and Wrong buttons, or the timer button for skip timing), the server stores:
- the start and end time of the scene, its category and your vote;
- a *timing fingerprint* of your copy of the film: the start and end times of its subtitle lines. Only times are sent, never the subtitle text;
- a random app ID that the app creates once when it is installed (random characters, nothing about you or your TV). The server keeps only a salted hash of it, to remember how many of this TV's marks were confirmed, so trusted contributors stay trusted when their internet address changes;
- an anonymous code made from your connection's IP address with a secret salt. It is used only to count each home's vote once, to stop one home from confirming its own marks, and to stop abuse. The server cannot turn it back into your IP address.

Like most web servers, the server may keep short-lived technical logs (IP address, time, request) to protect itself from abuse. It does not build profiles and does not share data with anyone. Shared scenes and timing fingerprints are community data and are kept so that others can use them.

## Finding scenes with AI (off unless you turn it on)

If you turn on Settings > Nuvio Clean > Find scenes with AI, the app downloads a small image model (about 39 MB) once from this project's GitHub releases and keeps it on the TV. While you watch, the model looks at a picture every couple of seconds, on the TV itself. It takes these pictures from the part of the film the player has already downloaded to the TV (the player's disk cache, which stays on while this setting is on; your own cache setting comes back when you turn it off). It never opens the stream a second time and never downloads anything extra. When a film can't use the disk cache (live TV and some streaming formats), it looks at the picture on the screen instead. **No picture ever leaves the TV**, and nothing is sent while it looks. Only if you press **✓ Right** on a scene card that says "AI" is that scene sent to the skip server, the same way as a scene you mark yourself (see above).

## English subtitle for timing

To mute English swear words and line up scenes at the right moments, Nuvio Clean uses an English subtitle in the background, even when you watch with another language. If your own subtitle add-ons have none, the app asks OpenSubtitles' public Stremio add-on (`opensubtitles-v3.strem.io`) for one. That request contains only the title's IMDb id (and season and episode). The subtitle is never shown and is not stored after playback.

## Crash reports (on unless you turn them off)

Unless you turn off Settings > Nuvio Clean > Send crash reports (it is on by default), the app sends a short report to the skip server when it crashes, freezes or is closed by Android, or when Nuvio Clean catches an error. A report contains the app version, the TV model and Android version, and the technical details of the error. Web addresses are removed before it is sent, so stream links cannot be included. Reports are kept only to fix problems, and only the newest 100 are kept. Turn the setting off at any time to stop sending.

## Trakt and Simkl

If you connect Trakt or Simkl (Settings > Tracking), you sign in on their websites with your own account. The app stores the sign-in token **on your TV only** and uses it to read and update your watch history, watchlist, progress and ratings with that service. That data goes directly between your TV and Trakt or Simkl; it never passes through the Nuvio Clean server. You can disconnect at any time in Settings > Tracking, and remove the app's access on the service's own website.

Nuvio Clean uses Trakt but is not endorsed or certified by Trakt.

## Movie and show information

Titles, posters and descriptions come from The Movie Database (TMDB) and from the add-ons you install. These requests go directly from your TV to those services. This product uses the TMDB API but is not endorsed or certified by TMDB.

## Nuvio account

If you sign in with a Nuvio account, your library, add-ons and progress sync through the Nuvio team's own service, under their terms and privacy policy. The Nuvio Clean developer does not receive that data.

## Sync with Google (from Nuvio Reshaped)

If you use Settings > Nuvio Reshaped > Sync, the app keeps one file in your own Google Drive with the settings you choose to sync. It uses only your email address (to show which account is signed in) and access to the files it created. That data goes only between your devices and your Google account.

## Children

The app is made to help families watch films with unwanted scenes skipped. It does not knowingly collect personal information from anyone, including children.

## Contact

Questions or requests (for example, to remove a scene you shared): open an issue at https://github.com/raad113/NuvioTv-Clean/issues.
