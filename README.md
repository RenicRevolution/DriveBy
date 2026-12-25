# DriveBy

An open-source Android app for selecting documents, photos and videos and preparing them for Google Drive. Built with Kotlin, Jetpack Compose and Android's system file picker.

## First release • 0.1.0-alpha

Android 10 and above. Turkish and English interface, light and dark theme.
- Select multiple files from the system selector. Check file names and sizes in the transfer preview.
- The homepage shows the 10 files you last added. Open older records with **All**.
- This version works locally. Google account connection and installation to the cloud are in the next stage.

## Build and test

Use JDK 17 and Android SDK 35. Run `./gradlew :app:testDebugUnitTest :app:assembleDebug`. The debug APK is generated in `app/build/outputs/apk/debug/`.

On a phone, open [Actions](https://github.com/RenicRevolution/DriveBy/actions), select a successful Android build, then download and extract the APK artifact. Sign in to GitHub to access workflow artifacts. Test builds use a debug certificate which can change across builds. They are separate from future stable releases.

## Privacy

Only files you explicitly select are referenced. Recent file metadata and Android document permissions stay on the device. No analytics, account credentials or remote storage are used in this alpha. Removing an entry from history leaves the original untouched.

· Apache License 2.0