<div align="center">

<img src="docs/icon.png" width="112" alt="MLBB Limiter icon">

# MLBB Limiter

Limits how many Mobile Legends matches you play each day.<br>
The day runs from 6 AM to 6 AM.

<br>

<img src="docs/screenshots/1.png" width="30%" alt="Today tab">&nbsp;
<img src="docs/screenshots/2.png" width="30%" alt="Limits tab">&nbsp;
<img src="docs/screenshots/3.png" width="30%" alt="Setup tab">

<img src="docs/screenshots/4.png" width="92%" alt="Lock screen over the game">

<sub>Unofficial fan-made tool. Not affiliated with Moonton, Vizta Games or Mobile Legends. See the
<a href="#disclaimer">disclaimer</a>.</sub>

</div>

## Install and update with Obtainium
[Obtainium](https://github.com/ImranR98/Obtainium) installs apps straight from their GitHub
releases and keeps them updated.

1. Install Obtainium from its [releases page](https://github.com/ImranR98/Obtainium/releases).
2. Open Obtainium and tap **Add App**.
3. In **App Source URL**, paste:

       https://github.com/3d33p/mlbb-limiter

4. Tap **Add**, then **Install**. Allow Obtainium to install apps if Android asks.
5. Obtainium checks for new releases in the background and offers updates. To check now, pull down
   on its app list.

Needs Android 11 or newer and a 64-bit ARM phone (almost every phone from the last few years).

## First-run setup
1. Open MLBB Limiter and go to the **Setup** tab. Tap each row and allow it:
   - **Usage access**: knows when the game is open.
   - **Display over apps**: shows the lock screen on top of the game.
   - **Match detection**: turn on MLBB Limiter under Accessibility. If the switch is greyed out, go to
     Settings > Apps > MLBB Limiter > ⋮ (top right) > **Allow restricted settings**, then try again.
   - **Unrestricted battery**: stops the phone from shutting the app down.
   - **Notifications**: shows how many matches are left after each game.
2. On the **Limits** tab, set matches per day and the extra time after the last match, then **Save**.
   The game package defaults to `com.mobiin.gp` (India version).
3. Play a match. The **Today** tab's "Last result" should show Victory or Defeat afterwards.

Everything starts again by itself after a reboot.

## How it works
- **Match detection:** while the game is open, the app takes a screenshot about every 1.5 s through
  the Accessibility screenshot API. It reads only the top-left part of the personal stats screen
  shown after each match: VICTORY / DEFEAT plus a chart label (Laning / DMG Taken / Survival).
  Text is read on the phone (ML Kit). Nothing is saved or sent anywhere, there's no
  screen-recording indicator, and no screenshots are taken while the game is closed.
- **Is the game open:** checked every 2 s with Usage access. Floating windows over the game don't
  count as leaving it.
- **Battery:** the screenshot is cropped and shrunk on the graphics chip before it's read. After a
  counted match, screenshots pause for 8 minutes, since the next ranked match can't end sooner.

## Getting locked
1. **Daily limit:** once you've played your matches for the day, the lock screen covers the game
   after the extra time runs out.
2. **Night curfew:** a match that ends after **12:30 AM** locks the game until 6 AM, however many
   matches you've played. A match in progress at 12:30 AM isn't interrupted.

The lock screen offers:
- **Play one more match:** up to 3 times a day (shared between the daily limit and the curfew), not
  after 1:30 AM.
- **+1 minute:** for collecting rewards or finishing events. No limit.
- **Go to home screen.**

If the app misses a match, use **+1 Match** on the Today tab. There's no way to take one away.

## Auto-repair for Accessibility (optional)
Some phones (iQOO, vivo, Xiaomi, Oppo) switch Accessibility services off to save battery. Run this
once from a computer with USB debugging on. The Auto-repair row on the Setup tab copies it:

    adb shell pm grant app.mlbblimiter android.permission.WRITE_SECURE_SETTINGS

After that the app switches match detection back on within about 10 s if the phone turns it off. It
also skips the "Allow restricted settings" step. If the phone force-stops the whole app, open it
once to start it again. The grant lasts until the app is uninstalled.

On those phones it also helps to lock the app in the recent-apps screen and allow Autostart for it.

## Building
Pushing to `main` builds the APK with GitHub Actions as a check (download it from the run's page
to test it), but doesn't publish anything. Changes to only `README.md` or `docs/` don't build.

To release a version, which Obtainium then offers as an update, tag it:

    git tag v1.5
    git push origin v1.5

Or on GitHub: **Releases > Draft a new release**, type a new tag such as `v1.5`, and publish. The
workflow builds the APK and attaches it to the release. The tag becomes the app's version name.

The signing key isn't in the repo. The workflow needs one secret, `APK_KEYSTORE`: the base64 of a
keystore with alias `androiddebugkey` and passwords `android` (`base64 -w0 your.keystore`).

To build in Android Studio, put that keystore at `app/debug.keystore` (ignored by git), open the
folder, let Gradle sync, then Build > Build APK(s).

## Tuning
- Detection: the constants at the top of `MatchDetector.kt` (`STATS_*` box and minimum height, the
  `CROP_*` area, `SCALE`). If a game update moves the stats screen, these need updating.
- Curfew start: `CURFEW_START_MIN` in `Prefs.kt` (30 = 12:30 AM). Day reset: `RESET_HOUR`.
- Extra matches: `EXTRA_MATCHES` and `EXTRA_CUTOFF_MIN` (90 = 1:30 AM) in `Prefs.kt`.
- Pause after a match: `QUIET_MS` in `Prefs.kt`.

## Disclaimer
MLBB Limiter is an independent, unofficial project made by a player for personal use. It is not
affiliated with, endorsed, sponsored or approved by Moonton, Vizta Games, or the makers or
publishers of Mobile Legends: Bang Bang or Moba Legends: 5v5!.

"Mobile Legends", "Mobile Legends: Bang Bang", "MLBB" and "Moba Legends: 5v5!" are trademarks of
their respective owners and are used here only to describe which game the app works with. The app
doesn't modify, read the memory of or interact with the game: it only takes screenshots through
Android's Accessibility service and shows its own screen on top. The screenshots in this README
show the game only to illustrate the app.

## License
Copyright (C) 2026 3d33p

This program is free software: you can redistribute it and/or modify it under the terms of the GNU
General Public License as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
[LICENSE](LICENSE) file for the full text.
