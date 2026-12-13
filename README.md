# APK Editor

APK Editor is an on-device Android workbench for opening an installed app or a package file, changing it, and rebuilding a signed APK. Decoding, smali, resource rebuilds, alignment, and signing all run on the phone. Nothing is uploaded.

The release checker looks at GitHub Releases for `innonex-us/apk-editor-pro`. That owner and repository are fixed in `version.properties`.

Tools include a resource monitor, Recycle Bin, Deep Scan, and call/SMS backup. Deep Scan shows previews as readable hidden, trashed, or lost files are found. Deep Scan and Recycle Bin Quick Scan can keep running when you switch screens or background the app. Calls and Messages lets you preview records before export. Database fragments and memory or CPU usage for other apps require Shizuku or root. Data usage and screen time require usage access. SMS restore requires Android to allow this app to write messages.

## Install

1. Download `apk-editor-pro-<version>.apk` from the GitHub Release, or build it with `./gradlew :app:assembleRelease`.
2. Allow installs from this source (Settings can open that screen).
3. Install the APK. The included signing key is a public test key (`keystore/apkeditor.p12`, alias and password `apkeditor`). Use your own keystore, as described in `RELEASING.md`, before you rely on in-place updates.

Requirements: Android 8.0 (API 26) or newer. The app targets API 35.

On first launch, Android 13+ asks for notification permission. Build, download, and update notices use that permission. Installs use the system package installer, which needs “install unknown apps” for this app.

## What you can do

- Open an installed app (user apps, plus system apps when that filter is on) or an APK, APKS, XAPK, or APKM file.
- Quick edit: label, package name, version, SDK levels, debuggable, allowBackup, extractNativeLibs, permissions, and activities whose names you type. A package-name change rewrites the manifest and smali type descriptors so the clone can sit beside the original.
- Decompile into a project kept in app storage: binary manifest and resources become XML, `classes*.dex` becomes smali. Reopen the project later, snapshot it, and restore a snapshot.
- Edit files with line numbers, search and replace, regular expressions, undo, redo, go-to-line, word wrap, and type size. Smali files also have a simplified read-only Java view.
- Edit strings, colors, and manifest components. Open **Manifest → Recover manifest** to review the original XML, restore from a matching APK, or undo the last recovery.
- Browse installed apps with their launcher icons. Quick Edit can replace launcher images referenced directly as PNG resources.
- Rebuild resources and smali, zip-align, and sign with APK Signature Scheme v1, v2, and v3. Generate or import a PKCS12 or JKS key.
- Install the result with a PackageInstaller session, including split sessions. If the signature does not match the installed app, the installer reports the conflict and you can uninstall the original first.
- Share the APK, or keep it in the app’s output folder.
- Analyze a package: certificate SHA-256, signature schemes, permissions and a simple risk weight, tracker SDK names, possible secrets, ABIs, and a static network surface from the manifest and embedded URLs.
- Compare two APKs by entry and manifest.
- Save your own find-and-replace patch recipes and run them on a project.
- Inspect native libraries and exported ELF symbols. Remove an ABI by deleting that `lib/<abi>` directory in the project before rebuilding.
- App actions that need a higher identity: force-stop, disable, enable, clear data, a shell, logcat, and process list.

## Access levels

| Action | No extra access | Shizuku | Root |
| --- | --- | --- | --- |
| Decode, edit, rebuild, sign, analyze, compare | Yes | | |
| Install and uninstall with the system prompt | Yes | | |
| List installed apps | Yes, with package visibility | | |
| Read another app’s APK | Usually yes. Some system paths are not readable | Copy can be retried from a shell you run | Yes |
| Silent `pm` / `am` / `appops` commands | | Yes (shell or root, whichever Shizuku is using) | Yes |
| Logcat and process list | | Yes | Yes |
| Disable optional packages for the current user | | Yes | Yes |
| Back up another app’s private data | | No. Shell cannot read `/data/data` of other apps | A backup action runs `tar` as root. SELinux can still refuse, and there is no restore wizard |
| Remount `/system` or copy an APK into `/system/priv-app` | | No | You can type the commands in the terminal. dm-verity on current phones usually rejects the remount |

Shizuku is requested from Settings. Root is requested from Settings and is optional. Nothing in the core edit and rebuild path waits on either.

## Patch recipes

Recipes are find-and-replace scripts you write and store on the device. The app does not ship license-check removal, ad-SDK stripping, or signature-verification bypass presets.

## Build

```bash
./gradlew :engine:test :app:assembleRelease
```

`version.properties` is the only place `versionName` and `versionCode` are set. See `RELEASING.md` for tags and GitHub signing secrets.

The engine test builds a small real APK with `aapt2`, decodes it, edits the manifest and smali, rebuilds, aligns, signs v1+v2+v3, and checks the result. It needs `ANDROID_HOME` with platform and build-tools installed.

## Limits

- Resource and smali rebuilds use REAndroid ARSCLib and smali/baksmali. Some packages that depend on unusual resource tables or native packers will fail decode or rebuild; the build log has the message.
- There is no bundled jadx. The simplified Java view is a reading aid generated from smali, not a full decompiler.
- `apktool`/`aapt2` are not shipped inside the app. Rebuilds do not use aapt2.
- Signature scheme v4 (the separate `.idsig` file) is not written.
- Native libraries that were stored uncompressed are page-aligned to 4 KiB, not 16 KiB.
- Tracker and secret reports are name and pattern matches, not a full Exodus or secret audit.
- The network page is static. There is no traffic capture.
- Updating from GitHub needs a network connection and is subject to unauthenticated API rate limits.
- Firebase (Crashlytics, Remote Config, Analytics) is compiled in and stays idle until `app/google-services.json` is added and the app is rebuilt. Analytics is off until the Settings switch is on. Remote Config can set `min_version_code`, `force_update`, and `maintenance_message`. GitHub Releases remain the download source.
- The assistant calls `https://integrate.api.nvidia.com/v1/chat/completions` with a key you save in Settings. The key is stored with EncryptedSharedPreferences. The project assistant can preview an exact file edit and save it after you confirm. In the editor, select code and open **Assistant** to review and apply a change to your draft, then tap **Save**. Project tool use depends on the selected model.
- The test keystore password is in this repository. Replace it before you treat a build as yours.
