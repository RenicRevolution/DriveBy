# DriveBy

**English** | [Türkçe](README.tr.md)

DriveBy is an open-source Android app for copying files from your phone to Google Drive and saving selected Drive files for offline access. **0.3.0-alpha** supports Android 10 and later and offers English and Turkish interfaces with light and dark themes.

## What’s included

- Select multiple local files with Android’s file picker, or share a PDF, photo, or video to DriveBy from another app. Review the selection and choose a destination before uploading.
- Browse Drive folders and create subfolders. DriveBy uses Google’s `drive.file` permission, so it can access files it creates or files explicitly made available to it.
- Upload and download separate files concurrently. The default limit is three concurrent transfers, adjustable from one to five. Automatic mode adjusts the limit using observed network speed, device conditions, and Drive rate limits.
- Track upload progress, pause or cancel uploads, and retry unfinished jobs. Transfers can continue in the background while Android permits. After reopening the app, reconnect with the same Google account and retry the saved job. DriveBy checks the server’s last confirmed position when the upload session is still valid.
- Save individual Drive files as read-only offline copies. Removing a local copy leaves the original in Drive.

Folder sync, Wi-Fi-only transfers, and bandwidth limits are planned for later versions.

## Install the signed alpha

1. Sign in to GitHub and open the [0.3.0-alpha Android build](https://github.com/RenicRevolution/DriveBy/actions/runs/51990638079).
2. Under **Artifacts**, download **DriveBy-alpha** and extract the ZIP.
3. Open `DriveBy-alpha.apk` on your phone. The signed alpha can update an earlier alpha installed with the same signing certificate.
4. Open **Drive** in the app and connect a Google test account authorized for the alpha.

## Build and test

Use JDK 17 and Android SDK 35.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleAlpha
```

The debug APK is in `app/build/outputs/apk/debug/`. The alpha output requires signing before installation. The GitHub Actions artifact **DriveBy-alpha** includes a signed APK.

## Privacy and license

Google handles authorization. Selected files transfer directly between the device and Google Drive. DriveBy uses no analytics, and transfer records and offline copies are stored on the device. Uploading leaves local source files intact.

[Apache License 2.0](LICENSE)
