# AARC (Android ARC-style browser)

Native Android browser with an Arc-style UI, inspired by YARC. Kotlin + Jetpack Compose + GeckoView (Firefox's engine, which Google sign-in accepts).

## Build
1. Open this folder in **Android Studio** (a version that supports AGP 9.5; JDK 17). It reads `gradle/wrapper/gradle-wrapper.properties` and downloads Gradle 9.6. If you build from a terminal instead, run `gradle wrapper` once first (the wrapper jar is not included).
2. Run on a Googlebook / Android device, or `./gradlew assembleDebug` -> `app/build/outputs/apk/debug/`.

## What works
- Vertical sidebar: back/forward/reload, URL pill, Favorites, Pinned, Today, Clear.
- Spaces with isolated profiles (cookies, storage, cache) via Gecko context ids; optional "share profile".
- Command bar: Ctrl+T (new tab / switch to open tab), Ctrl+L (edit URL).
- Shortcuts: Ctrl+T/L/W/D/S/R, Alt+1..9. Long-press a tab for Pin / Favorite / Close.
- Auto-hide sidebar: hide it with ☰ / Ctrl+S, then hover the left screen edge (mouse/touchpad) to slide it in; 📌 docks it again.
- Resizable sidebar: drag its right edge (180-520 dp); the width is saved.
- Colors follow Monet / Material You (Android 12+); text is picked to contrast with the background. Space switcher is centered at the bottom of the sidebar.
- Settings (⚙ next to reload, or Ctrl+,): search engine, archive timing, theme, sidebar width/side, reduce motion, Spaces (rename, emoji, delete), shortcuts list, About.
- Start page: "＋ New Tab" opens it (search box, pinned/favorite sites, recently closed); it is also shown when no tab is open. Ctrl+T still opens the command bar.
- Bookmark and copy-link buttons sit at the right end of the address bar.
- Monet colors are built from the wallpaper (Settings > Appearance > Colors: Wallpaper / System dynamic / Space color).
- Tabs, favorites and start-page tiles show the site's icon, fetched from the site itself and cached.
- App icon: adaptive launcher icon (plus a themed single-color version for Android 13+).
- Library (archive button left of the Spaces, or Ctrl+H): per-profile history and bookmarks, and a downloads list (files go to the Downloads folder).
- Extensions (Settings > Extensions): install signed WebExtensions from addons.mozilla.org, a link or a file; enable/disable/remove. No toolbar popups yet.
- Icons are Material Symbols (Outlined) vector drawables in res/drawable (Apache-2.0). Add more with `python3 tools/fetch_symbols.py <name>`.
- State saved to `state.json`; Today tabs idle for 12 h are archived on launch.
- Registers as a browser (http/https VIEW intent) so it can be set as default.

## Not done yet
Arc import (`StorableSidebar.json`), archive/history UI, split view, Peek, ad blocking (`shouldInterceptRequest` + filter lists), favicons, downloads, permission prompts, popups/new-window handling, JS prompts/file pickers/downloads (GeckoView needs delegates for them), WebExtensions.

## Notes
- Each Space's profile is a Gecko context id: separate cookies, storage and cache.
- Not compiled or tested yet; fix any build errors from Android Studio and send them back.

## Gestures
Two-finger swipe on a touchpad or touch screen goes back (right) and forward (left). Settings > General > Gestures: on/off, distance, reverse touchpad direction.
