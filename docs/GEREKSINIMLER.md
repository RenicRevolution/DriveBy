# DriveBy • İlk sürüm gereksinimleri

DriveBy, Android telefondan Google Drive'a toplu dosya göndermeyi ve seçilmiş dosyalara internetsiz erişmeyi kolaylaştırır. Öncelik PDF, fotoğraf ve videodadır. İlk test cihazı Galaxy S24 Ultra'dır. Bu belge planlanan davranışı tanımlar.

## Kullanım akışları

1. Android paylaşım menüsünden veya Cihaz sekmesinden birden fazla dosya seç. Klasör seçimi için sistem dosya seçicisini kullan. Kalıcı erişim izni alınabiliyorsa sakla. Geçici izin sona ererse yeniden seçim iste.
2. Tek bağlı Google hesabını ve hedefi göster. İlk hedef olarak uygulamanın oluşturacağı DriveBy klasörünü öner. Kullanıcı erişilebilir bir alt klasörü sabitleyebilir veya yeni klasör oluşturabilir.
3. Hedefi, dosya sayısını ve biliniyorsa toplam boyutu göster. Alt klasör yapısını ve orijinal dosya biçimini koru. Fotoğraf ve videoları yeniden sıkıştırma.
4. Aynı adda dosya bulunursa atlama, ayrı kopya oluşturma ve açık onayla değiştirme seçeneklerini sun. Toplu karar yalnızca o işlemde geçerli olsun. Birden çok eşleşmede değiştirilecek dosya kimliği kesinleşmeden üzerine yazma.
5. Kullanıcı gönderimi başlattığında dosya bazında ilerleme, iptal ve başarısız işleri yeniden deneme sun. Uygulama yeniden açıldığında kuyruğu geri yükle. Büyük video yüklemelerinde kesinti sonrası sunucunun aldığı bayt sayısını kontrol ederek devam et.
6. Çevrimdışı kopyayı uygulama alanına veya kullanıcının seçtiği klasöre kaydet. Boyut ve son güncelleme zamanını göster. Düzenlenen dosya ancak kullanıcı istediğinde geri yüklenir. Bulut sürümü değişmişse yeniden onay al. Çevrimdışı kopyayı kaldırmak Drive dosyasını etkilemez.

## Yetkiler ve güvenlik

