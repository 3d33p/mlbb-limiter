# MLBB Limiter

<img src="docs/icon.png" width="96" align="right" alt="">

Limits how many Mobile Legends matches you play each day. The day runs from 6 AM to 6 AM.

<p>
  <img src="docs/screenshots/1.png" width="23%" alt="Today tab">
  <img src="docs/screenshots/2.png" width="23%" alt="Limits tab">
  <img src="docs/screenshots/3.png" width="23%" alt="Setup tab">
</p>
<img src="docs/screenshots/4.png" width="70%" alt="Lock screen over the game">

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
Every push to `main` builds the release APK with GitHub Actions and publishes it as a GitHub
release, which is what Obtainium picks up.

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
