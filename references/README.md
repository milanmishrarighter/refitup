# References

One place to browse art sites and keep what you like. An Android app for personal use, separate from ref-u-up.

- **Browse** — each site is a pill in the bottom panel and runs as itself in a web view. Log in once per site.
  Tap the active pill to go to the top, then the home page. Hold a pill for options (reorder, rename, darken, remove).
- **Page icons** — above the pills: home, popular, search, back to top, reload. Hold home, popular or search to point it at the
  page you're on; do it on a results page and the search icon learns that site's search. The starting pages are in `Shortcuts` (`Model.kt`).
- **Dark** — sites are asked for their own dark theme, and theme settings you change on a site are kept. *Darken this site*
  recolours a site that has none; it's off unless you turn it on for that site.
- **Save** — the bookmark saves the page you're on. Press and hold a picture to save just that one.
- **Share → References** — from any app, for links and images, whether or not the site is in your panel. A window opens over the
  app you're in with a preview of the link, a note, and one box to search your collections or make a new one.
- **Saved** — collections, search, notes, multi-select, and a full-screen viewer you swipe through (shuffle it for a feed of your own picks).
- **Sync** — the arrows on *Saved* keep links, notes and collections as text in a **private** GitHub repo you own:
  `references/saves.md` to read, `references/saves.json` for the app. Set up once with a fine-grained token for that repo
  (Contents: read and write). Public repos are refused. Each sync combines both sides (the same link saved twice becomes one), so a second phone or a reinstall gets
  everything back; pictures are looked up again from the links. Pictures without a link are not synced.
- **Back up** — *Saved → ⋯* writes everything to one zip and restores it. Restoring only adds, never overwrites.

Saves live on the phone, and in your own repo if you turn on sync. Nothing is read from a site until you save something; then the app keeps the link, the title and
one preview picture. Android's own backup includes saves but never cookies, so logins don't leave the phone.

Google sign-in is blocked by Google inside embedded browsers. Use email and password on those sites.

## Code

Kotlin and Jetpack Compose, in `app/src/main/java/app/references/`:

- `Browser.kt` the web views and tabs · `Web.kt` reading a page's title and pictures, link previews
- `PageReader.kt` opens a shared link out of sight when its tags say too little · `Sync.kt` GitHub sync
- `Model.kt` data, links, search · `Store.kt` storage, images, backup
- `MainActivity.kt` panel and actions · `ShareActivity.kt` the share sheet · `ui/` screens

```
./gradlew testDebugUnitTest assembleRelease
```

Signing works as in ref-u-up (`FOLIO_SIGNING`, then `keystore.properties`, then the debug key). CI
(`.github/workflows/references.yml`) publishes `references-v*` releases, never marked "latest" so ref-u-up's download link keeps working.