- İlk sürümde tek Google hesabı ve [drive.file kapsamı](https://developers.google.com/workspace/drive/api/guides/api-specific-auth) kullanılır. Drive görünümü, arama, kopyalama, taşıma ve yeniden adlandırma yalnızca uygulamanın erişebildiği öğeleri kapsar. Mevcut bir klasörün seçilmesi tüm içeriğine izin vermez. Mevcut öğeleri uygulamaya açmak için desteklenen seçim akışı gerçek cihazda doğrulanacak.
- Android Storage Access Framework kullanılır. Tüm dosyalara erişim izni istenmez. Genel cihaz dosyası erişimi ile Drive API yetkisi birbirinden bağımsızdır.
- Varsayılan işlem kopyalamadır. Cihazdan Drive'a yükleme hiçbir kaynak dosyayı silmez. Drive içinde taşıma yalnızca açık kullanıcı işlemiyle yapılır. Otomatik veya kalıcı silme yoktur.
- Aktarım sonunda dosya kimliğini, boyutu ve varsa ortak sağlama toplamını doğrula. Belirsiz sonuçta körlemesine tekrar yükleme yapma. Hesap bağlantısı kesilirse işleri durdur ve başka hesapla devam ettirme.
- Aracı sunucu, reklam ve izleyici yoktur. Erişim belirteçleri, devam oturumu adresleri ve imza sırları günlüklerde veya kaynak kodda yer almaz.
- Otomatik yedekleme, zamanlanmış senkronizasyon, Obsidian entegrasyonu ve hesaplar arası aktarım kapsam dışıdır. Başlatılmış bir aktarımı sürdürmek yeni bir eşitleme başlatmaz.

## Arayüz

Türkçe ve İngilizce. Material 3 ve One UI kullanım alışkanlıkları, tek elle erişilebilir eylemler, büyük dokunma alanları. Uygulama başlığında yalnızca DriveBy yer alır. Slogan kullanılmaz. Ana sayfada devam eden aktarım varsa üstte gösterilir. Dosya gönder düğmesi alt gezinmenin hemen üzerinde yer alır.

- Aktif aktarım kartı örnek ekranda 141 dp yerine 104 dp yüksekliğindedir. Dosya adı, aktarılan miktar, yüzde, ilerleme çubuğu ve duraklatma işlevi görünür kalır. Büyük yazıda kart gerekirse uzayabilir.
- Son dosyalar en yeni 10 öğeyi gösterir. “Tümü” bağlantısı sayı göstermeden daha eski kayıtları da içeren tam geçmişi açar. Standart telefon görünümünde üç tam satırdan sonra boşluk bırakılır. Dördüncü satırın üst kısmı hafifçe silik görünür. Kenarda kaydırma çubuğu yoktur.
- Yukarı kaydırıldığında kalan yedi dosyaya erişilir. Dosya gönder düğmesi ve alt gezinme sabit kalır. Son dosyanın tamamı düğmenin üstünde okunabilir. Üç veya daha az öğe varsa devam ipucu gösterilmez.

### Başlangıç temaları

Renk kodları, gönderilen basılı renk kartlarının fotoğraflarına göre belirlenen yaklaşık ekran karşılıklarıdır.

| Kullanım | Açık tema | Koyu tema |
| --- | --- | --- |
| Zemin | White #FFFFFF | Deep Indigo #19181E |
| Ana düğme, klasör, ilerleme | Old Rose #AC4964 | Salvia Blue #919DC7 |
| Düğme üzerindeki metin | #FFFFFF | #19181E |
| Ana metin | #281F23 | #F5F4FA |
| Yardımcı metin | #70636A | Neutral Gray #A2A5AF |
| Aktarım alanı | #F9ECF0 | #292B38 |
| İlerleme çubuğu zemini | #ECDDE3 | #474F69 |
| Ayırıcı | #EBE4E7 | #32313A |
| Alt gezinme zemini | #FAF8F9 | #201F26 |
| Seçili sekme ve vurgu metni | #903750 | #B6C3F0 |

Önizlemede normal metin için kontrol edilen renk çiftlerinin en düşük kontrastı açık temada 4,97:1 ve koyu temada 5,70:1. İlerleme çubuğu dolu ve boş bölümleri sırasıyla 4,12:1 ve 3,03:1. Gerçek cihazda büyük yazı boyutları, TalkBack etiketleri ve en az 48 dp dokunma alanları ayrıca test edilecek.

| Ekran | Ana görev |
| --- | --- |
| Ana Sayfa | Sabitlenmiş hedefe gönderme ve son dosyalar |
| Cihaz | İzin verilen klasörleri gezme ve çoklu seçim |
| Drive | Erişilebilir dosyaları arama ve yönetme |
| Çevrimdışı | Kopyaları açma, düzenleme ve elle geri yükleme |
| Aktarımlar | İlerleme, iptal, hata ve tekrar deneme |

## Teslim sırası

- **0.1 alpha** — Kotlin, Compose, Android 10+, yerel seçim ve aktarım önizlemesi. GitHub Actions ile derleme ve telefondan kurulabilen test APK'sı. OAuth denemesi için paket ve imza kimliğini sabitle.
- **0.2** — Google Cloud projesinde Drive API'yi etkinleştir. OAuth uygulama bilgilerini ve test kullanıcısını yapılandır. Android istemcisini io.github.renicrevolution.driveby ve APK'yı imzalayan sertifikanın SHA-1 değeriyle eşleştir. Tek hesapla giriş, klasör oluşturma ve PDF yükleme denemesi yap.
- **0.3–0.4** — Toplu aktarım, Room kuyruğu, WorkManager, uzun kullanıcı başlatmalı aktarımlar için Android sürümüne uygun yürütme, kesintiden devam ve çakışma yönetimi.
- **0.5–0.6** — Paylaşım menüsü, favoriler, çevrimdışı düzenleme ve Drive içi dosya işlemleri.
- **Kararlı sürüm** — Apache-2.0 lisansı, gizlilik belgesi, OAuth yayın koşulları, güvenli imzalama ve GitHub Releases üzerinden herkese açık APK. İmza anahtarını depodan ayrı yedekle. Güncelleme kurulumunu doğrula.

## S24 Ultra kabul testleri

| Deneme | Beklenen sonuç |
| --- | --- |
| Samsung Notes'tan PDF paylaş | Hedef seçilir, PDF Drive'da açılır ve kaynak korunur |
| Aynı isimli iki fotoğrafı ayrı klasörlerden gönder | Alt klasörler korunur, dosyalar birbirinin üzerine yazılmaz |
| Büyük video aktarılırken ağı kes ve geri getir | Onaylanmış bölüm korunur, tek eksiksiz video oluşur |
| Aktarımı iptal et ve uygulamayı yeniden aç | Kaynak korunur, iptal edilen iş kendiliğinden başlamaz |
| Uçak modunda PDF aç ve düzenle | İnternet geri gelince kullanıcı istemeden yükleme yapılmaz |
| Yerel ve uzak kopyayı ayrı ayrı değiştir | Geri yükleme öncesinde çakışma gösterilir |
| Hesap iznini iptal et | İşler durur, tekrar yetkilendirme sunulur |
| Yeni imzalı APK'yı eski sürümün üzerine kur | Uygulama güncellenir ve kuyruk korunur |
