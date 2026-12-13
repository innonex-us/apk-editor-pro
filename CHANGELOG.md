# Changelog

## 1.0.5

- Updated the UI design across Projects, Editor, Assistant, Tools, and Recovery screens.
- Deep Scan and Recycle Bin Quick Scan now run in the background when switching screens or backgrounding the app, with live previews as readable files are found.
- Improved assistant response handling, file context handoff from Projects, and editor/engine stability.

## 1.0.4

- Edit code directly in the project editor. Review and apply assistant suggestions to your draft with undo and explicit saving.
- Recover the project manifest from the original copy, a matching APK, or the copy saved before the last recovery.
- View installed app icons and replace directly referenced PNG launcher images in Quick Edit.
- Improved phone and tablet layouts, keyboard handling, and Quick Edit input validation.
- Added progress and previews to Deep Scan, Calls and Messages, and Recycle Bin. Deep Scan shows readable hidden, trashed, and lost files. Permission buttons appear only when access is missing.

## 1.0.3

- The app requests call log, SMS, notifications, and storage at the screens that need them, and opens the system pages for all-files access, usage access, and unknown-app installs. Each of those screens shows whether access is granted and refreshes when you come back.
- The assistant loads the live NVIDIA model list from the saved key and falls back to current model ids. API errors such as a rejected key, a missing model, or a rate limit are shown instead of failing quietly.
- Resource monitor, deep scan, recycle bin, and calls no longer close the app when a permission is missing or a provider throws. A background error is reported instead of force-closing.

## 1.0.2

- Deep scan walks accessible storage and, with Shizuku or root, tmp, trash, LOST.DIR, and caches. It matches file signatures (JPEG, PNG, GIF, WEBP, PDF, MP4, ZIP, APK, Office, MP3, SQLite), shows progress, filters by type, previews images, and restores into a Recovered folder. Unallocated space is scanned only when a block device is readable. This is not a raw-disk undelete and it does not rebuild deleted SQLite rows.
- The code editor can ask the NVIDIA assistant about the visible file window: explain, find bugs, suggest a fix, or a free-form question. Replies stream. A proposed edit is applied only after confirmation, and the file is not written until Save.
- Every screen uses the same near-monochrome Material 3 system: app bar, lists, buttons, and empty states.
- Rebuild no longer fails when the package targets an API newer than the bundled smali. Dex assembly uses the original classes.dex version, and an unknown API falls back to a version smali can write.

## 1.0.0

- On-device APK decode, smali edit, resource rebuild, zipalign, and v1/v2/v3 signing.
- Installed-app and file import, quick edits, project workspace, and code editor.
- Analyzer, compare, native-library inspector, patch recipes, and build log.
- Shizuku and optional root actions for install, app ops, and a terminal.
- In-app update check against GitHub Releases, plus optional Firebase Remote Config, Crashlytics, and analytics.
- NVIDIA assistant with streaming chat and confirmed project edits.
- Project file tree with folders, chevrons, and extension icons.
- Resource monitor for data, screen time, and elevated memory and CPU.
- Recycle bin for deletes this app performs, plus a best-effort storage scan.
- Call log and SMS backup, restore, optional daily backup, and a labeled root carve.
