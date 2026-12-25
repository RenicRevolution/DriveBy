# DriveBy

An open-source Android app for selecting documents, photos and videos and preparing them for Google Drive. Built with Kotlin, Jetpack Compose and Android's system file picker.

## İlk sürüm • 0.1.0-alpha

- Android 10 ve üzeri. Türkçe ve İngilizce arayüz, açık ve koyu tema.
- Sistem seçicisinden birden fazla dosya seçin. Aktarım önizlemesinde dosya adlarını ve boyutları kontrol edin.
- Ana sayfa en son eklediğiniz 10 dosyayı gösterir. **Tümü** ile daha eski kayıtları da açın.
- Bu sürüm yerel çalışır. Google hesabı bağlantısı ve buluta yükleme sonraki aşamadadır.

## Build and test

Use JDK 17 and Android SDK 35. Run `./gradlew :app:testDebugUnitTest :app:assembleDebug`. The debug APK is generated in `app/build/outputs/apk/debug/`.

On a phone, open [Actions](https://github.com/RenicRevolution/DriveBy/actions), select a successful Android build, then download and extract the APK artifact. Sign in to GitHub to access workflow artifacts. Test builds use a debug certificate which can change across builds. They are separate from future stable releases.

## Privacy

Only files you explicitly select are referenced. Recent file metadata and Android document permissions stay on the device. No analytics, account credentials or remote storage are used in this alpha. Removing an entry from history leaves the original untouched.

[Project plan (Türkçe)](docs/GEREKSINIMLER.md) · Apache License 2.0

## Test the history

1. Pick more than ten files, then tap Done. Scroll through the newest ten on Home.
2. Tap All (Tümü) and search for a file outside the first ten. Clear the query and return to Home.
3. Reopen the app to check that history survives restart. Re-select an older file to move it to the top.
4. Remove it from history using its menu. Verify the original is still available in the system picker.
5. Pin a local folder with + and tap it to start the picker there. Long-press the folder to unpin it.
