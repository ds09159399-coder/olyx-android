# Olyx Android Pro (No-PC, ₹0 Free Tier)

Upgraded native Android Kotlin assistant that plugs directly into your **already-live Render backend** (`https://kai-backend-4d16.onrender.com`) with **zero backend changes needed**.

## What's Upgraded
1. **Modern Dark Obsidian UI**: Animated 60fps glowing orb (`OlyxOrbView`) reacting to `IDLE`, `LISTENING`, `THINKING`, and `SPEAKING`, glassmorphic chat bubbles with provider badges, quick-action chips, floating pill input bar, and built-in Tasks dialog.
2. **HD Natural Voice (`edge-tts`)**: Streams human-like `en-IN-PrabhatNeural` MP3 audio directly from your live Render `/tts` endpoint with instant stop/barge-in. Falls back to offline device TTS only if the network drops.
3. **100% Free Offline Wake-Word (Vosk)**: No Picovoice key, no paid subscription. Downloads `vosk-model-small-en-in-0.4.zip` (~36 MB) once inside the app and listens 24/7 in a foreground service for `"Hey Olyx"` (plus persistent notification `Speak` / `Stop` buttons).
4. **Full Android Device Control**: App launch by name, Flashlight, Volume, Call/Dial, WhatsApp, YouTube, Google Search, Maps, Alarm, Email, Wi-Fi/BT settings, and Accessibility UI actions (`back`, `home`, `recents`, `notifications`, `scroll`, `tap`, `type`).
5. **Clean GitHub Actions Build**: Uses `actions/setup-java@v5` and includes exhaustive `when` branches (`else -> Unit`).

## Upload & Build (3 Quick Steps)
1. **Extract `olyx_android_pro.zip`**, then upload/replace the `app/`, `build.gradle.kts`, `settings.gradle.kts`, and `gradle.properties` files in your **`olyx-android`** GitHub repo.
2. **Check `.github/workflows/build-apk.yml`** in the GitHub web UI (Windows drag-and-drop skips hidden `.github` folders). Make sure it matches the workflow included in this zip so it outputs `olyx-pro-apk`.
3. Open **GitHub → Actions**, wait ~2 minutes for the green check, download **`olyx-pro-apk`**, extract & install.

## First-Time Phone Setup
- Log in with your existing Render account (backend URL is pre-filled).
- Allow **Microphone** and **Notifications** permissions when prompted.
- Tap **Access OFF** at the top to enable **Olyx Assistant** in Accessibility Settings for screen control.
- Wait 10–30 seconds on first launch while the free ~36 MB offline Vosk wake model downloads once. After that, say **"Hey Olyx"** anytime!
