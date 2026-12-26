# DriveBy

[English](README.md) | **Türkçe**

Belgeleri, fotoğrafları ve videoları seçip Google Drive’a yüklemeye hazırlayan açık kaynaklı bir Android uygulaması. Kotlin, Jetpack Compose ve Android’in sistem dosya seçicisiyle geliştirilmiştir.

## İlk sürüm • 0.1.0-alpha

Android 10 ve üzeri. Türkçe ve İngilizce arayüz, açık ve koyu tema.

- Sistem seçicisinden birden fazla dosya seçin. Aktarım önizlemesinde dosya adlarını ve boyutlarını kontrol edin.
- Ana sayfada en son eklediğiniz 10 dosya gösterilir. Daha eski kayıtları **Tümü** seçeneğiyle açın.
- Bu sürüm yerel olarak çalışır. Google hesabı bağlantısı ve buluta yükleme özellikleri bir sonraki aşamada eklenecektir.

## Derleme ve test

JDK 17 ve Android SDK 35 kullanın. `./gradlew :app:testDebugUnitTest :app:assembleDebug` komutunu çalıştırın. Hata ayıklama APK’sı `app/build/outputs/apk/debug/` dizininde oluşturulur.

## İmzalı alfa güncellemeleri

GitHub’a giriş yapın. [Actions](https://github.com/RenicRevolution/DriveBy/actions) sekmesinde `main` dalındaki başarılı bir Android derlemesini açın. **Artifacts** altında **DriveBy-alpha** arşivini indirip çıkarın ve `DriveBy-alpha.apk` dosyasını kurun. Alfa sürümü **DriveBy-debug** ile aynı telefonda ayrı bir uygulama olarak çalışır. Hata ayıklama sertifikası değişebilir. İmzasız dosya yalnızca derleme sürecinde kullanılır.



## Gizlilik

Uygulama yalnızca açıkça seçtiğiniz dosyalara erişir. Son dosyaların meta verileri ve Android belge izinleri cihazda kalır. Bu alfa sürümünde analiz araçları, hesap kimlik bilgileri veya uzaktan depolama kullanılmaz. Geçmişten bir kaydı silmek orijinal dosyayı etkilemez.

[Apache Lisansı 2.0](LICENSE)
