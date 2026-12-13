# Releasing

Version name and version code live only in `version.properties`. The in-app updater compares the GitHub release tag with `versionName`. The release workflow reads the same file.

## Bump

1. Edit `version.properties`.
   - `versionName` is the user-visible version, for example `1.2.3`.
   - `versionCode` is an integer and must increase on every release.
2. Add a `## 1.2.3` section to `CHANGELOG.md`.
3. Commit those two files.

## Signing secrets

In the GitHub repository settings for `mrokonuzzaman040/apk-editor-pro`, add:

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | `base64 -w0 keystore.p12` |
| `SIGNING_KEYSTORE_PASSWORD` | keystore password |
| `SIGNING_KEY_ALIAS` | key alias |
| `SIGNING_KEY_PASSWORD` | key password |

If those secrets are absent, the workflow signs with the test keystore in `keystore/apkeditor.p12` (password and alias `apkeditor`). That key is public. Use your own keystore before you distribute a build you want to update in place.

## Cut a release

The tag must be `v` plus the `versionName` in `version.properties`.

```bash
git tag v1.2.3
git push origin v1.2.3
```

`.github/workflows/release.yml` builds the release APK, signs it, and publishes a GitHub Release with the APK attached. The release notes are the matching `CHANGELOG.md` section, or the commits since the previous tag when that section is missing.

The app checks `https://api.github.com/repos/mrokonuzzaman040/apk-editor-pro/releases/latest`. Owner and repository can be changed in Settings, and the defaults are `UPDATE_OWNER` and `UPDATE_REPO` in `version.properties`.

## Firebase

GitHub Releases stay the primary update channel. Firebase is optional.

Drop the owner's `google-services.json` at `app/google-services.json` and rebuild. The Google Services and Crashlytics plugins apply only when that file is present. Without it, the project still compiles and the app skips Firebase.

Remote Config keys, read at launch:

| Key | Type | Use |
| --- | --- | --- |
| `min_version_code` | number | Builds below this see an update notice |
| `force_update` | boolean | Marks the notice as required |
| `maintenance_message` | string | Shown on the home screen |

Crash reports and anonymous feature analytics have switches in Settings. Analytics stays off until it is turned on. A local crash log is always kept on the device and shown in Settings.

Firebase App Distribution can be a second delivery channel for testers. It does not replace the GitHub Release the in-app updater downloads. After `google-services.json` is in place:

```bash
./gradlew :app:assembleRelease
firebase appdistribution:distribute app/build/outputs/apk/release/app-release.apk \
  --app "$FIREBASE_APP_ID" \
  --groups testers \
  --release-notes-file CHANGELOG.md
```

Set `min_version_code` in Remote Config when you want older installs to see the notice, and publish the same build to GitHub Releases so Download and install has an APK.
