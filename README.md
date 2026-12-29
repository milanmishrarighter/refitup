# ref-u-up

Print-ready booklets and a store for your references — as an Android app and a website, kept in sync.

- **Print** — saddle-stitch booklets from a big (8.5″ × 11″) or small (5.5″ × 8.5″) template; images, text,
  shapes and pressure-sensitive pen drawings; 300 dpi PDF export with bleed and trim boxes.
- **Store** — links, screenshots and text you want to keep. On Android, *Share → ref-u-up* from any app.
  Any entry can be sent to a booklet.
- **Sync** — through a private GitHub repo you own (e.g. `folio-data`), using a fine-grained token entered
  once per device. Each sync is one commit; the newest edit of a booklet or entry wins.

## Where things live

- `web/` — the whole app UI (HTML/JS/canvas, bundled fonts). Deployed to GitHub Pages and bundled into the APK.
  - `js/engine.js` booklet editor · `js/draw.js` pen drawing · `js/store.js` Store · `js/sync.js` GitHub sync · `js/boot.js` startup
- `app/` — Android shell (Kotlin, WebView): file save/share, clipboard, back button, share window (`ShareActivity`),
  native link previews (`LinkPreview.kt`).
- `.github/workflows/` — `pages.yml` publishes `web/`; `android.yml` builds a signed APK and publishes it as a release
  (`releases/latest/download/ref-u-up.apk`).

## Build locally

```
./gradlew assembleRelease
```

Signing: the `FOLIO_SIGNING` env var/secret (`password:base64-keystore`), or `keystore.properties`
(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`), otherwise the debug key.

**[References](references/)** is a separate Android app in this repo, with its own build.
