# Olyx Android Final (v5.0.0)

Complete, single-package native Android Kotlin voice assistant plugged directly into your live Render backend (`https://kai-backend-4d16.onrender.com`).

## What's Included
- **Custom Olyx App Logo**: Futuristic cyan/indigo orbital ring icon across all Android launcher densities (`mipmap-mdpi` to `mipmap-xxxhdpi`, square & round).
- **Hands-Free 24/7 Voice (`OlyxWakeService`)**: Free offline **Vosk** free-form wake-word detection (`"hey"`, `"olyx"`, `"olix"`, `"alex"`, `"alice"`, `"suno"`) with download % progress, plus in-app **`Live Talk`** continuous conversation mode (no tapping between replies).
- **Full Phone Control**:
  - **Direct Call** (`OlyxContactResolver` + `CALL_PHONE` / `ACTION_CALL`): say *"Call Mummy"* or *"Call Rahul"*.
  - **WhatsApp Auto-Send** (`wa.me` + Accessibility auto-tap **Send**).
  - **Direct SMS** (`SEND_SMS` / `SmsManager`).
  - **System & App Control**: open any app by name, YouTube, Maps, Google Search, Alarm, Flashlight ON/OFF, Volume Up/Down/Max/Mute, Wi-Fi/Bluetooth settings, Back/Home/Recents/Notifications/Scroll/Tap/Type.
- **Better Voice (`OlyxVoicePlayer`)**: Streams natural `edge-tts` MP3 from `/tts` (`HD Voice`) and automatically picks the highest-quality neural/network `en-IN` / `hi-IN` Google voice installed on the device as fallback (`Local Voice`).
- **Background Survival**: Prompts once to disable battery optimization so Android keeps Olyx alive even with the screen off.
- **Signed Release APK**: GitHub Actions automatically signs the APK with V1/V2/V3 release signing (`isDebuggable = false`).

## Note About Google Play Protect
Because this APK is **sideloaded outside Google Play Store** and uses sensitive permissions (`Accessibility`, `Call`, `SMS`, `Contacts`, `Mic`), Android Play Protect always shows a one-time warning on first install — even for properly signed release APKs. That's an Android OS security rule; only publishing on Google Play Store (paid developer account) removes it completely. Simply tap **More details → Install anyway** once.

## Upload & Build (One-Time)
1. Extract **`olyx_android_final.zip`** and replace `app/`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties` in your **`olyx-android`** GitHub repo.
2. *(Optional but recommended)* Update `.github/workflows/build-apk.yml` in the GitHub web UI to match the included workflow so it builds the **signed release APK** (`olyx-final-apk`).
3. Wait ~2 minutes for the green tick in **Actions**, download the APK, install, and allow **Mic + Contacts + Phone + SMS + Notifications + Battery Unrestricted + Accessibility**.
