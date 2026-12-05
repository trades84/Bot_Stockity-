# GENJUR AI — Bot Stockity

Android Kotlin app v0.1. This repository contains Stage 1 (manual floating panel) and Stage 2 (market/payout text reading).

## Reading approach
Uses Android AccessibilityService and the active window accessibility nodes (text and contentDescription). It does not use screenshots, OCR, chart/candle extraction, or historical price data. The service checks accessibility events and also polls the active window every 1.5 seconds.

Important limitation: it only works if Stockity exposes market name and payout as accessible text nodes. Canvas/image-rendered labels cannot be read this way. Browser package detection is heuristic and cannot verify the active browser tab URL. The candle age shown in the expanded panel is only a device-clock minute-boundary estimate, not verified server candle timing.

## Permissions and setup
1. Install the APK.
2. Open GENJUR AI and tap AKTIFKAN IZIN OVERLAY, then allow display over other apps.
3. Tap PENGATURAN ACCESSIBILITY. Enable GENJUR AI - Pembaca Market.
4. Return and tap TAMPILKAN PANEL MENGAMBANG.
5. Open Stockity and check whether market/payout text appears.

## Build APK
A GitHub Actions workflow is included at .github/workflows/android.yml. Open the repository Actions tab, select Android APK, press Run workflow, and wait for the build to finish. Download the artifact named GENJUR-AI-v0.1-debug from the successful run.

Alternatively, open the repository in Android Studio (Giraffe or newer), install Android SDK API 35, then choose Build > Build Bundle(s) / APK(s) > Build APK(s). Debug APK output: app/build/outputs/apk/debug/app-debug.apk.

## Stage 1–2 test checklist
- App opens and shows v0.1 dark/cyan UI.
- Floating panel appears after overlay permission.
- Expand and close controls work.
- Six factors remain Belum dipindai.
- SCAN only shows a start status and returns to waiting; it does not analyze.
- Accessibility permission can be enabled.
- With Stockity foreground, check whether market and payout appear.
- With another app foreground, check package/status message.
- If text is not exposed, use the reported reason and sample strings to diagnose.

## Scope
Only Stage 1 and Stage 2. No factor scoring, candle detector, BUY/SELL signal logic, auto-analysis, M5 cycle, or cooldown.
