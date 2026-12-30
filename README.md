# Feather

An ultra-lightweight, offline-only Android launcher forked from [vlauncher](https://github.com/vaproh/vlauncher) and [Olauncher](https://github.com/tanujnotes/Olauncher) (GPLv3), tailored for low-RAM devices (e.g., Samsung Galaxy A05, 4 GB RAM).

## What Changed

- **Zero network / zero Play-Protect triggers:** Removed `INTERNET`, `ACCESS_COARSE_LOCATION`, `REQUEST_INSTALL_PACKAGES`, `PACKAGE_USAGE_STATS`, `SET_WALLPAPER`, `BIND_DEVICE_ADMIN`, WorkManager, Weather, Daily Wallpapers, GitHub auto-updater, Screen Time polling, and nagging dialogs.
- **Tiny footprint:** Dropped 25 MB of bundled TTF fonts, unused Material library, Navigation Component, WorkManager, and deprecated `lifecycle-extensions`; enabled R8 minification and resource shrinking.
- **Niagara-style right-edge Alphabet Wave Scrubber:** Touch and drag along the right edge from **either Home or App Drawer** in one continuous thumb gesture to jump straight to any letter (`★` returns home, `#` / `A–Z` jump to installed sections) with raised-cosine wave physics, floating preview indicator, subtle haptics, and Android 10+ gesture exclusion.
- **App shortcuts:** Hold an app on Home or in the drawer to open its own shortcuts, such as "New tab".
- **Favorites:** Hold an app in the drawer and choose "Add to favorites" to put it on Home. Hold it on Home to remove it.
- **Double tap to lock (optional, Android 9+):** Settings → Gestures. It uses a small accessibility service, because that is the only way to lock without disabling fingerprint unlock. The service is off until you turn it on, receives no events and cannot read the screen. If Android calls it a "restricted setting", open App info → ⋮ → Allow restricted settings first.
- **Backup:** Settings → Backup saves your Home apps and settings to a file you can load on another phone.
- **Measured performance fixes:**
  - **Async size-matched bitmap icon cache (`Icons.kt`):** Rasterizes icons off the main thread to ~36dp bitmaps in a bounded 4–8 MiB `LruCache` and pre-warms them in the background—eliminating main-thread `LauncherApps` IPC during scrolling.
  - **Event-driven app cache (`MainViewModel.kt`):** Loads apps once and invalidates via `LauncherApps.Callback` instead of rescanning on every `onResume()`.
  - **Unified Home + App Drawer (`HomeFragment.kt`):** Instant drawer reveal with zero fragment transaction latency, `RecyclerView` stable IDs, prefetching, and Auto-show keyboard defaulted to **Off**.

## Build

```bash
export JAVA_HOME=/home/hiyodori/Android/jdk
export ANDROID_HOME=/home/hiyodori/Android/Sdk
./gradlew testReleaseUnitTest assembleRelease
```

## License

GNU General Public License v3.0 — see [LICENSE](LICENSE). Based on [vlauncher](https://github.com/vaproh/vlauncher) and [Olauncher](https://github.com/tanujnotes/Olauncher).
