# GENJUR AI — Bot Stockity

Android Kotlin app. Stage 1: manual floating panel. Stage 2: market and payout text reading.

## Market reading method
Uses Android AccessibilityService and the active window's accessibility nodes (text and contentDescription), with a light 1.5-second read interval. It does not use screenshots, OCR, chart/candle extraction, or historical price data.

It only works if Stockity exposes market name and payout as accessible text nodes. Canvas/image-rendered labels cannot be read this way. Browser package detection is heuristic and cannot verify the active browser tab URL. The candle age shown is only a device-clock minute-boundary estimate, not verified server candle timing.

## Permissions and first setup
1. Install the APK.
2. Open GENJUR AI and tap AKTIFKAN IZIN OVERLAY; allow display over other apps.
3. Tap PENGATURAN ACCESSIBILITY; enable GENJUR AI - Pembaca Market.
4. Return and tap TAMPILKAN PANEL MENGAMBANG.
5. Open Stockity and check whether market and payout appear.

For in-app updates, Android also requires allowing GENJUR AI to install unknown apps. The app opens the Android system installer; it does not silently install updates.

## Automatic updates
The app checks the public GitHub Releases API whenever it is opened. If a newer version exists, it offers to download the APK. After download, Android asks the user to confirm installation. There is also a CEK PEMBARUAN button.

**A stable signing key is mandatory for updates over an installed version. Keep this key private and never replace it after publishing the first signed APK.** The debug APK fallback is for testing only and cannot be upgraded in-place to a release signed with a different key.

### Configure signing once
Generate a private Android keystore on your own computer (or a trusted local terminal); do not send it in chat and do not commit it to this repository:

```bash
keytool -genkeypair -v -keystore genjur-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias genjur
base64 -w 0 genjur-release.jks
```

Add these repository Actions secrets in GitHub: Settings → Secrets and variables → Actions → New repository secret:
- `ANDROID_KEYSTORE_BASE64`: the complete base64 output
- `ANDROID_KEYSTORE_PASSWORD`: keystore password
- `ANDROID_KEY_ALIAS`: `genjur` (or the alias you selected)
- `ANDROID_KEY_PASSWORD`: key password

Save a secure backup of the keystore and passwords. If the signing key is lost, Android will not accept future APKs as updates to the installed app.

### Publish a new version
Create a GitHub Release with a tag such as `v0.1.1`, targeting branch `main`. The Android APK workflow builds a signed APK and attaches it to that release. The app checks the latest release and offers the update on its next launch.

GitHub Actions workflow: `.github/workflows/android.yml`.

## Build and test
Open the repository in Android Studio (Giraffe or newer), install Android SDK API 35, then choose Build → Build APK(s). Or use GitHub Actions.

- [ ] App opens and shows v0.1 dark/cyan UI.
- [ ] Floating panel appears after overlay permission.
- [ ] Expand and close controls work.
- [ ] Six factors remain Belum dipindai.
- [ ] SCAN only shows a start status and returns to waiting; it does not analyze.
- [ ] Accessibility permission can be enabled.
- [ ] With Stockity foreground, verify market and payout text.
- [ ] With another app foreground, check package/status message.
- [ ] Check for a newer GitHub Release and test the Android install confirmation.

## Scope
Only Stage 1 and Stage 2. No factor scoring, candle detector, BUY/SELL signal logic, auto-analysis, M5 cycle, or cooldown.