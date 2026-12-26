# DriveBy aktarım motoru

0.3.0-alpha, Google Drive’a dosya yüklemeyi ve Drive dosyalarını çevrimdışı kaydetmeyi ortak bir işçi havuzunda yürütür. Varsayılan sınır üç, ayarlanabilir aralık bir ile beştir. Bir Drive oturumuna aynı anda tek parça gönderilir. Aktif işler açık slotları doldurur, biten veya iptal edilen iş slotunu geri verir. OkHttp bağlantıları yeniden kullanır.

| Dosya | Sorumluluk |
| --- | --- |
| `DriveModel.kt`, `TransferPool.kt` | Kuyruk, işçi sınırı, hesap denetimi, öncelik, duraklatma, iptal, yeniden deneme |
| `TransferPolicy.kt` | Süre başına ağ bayt sayısı, ağ durumu, pil ve sıcaklık sinyalleri |
| `DriveApi.kt` | Sayfalı listeleme, Drive oturum sorgusu, yükleme ve Range indirme, boyut ve MD5 doğrulaması |
| `TransferStorage.kt` | Room kuyruk anlık görüntüsü, indirme kayıtları, son 30 yükleme özeti, yerel kopyalar |
| `TransferService.kt` | Android bildirimli veri aktarım servisi ve süresi geçmiş yarım indirmeler için WorkManager işi |
| `DrivePanels.kt`, `MainActivity.kt` | Aktarım ve çevrimdışı ekranları, hız ve kalan süre tahmini |

Room, kuyrukta dosya kimliğini, yerel URI’yi, hedefi, Drive oturumunu, son kayıtlı ilerlemeyi, boyutu, önceliği ve deneme sayısını saklar. Oturum adresleri Android Keystore anahtarıyla şifrelenir. OAuth belirteçleri bellektedir. Önceki işlemin Drive dosya kimliği korunur. Drive sunucusunun bildirdiği ofset, yerel ilerleme kaydından önceliklidir. Yetki veya oturum süresi dolduğunda, yeni oturum aynı uzak kimlikle başlatılabilir. Yerel dosya değiştiyse aktarım durur.

Yüklemeler uygulamaya özel geçici alana dosya başına hazırlanır. İndirme bellekte tek parça olarak tutulmaz. Sağlama toplamı bilinen bir indirme yeniden denendiğinde eski parça aynı uzak içerik için kullanılır. Sunucu Range yerine tam yanıt döndürürse yerel parça baştan yazılır. Başarılı kopya kullanıcıya açılmadan önce boyut, varsa MD5 doğrulanır. Çevrimdışı alan sınırı yeni indirme öncesinde denetlenir. Elle kaydedilmiş dosyalar kendiliğinden atılmaz.

Otomatik mod mevcut bağlantı, toplam uygulama ağ hızı, pil tasarrufu, düşük şarj, sıcaklık ve Drive kota yanıtlarına bakar. Normal değişiklikler arasında 20 saniye bekler. Sınır düşerse başlamış işler sürer ve yeni iş alımı azaltılır. HTTP 429 ve geçici hatalarda yeniden denemeler sınırlıdır. Sunucu bekleme süresi verdiğinde buna uyulur.

### Cihazda doğrulanması gerekenler

| Senaryo | Beklenen davranış |
| --- | --- |
| PDF ve büyük videoları karışık sırayla gönder, aynı anda bir Drive dosyasını çevrimdışı kaydet | İşçi sayısı seçili sınırı aşmaz. Hedefte dosya boyutu ve içerik korunur. |
| Aktarım sürerken ana ekrana dön ve ekranı kilitle | Android izin verdiği sürece bildirimli servis aktarımı sürdürür. |
| Bağlantıyı kes, geri getir ve Wi-Fi ile mobil veri arasında geçiş yap | Uygulama açık ve erişim geçerliyken yeniden denemeler Drive’dan onaylanan konumu sorgular. |
| Aktarım sırasında işlemi sonlandır veya telefonu yeniden başlat | Uygulamayı aç, aynı Google hesabına bağlan ve ilgili işi yeniden dene. İptal edilmiş yüklemeler yeniden kuyruğa girmez. |
| Uçak modunda çevrimdışı kopyayı aç | Android’de dosya biçimine uygun bir görüntüleyici varsa kopya açılır. Yerel kopyayı kaldırmak Drive dosyasını silmez. |
| Pil tasarrufu, ısınma ve dolu depolama | Otomatik sınır azalır veya işlem hata durumu gösterir. Kaynak korunur. |

### Bu alfa için kalan işler

- Yeniden başlatma ve süreç ölümü sonrasında aktarım aynı hesapla uygulama içinden sürdürülür. WorkManager bakım işini yürütür. Oturum açmadan otomatik dosya aktarımı yapılması bu alfa kapsamında doğrulanmış değildir.
- Çevrimdışı kaydetme dosya düzeyindedir ve kopyalar salt okunur paylaşılır. Klasör sabitleme, değişiklik izleme, eşitleme ve çakışma çözümü sonraki çalışma kapsamındadır.
- Ağ hızına dayanan işçi tahmini vardır. Gecikme ölçümü, katı Wi-Fi kuralı, yön bazında bant genişliği kotaları ve ayrı pil politikası henüz mevcut değildir. Hız ve süre ekranındaki değerler tahmindir.
- Drive listelemesi 100 dosyalık sayfalar getirir. Kalıcı dizin metaverisi önbelleği, küçük resimler ve artımlı değişiklik takibi henüz mevcut değildir.
- Aktarım geçmişi son 30 kapatılmış yükleme grubunu gösterir. İndirme ilerlemesinin yüzde ve bitiş tahmini ile indirme geçmişi ayrı geliştirme gerektirir.
- Sahte HTTP sunucusu ve işçi havuzu testleri, gerçek bir telefon veya Google hesabıyla çalışma testi yerine geçmez. Çok GB’lık dosyalar, ağ geçişi, yeniden başlatma, CPU, bellek, aktarım hızı ve pil etkisi için cihaz ölçümü gerekir.
