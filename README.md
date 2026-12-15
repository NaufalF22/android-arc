# ARC browser style for Android (googlebook)

Native Android port of the Arc-style browser UI: Kotlin + Jetpack Compose + Android System WebView (Chromium).

## Build
1. Open this folder in **Android Studio** (Ladybug or newer, JDK 17). It reads `gradle/wrapper/gradle-wrapper.properties` and downloads Gradle 8.9. If you build from a terminal instead, run `gradle wrapper` once first (the wrapper jar is not included).
2. Run on a Googlebook / Android device, or `./gradlew assembleDebug` -> `app/build/outputs/apk/debug/`.

## What works
- Vertical sidebar: back/forward/reload, URL pill, Favorites, Pinned, Today, Clear.
- Spaces with isolated profiles (cookies, storage, cache) via `androidx.webkit` Profiles; optional "share profile".
- Command bar: Ctrl+T (new tab / switch to open tab), Ctrl+L (edit URL).
- Shortcuts: Ctrl+T/L/W/D/S/R, Alt+1..9. Long-press a tab for Pin / Favorite / Close.
- State saved to `state.json`; Today tabs idle for 12 h are archived on launch.
- Always browses as desktop Chrome (Linux UA + desktop client hints); there is no mobile mode.
- Registers as a browser (http/https VIEW intent) so it can be set as default.

## Not done yet
Arc import (`StorableSidebar.json`), archive/history UI, split view, Peek, ad blocking (`shouldInterceptRequest` + filter lists), favicons, downloads, permission prompts, popups/new-window handling, extensions (WebView has none).

## Notes
- Profiles need a recent WebView (`WebViewFeature.MULTI_PROFILE`); otherwise all Spaces share one profile.
- Not compiled or tested yet; fix any build errors from Android Studio and send them back.
