# Folio — booklet maker for Android

Make print-ready saddle-stitch booklets on your phone: add images (or share them to Folio from any app),
text and shapes, arrange pages, and export a PDF with bleed/trim boxes at 300 dpi.

## Build

Requires JDK 17+ and the Android SDK (platform 35).

```
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

Release builds are signed with the debug key unless you add `keystore.properties`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) at the project root.

## Layout

- `app/src/main/assets/www/` — the editor UI (HTML/canvas) and bundled fonts (OFL, from Google Fonts)
- `MainActivity.kt` — WebView host: edge-to-edge insets, file picker, back button, "Share to Folio"
- `NativeBridge.kt` — `window.FolioNative`: save/share files, read clipboard images, hand off shared images
