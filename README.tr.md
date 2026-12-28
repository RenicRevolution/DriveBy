# DriveBy

[English](README.md) | **Türkçe**

DriveBy, telefonunuzdaki dosyaları Google Drive’a kopyalayan ve seçtiğiniz Drive dosyalarını çevrimdışı erişim için kaydeden açık kaynaklı bir Android uygulamasıdır. **0.3.0-alpha**, Android 10 ve üzerini destekler. Türkçe ve İngilizce arayüz ile açık ve koyu tema sunar.

## Bu sürümde neler var?

- Android’in dosya seçicisiyle birden fazla yerel dosya seçin veya başka bir uygulamadan PDF, fotoğraf ya da videoyu DriveBy’a paylaşın. Yüklemeden önce seçiminizi gözden geçirip hedef klasörü belirleyin.
- Drive klasörlerine göz atın ve alt klasör oluşturun. DriveBy, Google’ın `drive.file` iznini kullanır. Bu izin, uygulamanın oluşturduğu veya uygulamaya açıkça erişim verilen dosyaları kapsar.
- Farklı dosyaları aynı anda yükleyip indirin. Varsayılan sınır üç eşzamanlı aktarımdır ve bir ile beş arasında ayarlanabilir. Otomatik mod, ölçülen ağ hızına, cihazın durumuna ve Drive’ın istek sınırlarına göre bu sınırı ayarlar.
- Yükleme ilerlemesini izleyin, yüklemeleri duraklatın veya iptal edin ve yarım kalan işleri yeniden deneyin. Android izin verdiği sürece aktarımlar arka planda ilerleyebilir. Uygulamayı yeniden açtığınızda aynı Google hesabına bağlanıp kayıtlı işi tekrar deneyin. Yükleme oturumu geçerliyse DriveBy, sunucunun son onayladığı konumu sorgular.
- Drive’daki dosyaları tek tek, salt okunur çevrimdışı kopyalar olarak kaydedin. Yerel kopyayı kaldırmak Drive’daki asıl dosyayı etkilemez.

Klasör eşitleme, yalnızca Wi-Fi üzerinden aktarım ve bant genişliği sınırları sonraki sürümler için planlanıyor.

## İmzalı alfayı kurma

1. GitHub hesabınıza giriş yapıp [0.3.0-alpha Android derlemesini](https://github.com/RenicRevolution/DriveBy/actions/runs/51990638079) açın.
2. **Artifacts** bölümünden **DriveBy-alpha** arşivini indirip ZIP’i çıkarın.
3. Telefonunuzda `DriveBy-alpha.apk` dosyasını açın. Aynı sertifikayla kurulmuş önceki imzalı alfa sürümünün üzerine güncelleme yapabilirsiniz.
4. Uygulamada **Drive** sekmesini açın ve alfa için erişim izni verilmiş Google test hesabınızı bağlayın.

## Derleme ve test

JDK 17 ve Android SDK 35 kullanın.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleAlpha
```

Hata ayıklama APK’sı `app/build/outputs/apk/debug/` dizininde oluşturulur. Alfa derleme çıktısı kurulumdan önce imzalanmalıdır. GitHub Actions’taki **DriveBy-alpha** arşivi imzalı APK içerir.

## Gizlilik ve lisans

Yetkilendirmeyi Google yürütür. Seçilen dosyalar doğrudan cihaz ile Google Drive arasında aktarılır. DriveBy analiz hizmeti kullanmaz. Aktarım kayıtları ve çevrimdışı kopyalar cihazda saklanır. Yükleme, cihazdaki kaynak dosyalara dokunmaz.

[Apache Lisansı 2.0](LICENSE)
