# Pocket Notes

Build one offline Android app with three tabs. The main workflow is Screenshot → Share → Pocket Notes → Save. Return to the previous app after saving.

## Features

- **Images** — Add one image from Android’s picker or Share. Preview before saving. Default to today’s local date and allow correction. Show newest first in a thumbnail grid. Filter by exact day, clear the filter, tap to view and pinch to zoom.
- **Links** — Paste or share a complete HTTP(S) URL. Optional description becomes the heading. Otherwise show only the original save date as heading. Show the URL below. Search any part of the URL or description. Copy or open externally on explicit tap.
- **Notes** — Type or share plain text. Search the entire body. Use the first nonblank line as heading. No separate title.

Show newest saved items first. Editing preserves original dates and order unless the image day is explicitly changed. Allow editing and confirmed deletion. Reject empty notes and invalid links. Keep drafts on rotation and save failure. Prevent duplicate saves.

## Implementation

One Kotlin app module, Compose Material 3, one Room database and a local image loader such as Coil. Start with one activity and simple screen state. Reuse editors for Android ACTION_SEND and manual entry. Keep incoming shares separate from open drafts. Route a single valid web URL to Links and other text to Notes. Never open or save automatically.

Use three Room tables with generated IDs and creation timestamps.

- Images store filing day and relative filename.
- Links store original save day, URL and optional description.
- Notes store body text.

For a small collection, filter links and notes in Kotlin with literal contains(ignoreCase = true). Test English, Russian and punctuation. No extra search index. Store days as local calendar dates. Keep file and database work off the UI thread.

Copy readable content URIs into private storage using generated filenames. Stream with a size limit and decode bounded previews. Preserve original bytes. Finish the copy before inserting the row. Delete the row before deleting its private file. Clean up known canceled imports only. Never delete Gallery originals or sweep unknown files. Handle invalid images and low storage without losing existing data.

No INTERNET or broad media permissions. Disable automatic backup and exclude app data from transfer where supported. No sync, accounts, OCR, telemetry, background jobs or extra architecture layers. Uninstalling or clearing storage can erase all saved content.

## Updates and checks

Keep application ID, release signing key, `pocket_notes.db` and `filesDir/images/` stable. Increase versionCode. Reopen existing data automatically. Export Room schemas and test lossless migrations from every released schema when it changes. Never use destructive fallback. If opening fails, stop writes and cleanup.

1. Build the screenshot path first. Verify offline access after deleting the Gallery original and restarting. Check date filtering, zoom, cancel and rotation.
2. Add links and notes. Test sharing, blank descriptions, partial search, edit and delete. Run unit tests, lint and the APK build. Verify release signing.
3. From release two onward, install the signed update over the previous release on a test device with synthetic data. Verify all images, notes, URLs, descriptions, dates and searches survive. Save another item and restart. Never uninstall first.
