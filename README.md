# DriveBy

**English** | [Türkçe](README.tr.md)

An open-source Android app for selecting documents, photos and videos and preparing them for Google Drive. Built with Kotlin, Jetpack Compose and Android's system file picker.

## First release • 0.1.0-alpha

Android 10 or later. Turkish and English interfaces with light and dark themes.

- Select multiple files from the system file picker. Check file names and sizes in the transfer preview.
- The home screen shows the 10 most recently added files. Tap **All** to see older entries.
- This version works locally. Google account sign-in and cloud uploads are planned for the next stage.

## Build and test

Use JDK 17 and Android SDK 35. Run `./gradlew :app:testDebugUnitTest :app:assembleDebug`. The debug APK is generated in `app/build/outputs/apk/debug/`.

## Signed alpha updates

In [Actions](https://github.com/RenicRevolution/DriveBy/actions), open a successful Android run on `main`. Sign in and download **DriveBy-alpha** from Artifacts, extract the ZIP, and install `DriveBy-alpha.apk`. This variant installs separately from **DriveBy-debug**. Debug certificates may change. The unsigned input is for CI only.

The alpha application ID is `io.github.renicrevolution.driveby.alpha`. Its signing certificate SHA-1 for Android OAuth is `5D:00:81:17:D5:85:46:7B:37:8B:E1:0C:AB:7D:4F:60:2A:AA:A5:76`. Future production releases need their own key and OAuth client.

Maintainers configure the encrypted PKCS#12 keystore (alias `driveby-alpha`) as the Base64 repository secret `DRIVEBY_ALPHA_KEYSTORE_B64` and its password as `DRIVEBY_ALPHA_PASSWORD`. Keep a separate secure backup. Run Android manually on main after setup. Signing verifies the pinned certificate before upload. Without both secrets, no signed alpha artifact is available.

## Privacy

Only files you explicitly select are referenced. Recent file metadata and Android document permissions stay on the device. No analytics, account credentials or remote storage are used in this alpha. Removing an entry from history leaves the original untouched.

[Apache License 2.0](LICENSE)
