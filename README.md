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

## Privacy

Only files you explicitly select are referenced. Recent file metadata and Android document permissions stay on the device. No analytics, account credentials or remote storage are used in this alpha. Removing an entry from history leaves the original untouched.

[Apache License 2.0](LICENSE)
