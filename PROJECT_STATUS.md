# XIPTV Play Android — Proje durumu / Tek Dal Birleştirme

**Resmî Android dalı:** `feat/tv-experience-2.0`
**Yeni sürüm** `v1.5.41 (versionCode 94)`

[Kaynak 898a3a2](https://github.com/Txgoood/xiptvplay/commit/898a3a234d9a677f29cabc2955aa77d6e11db70f) · [Actions #475](https://github.com/Txgoood/xiptvplay/actions/runs/52925733971) · [Güncelleme APK](https://github.com/Txgoood/xiptvplay/actions/runs/52925733971/artifacts/18313955603)

- Media3, oynatma listesi ile dosya biçimi uyuşmazsa bir kez alternatif okuma yöntemini dener. HTTP 403 yanıtında formatı değiştirmez.
- Çözücü başlatılamadığında alternatif çözücü ve ses hatasında uygun başka parça denenir. Ek DTS veya TrueHD yazılım çözücüsü yok.
- Ses ve altyazı menüsü sıra numarasını gösterir. Ses parçası düğmesine uzun basmak teknik bilgileri açar. Film detayında son oynatmadaki parçalar profil ve adres bazında gösterilir.
- Cihazda kontrol edilecekler arasında yanlış uzantılı yayınlar, PGS çizimi, ses geçişi ve profil kayıtları bulunuyor. Uygulamayı kaldırmadan güncelleyin.
- [Build 93 orijinal arşivi](https://github.com/Txgoood/xiptvplay/actions/runs/49158371367/artifacts/16694682795) · [Build 93 kaynak kodundan kurtarma APK'sı](https://github.com/Txgoood/xiptvplay/actions/runs/52925733971/artifacts/18313576569). Kurtarma sürüm kodu 95 yalnızca 94'ten eski davranışa dönmek içindir. Sonraki normal sürümde en az 96 kullanın. Kurtarma kurulumu fiziksel cihazda test edilmedi.

[Build 93 denetimi](ANDROID_AUDIT.md)

Build 90 ve 93 üzerine emülatör güncellemeleri, özel test dosyasının korunması ve oynatıcı testleri geçti. Gerçek hesap ile oturum devamı ve cihazdaki yayınlar ayrıca doğrulanmalı.

## Kaynak karşılaştırması (4 Kasım 2026)
- Baz: `fix-series-on-build248-20261101`, Android v1.4.11 (19).
- Diğer kaynak: `fix-download-cancel-season-queue`, Android v1.4.9 (17).
- İncelenen Git ağaçlarında 177 dosya/her dal; **165 aynı içerikte, 12 farklı içerikte**; sadece bir dalda bulunan dosya yok.
- Ayrıca geçmişten farklı commit geçmişleri mevcuttu. Bu işlem bir Git merge commit değildir: ana dal tabanında kaynak bazlı kontrollü birleştirmedir.
- Eski kaynak dallar değiştirilmedi.

| İncelenen farklı dosya | Dizi dalındaki fark | İndirme dalındaki fark | Birleşim kararı |
|---|---|---|---|
| `.github/workflows/main.yml` | v1.4.11 (19) ve iki dal için push | v1.4.9 (17) | Sadece tek dal push, birleşim etiketli yeni sürüm |
| `android/app/build.gradle` | v1.4.11, aynı appId ve stableDebug | v1.4.9, aynı appId ve stableDebug | v1.4.13 / code 21, aynı paket ve imza şartı |
| `android/app/src/main/java/com/xiptvplay/app/DownloadFilesPlugin.java` | Dosya konumu açma | + gerçek Android disk StatFs ölçümü | İndirme dalından tamamı |
| `android/app/src/main/java/com/xiptvplay/app/NativeDownloadPlugin.java` | Native indirme akışı | Range istekleri ve tekrar deneyerek devam ettirme | İndirme dalından tamamı |
| `src/App.tsx` | Başlangıç/senkronizasyon | + disk ölçümünün Android köprüsünden okunması | İndirme dalından tamamı; mevcut fonksiyonlar aynı |
| `src/components/screens/DownloadsScreen.tsx` | İndirilen dosya miktarına göre hatalı boş alan | Gerçek cihaz kullanılan/boş alanı, diğer kullanım | İndirme dalından tamamı |
| `src/components/screens/SeriesDetailModal.tsx` | Dizi başlığı, poster ve sezon etiketlerinde güncel yapı | Mod açılırken state sıfırlama ve yüklenirken eski bölümleri gizleme | Dizi dalının tasarımı + state sıfırlama |
| `src/components/screens/SettingsScreen.tsx` | Gradle'dan dinamik sürüm + engine sürümü | Gradle'dan dinamik sürüm, engine satırı yok | Dizi dalı (engine sürümü korunur) |
| `src/data/mockData.ts` | Sabit 128 GB toplam disk | Gerçek ölçüme kadar toplam ve boş 0 | İndirme dalı |
| `src/services/iptvService.ts` | Güvenli dizi kimliği, M3U sezon/bölüm çıkarımı, süre iletimi | Genel Xtream detay + önceki tek bölüm fallback | Dizi dalı; yanlış ID ve katalog kaybını önler |
| `src/services/xtreamClient.ts` | Tüm dizileri kapsayan tarama, bölüm sayıları, daha fazla süre alanı | Sınırlı dizi kategorisi taraması / az süre alanı | Dizi dalı |
| `tests/episode-duration.test.ts` | Genel bölüm süresi fallback testleri dâhil | Temel süre format testleri | Dizi dalı |

**İki dalda zaten birebir aynıydı:** `NativePlayerActivity.java` içinde 1×–3× iki parmakla yakınlaştırma ve oynatıcı; `episodeDuration.ts`; Vite sürüm enjeksiyonu ve diğer ortak dosyalar. Özellikle altyazı, ses, profiller, favoriler, playlist, ebeveyn kontrolü, yedekleme, diğer indirmeler ve UI ortak dosyalarının Git blob SHA'ları eşitti.

## Korunan kritik fonksiyonlar
- **Oynatıcı:** Media3 native oynatıcı, iki parmakla yakınlaştırma, kontroller, ses/altyazı seçenekleri.
- **İndirmeler:** Arka plan servisleri, durdurma/devam, kuyruk, Range ile kesintiden devam etme, bildirimler.
- **Depolama:** Telefonun gerçek iç depolama kapasitesi/boş alanı, indirmelerin uygulama listesinde ayrılması.
- **Dizi:** Xtream global arama, kategori içerikleri, sezon ve bölüm sayıları, M3U'dan doğru dizi kimliğiyle sezon/bölüm oluşturma, alternatif süre alanları.
- **Aile/katalog:** Profil/PIN, çocuk kısıtları, playlist yönetimi, katalog, favoriler ve izleme geçmişi (ortak dosyalar aynen korunmuştur).
- **Sürüm / güncelleme:** Gradle sürümü ayarlarda otomatik görünür; tek APK paketi `com.xiptvplay.app`, sabit sertifika zorunluluğu.

## Doğrulama sınırları ve kalan riskler
- Kaynak dosyalarının karşılaştırılması işlevsel cihaz testinin yerine geçmez.
- Depolama istatistikleri `StatFs` Android user-data partition ölçümüdür; cihaz üreticisinin depolama ekranındaki yuvarlama farklı olabilir.
- `episode_run_time` bölüm bazında kesin süre yerine dizi genel ortalama süresi olabilir.
- Mevcut telefon APK'sı farklı sertifikayla imzalanmışsa yalnızca yeni versionCode kurulum uyuşmazlığını gidermez; eski uygulamayı silmeden imzayı doğrula.
- CI başarılı olmadan yeni APK çalışıyor denilmez.
- Daha önceki iki dalda çalışıp yeni birleşimde başarısız olan bir özellik tespit edilirse önce Git dosyası farkı ve test logu incelenir; eski dallar korunur.

## 4 Kasım 2026 — İndirilenlerde izleme ilerlemesi
- v1.4.13 (21): tamamlanmış film ve dizi indirmelerinde mevcut profilin izleme geçmişinden kalan süre, yüzde çubuğu ve `İzlendi` etiketi gösterilir.
- Kaynaklar: `src/services/downloadWatchProgress.ts`, `src/components/screens/DownloadsScreen.tsx`, `src/App.tsx`, `src/services/watchHistory.ts`.
- `tests/download-watch-progress.test.ts` yeni regresyon testi eklendi.
- Yalnızca tamamlanmış indirmeler için görüntülenir; dosyanın indirme yüzdesi izleme ilerlemesi sanılmaz.
- Android yerel oynatıcısında mevcut son oynatma konumu, oyuncu kapanıp uygulamaya dönüldüğünde izleme geçmişine yazılır. Fiziksel cihaz testi bekleniyor.

## 5 Kasım 2026 — Katalog yenileme ve süreler
- Xtream film/dizi kategori istekleri ikişer yürütülür. Hata halinde tek istekle devam edilir; dizi genel taraması ve önceki katalog koruması sürer.
- Film ve dizi kartlarında süre gösterilir. Bölüm listesi, bölüm süresi eksik olduğunda varsa dizi genel süresini yaklaşık olarak işaretler.
- Sağlayıcı süreleri önceliklidir. TMDB yedeği, katalogda görünen kartlarla sınırlı mevcut iş kuyruğunu kullanır.
- Başarılı önceki APK: [v1.4.13 · GitHub Actions #315](https://github.com/Txgoood/xiptvplay/actions/runs/41779831292).
- Değişiklik commit'i: `f663380`. Tür denetimi, katalog testleri, web derlemesi, Gradle ve APK imza doğrulaması geçti. Fiziksel cihazda yenileme süresi henüz ölçülmedi.
- [v1.4.14 (22) · GitHub Actions #316](https://github.com/Txgoood/xiptvplay/actions/runs/42073808321) · [app-debug APK paketi](https://github.com/Txgoood/xiptvplay/actions/runs/42073808321/artifacts/13435834795).

## 5 Kasım 2026 — Sağlayıcı detayından süre okuma
- Android, toplu katalogda süre yoksa görünür film ve dizi kartları için Xtream detay uçlarını sırayla sorgular. Video akışı açılmaz.
- Film ve bölüm için sağlayıcının saniye ve iç medya üstverisi alanları okunur. Dizide genel süre eksikse mevcut bölüm sürelerinin medyanı yaklaşık süre olarak kullanılır.
- v1.4.15 (23), commit `e60f970`. Tür denetimi, süre testleri, web derlemesi, Gradle ve APK imza doğrulaması geçti. Euroturk ile fiziksel cihaz testi henüz yapılmadı. [Derleme #317](https://github.com/Txgoood/xiptvplay/actions/runs/42076360446) · [APK paketi](https://github.com/Txgoood/xiptvplay/actions/runs/42076360446/artifacts/13437404833).

## 5 Kasım 2026 — Android oynatıcı hareketleri
- Zaman çubuğunun sağında +10 sn düğmesi. Görüntünün sağ ve sol yarısına çift dokunma sırasıyla +10 ve −10 saniye sarar.
- Sağda dikey hareket medya sesini, solda dikey hareket oynatıcı penceresinin parlaklığını ayarlar. İki parmakla yakınlaştırma ve kontrol katmanı ayrı kalır.
- v1.4.16 (24), commit `a5916f6`. Katalog testleri, web derlemesi, Gradle, APK imzası ve gerçek videoyla emülatör hareket testleri geçti. Fold 7 üzerinde fiziksel test bekleniyor. [Derleme #318](https://github.com/Txgoood/xiptvplay/actions/runs/42078660833) · [APK paketi](https://github.com/Txgoood/xiptvplay/actions/runs/42078660833/artifacts/13438913571).

## 5 Kasım 2026 — Oynatılan içerik süreleri
- Sağlayıcıdaki bölüm/film süresi önceliklidir. Yoksa oynatıcıdan öğrenilen gerçek süre, daha sonra yaklaşık TMDB süresi gösterilir.
- Süreler tek yerel önbellekte en fazla 1000 kayıtla sınırlıdır; değişmeyen süre tekrar yazılmaz ve katalog için medya akışı açılmaz.
- Yerel oynatıcı sonraki bölüme geçmişse ilk bölümün kimliğine son bölümün süresi kaydedilmez. Sonraki bölümün otomatik geçişle öğrenilen süresi bu sürümde ayrıca kaydedilmez.
- v1.4.17 (25), commit `4cbe15e`. Süre kayıt testleri, web derlemesi, Android derlemesi, imza ve emülatör kontrolleri geçti. Fold 7 performansı henüz ölçülmedi. [Derleme #319](https://github.com/Txgoood/xiptvplay/actions/runs/42081821957) · [APK paketi](https://github.com/Txgoood/xiptvplay/actions/runs/42081821957/artifacts/13440912210).

## 5 Kasım 2026 — Katalog dizi afişleri
- Sağlayıcı afişi boş veya bozuk olduğunda, görünür dizi kartı mevcut TMDB eşleştirmesinden afişi veya arka plan görselini alır.
- Sonuçlar mevcut önbelleğe kaydedilir. Eşleşme yoksa başlıklı yer tutucu gösterilir. Katalog ve benzer içerik kartları aynı bileşeni kullanır.
- v1.4.18 (26), commit `d9fa166`. Katalog testleri, Android derlemesi, APK imzası ve emülatör kontrolleri geçti. Sağlayıcının gerçek kataloğunda afişler fiziksel cihazda henüz doğrulanmadı. [Derleme #320](https://github.com/Txgoood/xiptvplay/actions/runs/42087824977) · [APK paketi](https://github.com/Txgoood/xiptvplay/actions/runs/42087824977/artifacts/13444336532).

## 5 Kasım 2026 — Film afişleri
- Film kartları da boş, varsayılan veya yüklenemeyen sağlayıcı afişlerinde mevcut TMDB afişi ve arka plan görseli yedeğini kullanır.
- v1.4.19 (27), commit `160acbe`. Katalog testleri, Android derlemesi, APK imzası ve emülatör kontrolleri geçti. Film afişleri gerçek katalogda fiziksel cihazda henüz doğrulanmadı. [Derleme #321](https://github.com/Txgoood/xiptvplay/actions/runs/42091307783) · [APK paketi](https://github.com/Txgoood/xiptvplay/actions/runs/42091307783/artifacts/13444094817).

## 13 Kasım 2026 — Mobil veride indirme
- Yalnızca Wi-Fi ayarı kalıcı olarak kaydedilir ve sıradaki manuel indirme başlarken Android servisine iletilir. Yeni zamanlanmış indirmeler bu ayarı varsayılan alır. Kayıtlı planlar kendi seçimini korur.
- Katalogdan aynı içeriği tekrar indirmek eski hata kaydını değiştirir.
- v1.4.20 (28), commit `bdeb3cb`. Otomatik testler, Android derlemesi, APK imzası ve emülatör kontrolleri geçti. Fiziksel cihazda hücresel indirme henüz doğrulanmadı. [Derleme #322](https://github.com/Txgoood/xiptvplay/actions/runs/43438528075) · [APK paketi](https://github.com/Txgoood/xiptvplay/actions/runs/43438528075/artifacts/14045076541).

## 13 Kasım 2026 — İndirme hızı ve ilerleme ölçümü
- Wi-Fi ve mobil veri aynı bağlantı, tampon ve yeniden deneme yolunu kullanır. Wi-Fi seçeneği yalnızca bağlantı iznini belirler.
- İlerleme bildirimi yaklaşık saniyede bir aktarım iş parçacığının dışında güncellenir. Uygulama içi hız hesabı Android'in ölçüm zamanını kullanır.
- v1.4.21 (29), commit `b4c99bd`. Derleme, otomatik testler, APK imzası ve emülatör kontrolleri geçti. Fiziksel cihazda aktarım hızı henüz ölçülmedi. [Derleme #323](https://github.com/Txgoood/xiptvplay/actions/runs/43444869294) · [APK paketi](https://github.com/Txgoood/xiptvplay/actions/runs/43444869294/artifacts/14046479649).

## 13 Kasım 2026 — Mobil veri indirme hızlandırması
- Mobil veride, sağlayıcı byte aralıklarını kabul ederse büyük dosyalar 2–4 bağlantıyla indirilir. Uyumsuz yanıt veya bağlantı hatasında tek bağlantıya dönülür.
- Wi-Fi indirme yolu ve bölüm kuyruğu korunur.
- v1.4.22 (30), commit `41992d4`. Android derlemesi, imza, dosya bütünlüğü testleri ve emülatör kontrolleri geçti. Mobil veride gerçek aktarım hızı henüz ölçülmedi. [Derleme #326](https://github.com/Txgoood/xiptvplay/actions/runs/43454368484) · [APK paketi](https://github.com/Txgoood/xiptvplay/actions/runs/43454368484/artifacts/14051709639).

## 17 Kasım 2026 — Sonraki bölüm ve izleme geçmişi
- Android oynatıcı, bölüm geçişlerinde önceki ve güncel bölümün konumunu ayrı kaydeder. Uygulamaya dönülünce izlenen bölümler kendi kimlikleriyle geçmişe yazılır.
- Dizi detayından açılan oynatıcı, sonraki sezonlar dahil sıradaki bölümleri alır. Yerel dosya kuyruğunun bölüm kimlikleri de geçmişe aktarılır.
- v1.4.23 (31), commit `ef09bd2`. Android derlemesi, imza ve emülatörde mevcut bölüm geçişi testi geçti. Punisher ve Geçmiş ekranının uçtan uca kontrolü Fold 7 üzerinde henüz yapılmadı. [Derleme #327](https://github.com/Txgoood/xiptvplay/actions/runs/43969141253) · [APK paketi](https://github.com/Txgoood/xiptvplay/actions/runs/43969141253/artifacts/14278076557).

## 17 Kasım 2026 — Geçmişten devam ve bölüm kuyruğu
- İzleme Geçmişi ve İzlemeye Devam Et, dizinin kendi listesinden sonraki bölümleri bulup oynatıcıya kimlikleriyle verir. Bölüm listesi alınamazsa mevcut bölüm açılır.
- v1.4.24 (32), commit `0d92416`. Tür denetimi, otomatik testler, Android derlemesi, imza ve genel emülatör testleri geçti. Geçmişten devam akışında eski kimlik, sezon geçişi ve liste alınamadığında mevcut bölümün açılması örnek verilerle kontrol edildi. Fold 7 üzerinde fiziksel kontrol yapılmadı. [Derleme #329](https://github.com/Txgoood/xiptvplay/actions/runs/43971424998) · [APK paketi](https://github.com/Txgoood/xiptvplay/actions/runs/43971424998/artifacts/14279800661).

## TV Experience 2.0 — v1.5.9 (Build 62)

- Build 61'in `feat/tv-experience-2.0` dalındaki HTML5 oynatıcı, geçmişteki konumu video bilgileri yüklendiğinde geri alır ve kapatırken son oynatma konumunu kaydeder.
- M3U bölüm ayrıştırması `S01E01` biçimindeki başlıkları yeniden tanır.
- Yerel kontrollerde TypeScript, Vite derlemesi ve 59 regresyon testi başarılı. Playwright Edge ile gerçek MP4 üzerinde film ve Xtream bölüm geçmişi, yenileme sonrası devam etme ve M3U bölüm listesi doğrulandı.
- İmzalı APK için [Android derlemeleri](https://github.com/Txgoood/xiptvplay/actions/workflows/main.yml). Fiziksel TV Box ve USB kontrolleri bekliyor.

## Android v1.5.38 – Build 91
- Doğrulanmış temel [#90](https://github.com/Txgoood/xiptvplay/actions/runs/47560063996), dal feat/tv-experience-2.0.
- Native Media3 seçim menüsü, dil tercihleri, yerel altyazılar, DASH, geçici bağlantı hataları, indirme çakışmaları ve çocuk profili filtreleri güncellendi.
- Sürüm ve APK denetimi ile önceki APK üzerine kurulum testi eklendi. Fiziksel cihaz ve gerçek kullanıcı verileri ayrıca doğrulanmalı.

## Android v1.5.39 – Build 92
- Build 91 ara sürümdür. Eksik Build 35 işaretinde eski playlist temizliği riski nedeniyle önerilmez.
- Başlangıç artık kayıt silmez. Seçili playlist, profil bazlı oynatma konumu, tercih ve geç gelen katalog yanıtları için koruma eklendi.
- #90 ve #91 üzerine ayrı güncelleme testleri, sertifika SHA-256 kontrolü, MPEG-TS, HLS ve DASH ses menüsü testleri eklendi.

## Android v1.5.40 – Build 93
- Film ve dizi kategorileri yıl sıralamasında kendi sekmesini kullanır. Arama dizini gerektiğinde oluşturulur. Eski, eksik sayaçlı playlistler açılabilir.
- #92 güncelleme ve açılış kontrolleri geçti. Test APK'sının HLS ana listesinde video varyantı eksikti. #93 bunu açıkça tanımlar ve alt listelerin segmentlerini doğrular.
