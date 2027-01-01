# Olyx Android v6.0.0 (Final Clean Edition)

Clean, minimalist native Android Kotlin voice assistant plugged directly into your live Render backend (`https://kai-backend-4d16.onrender.com`).

## What's Inside
1. **Clean Minimalist UI**: Calm `#0A0D14` matte screen, minimal `Olyx` + `Tasks` + `≡` header (all toggles inside Settings), smooth glowing orb, spacious messages, and floating input pill with circular Mic & Send buttons.
2. **Instant On-Device Intent Router (`OlyxLocalRouter.kt`)**: Handles **call, dial, WhatsApp, SMS, flashlight, volume up/down/max/mute, open any app, YouTube, Maps, back/home/scroll** locally in `< 0.3s` — zero Render wait!
3. **Structured JSON Router Support (`OlyxApi.kt`)**: Supports both standard backend `actions[]` and the direct intent JSON format (`{"action": "call"|"send_message"|"open_app"|"adjust_volume", "target": "...", "message": "..."}`).
4. **Hinglish Top-3 Matching**: `SpeechRecognizer` checks top 3 guesses (`EXTRA_MAX_RESULTS = 3`) against English + Hinglish patterns (*"mummy ko call lagao"*, *"rahul ko whatsapp bhejo hi"*).
5. **Siri-Style Side Mode + Voice Match (`OlyxVoiceMatch.kt`)**: Wakes over lockscreen (`setShowWhenLocked` + `setTurnScreenOn` + `WakeLock`), includes free on-device 3-sample Voice Match enrollment inside `≡ Settings`.
6. **Custom Olyx App Logo + Signed Release APK**: Orbital logo across all 5 mipmap densities (zero watermark) + V1/V2/V3 release signing in GitHub Actions.

## Upload & Build
1. Extract **`olyx_android_v6_final.zip`** and replace `app/`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties` in your **`olyx-android`** GitHub repo.
2. Update `.github/workflows/build-apk.yml` in the GitHub web UI to match the included workflow (builds signed release APK **`olyx-final-apk`**).
3. Install, allow **Mic + Contacts + Phone + SMS + Notifications + Battery Unrestricted + Accessibility**, then open **`≡ → Enroll My Voice`** to train Voice Match!
