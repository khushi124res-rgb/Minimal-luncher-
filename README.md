# Minimal Launcher (Android)

A fast, 100% free, ad-free Niagara-style home screen launcher built in Kotlin with ViewBinding + RecyclerView, tuned for **Samsung Galaxy F41** (Exynos 9611, 6.4" 1080x2340 Super AMOLED, Infinity-U cutout) and all low-end to high-end Android devices (Android 7.0+ / API 24–34).

## Features Included (All Free)
- **Clean Favorites + All Apps List** with zero clutter.
- **A–Z Wave Scroller** with haptic feedback and floating letter bubble (supports both right-handed & left-handed modes).
- **Inline Notification Previews & Media Controls** (`NotificationListenerService` + `MediaSessionManager`).
- **Instant Search + Built-in Quick Calculator** (e.g., type `24*15`) + Web Search fallback.
- **App Options & Shortcuts** (long-press any app for Pin/Unpin, Android App Shortcuts, Rename, Hide, App Info, Uninstall).
- **AMOLED Black Mode** & **Iconless Text Mode** for maximum battery savings on Super AMOLED displays.
- **Gestures**: Swipe down for notification shade, swipe up for search, double-tap header to lock screen (`AccessibilityService`).
- **Zero Pixel/Cutout Clipping**: Uses `WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()` and `shortEdges` cutout mode so nothing overlaps the Samsung F41 Infinity-U notch or One UI navigation bar.

## How to Build & Install on Samsung Galaxy F41
1. Extract `MinimalLauncher.zip`.
2. Open the `MinimalLauncher` folder in **Android Studio** (Giraffe / Hedgehog / Jellyfish / Koala or newer).
3. Let Gradle sync (requires internet on your PC to fetch AndroidX & Kotlin dependencies).
4. Enable **USB Debugging** on your Samsung Galaxy F41 (`Settings > Developer options > USB debugging`) and connect via USB.
5. Click **Run ▶** in Android Studio (or run `./gradlew assembleRelease` / `assembleDebug` in terminal).
6. On your phone, open **Minimal Launcher Settings** (gear icon) to set it as Default Home and optionally enable Notification & Accessibility access.
