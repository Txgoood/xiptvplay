# XIPTV Play Android denetimi · 13 Aralık 2026

## Kapsam ve karar

- [Build 90](https://github.com/Txgoood/xiptvplay/actions/runs/47560063996) v1.5.37, [5090e50](https://github.com/Txgoood/xiptvplay/commit/5090e5048677da79525ebc2754045cedaabdc319), feat/tv-experience-2.0 dalında başarılı Actions #470. Başlangıçta bu dalda daha yeni commit yoktu. stabil-xiptcplay f84b539 sürüm kodu 1 ve yalnızca MainActivity içerdiğinden Android tabanı olarak kullanılmadı. WebOS ve backend değiştirilmedi.
- [Build 91](https://github.com/Txgoood/xiptvplay/actions/runs/49101853286) v1.5.38, [53b6ca9](https://github.com/Txgoood/xiptvplay/commit/53b6ca922516fbf32c3f3f1c45cd8fa44f8e45b1). Ara sürüm. Aşağıdaki K1 nedeniyle kurulum için önerilmiyor.
- [Build 92](https://github.com/Txgoood/xiptvplay/actions/runs/49102446378) v1.5.39, [c7cb421](https://github.com/Txgoood/xiptvplay/commit/c7cb42169effa28e674939ba2ce0c02eb087cd20). [31 dosyalık fark](https://github.com/Txgoood/xiptvplay/compare/5090e5048677da79525ebc2754045cedaabdc319...c7cb42169effa28e674939ba2ce0c02eb087cd20).
- [Build 93](https://github.com/Txgoood/xiptvplay/actions/runs/49158371367) v1.5.40, [f3c0cdb](https://github.com/Txgoood/xiptvplay/commit/f3c0cdb4269491875fa60bd3b77bc4be5f41421b). [Build 90 sonrasındaki tüm kod değişiklikleri](https://github.com/Txgoood/xiptvplay/compare/5090e5048677da79525ebc2754045cedaabdc319...f3c0cdb4269491875fa60bd3b77bc4be5f41421b).
- Kaynak incelemesi Android oynatıcı, React/Capacitor geçişi, depolama, indirmeler, profil, IPTV ve katalog akışları ile sürüm sürecine odaklandı. Tüm kaynak satırları veya tüm üçüncü taraf bağımlılıkları için eksiksiz denetim iddiası yoktur.

## 18 bulgu ve yapılan düzeltmeler

Öncelikler veri kaybı, erişim, oynatma ve kullanım etkisine göre belirlendi. Birbirine bağlı belirtiler birlikte sayıldı.

| Kod | Öncelik | Bulgu ve değişiklik |
|---|---|---|
| K1 | Kritik | Build 35 işareti yoksa ilk açılış playlistleri ve katalogları silebiliyordu. Temizleme kaldırıldı. Açılışta boş okuma sonucu mevcut kayıtların üzerine yazılmıyor. |
| K2 | Kritik | Aynı dosya adında eski indirme kesilip hata halinde silinebiliyordu. Dahili ve USB hedefinde yeni dosya atomik olarak ayrılıyor. |
| Y1 | Yüksek | Erken açılan parça menüsü boş kalabiliyordu. Açık menü Media3 parça ve durum olaylarında yenileniyor. |
| Y2 | Yüksek | Profil ayrımı olmadan URL hash değerine göre devam kaydı tutuluyordu. Yeni anahtar profil ve URL içerik özetiyle oluşturuluyor. Eski ana profil kaydı ve profil geçmişi başlangıç değeri olabiliyor. |
| Y3 | Yüksek | Sunucu değişiminden önce başlayan katalog isteği yeni kaynağa yazabiliyordu. Revizyon ve kaynak denetimi eklendi. |
| Y4 | Yüksek | İzinli çocuk içeriği, benzer içerikler ve favori kategori adlarında yetişkin filtresi eksikti. Başlık ve kategori denetimleri uygulandı. |
| Y5 | Yüksek | İptal edilen indirme bekleme sonrasında tekrar başlayabiliyordu. Her deneme öncesi iptal kontrolü ve aynı kimlikli görevler için tekilleştirme eklendi. |
| Y6 | Yüksek | Tamamlanmış video sondan açılabiliyor, oynatıcı boşta iken kayıt ezilebiliyordu. Bitişte yerel konum sıfırlanıyor, canlı akış ve boşta kayıt ayrıldı. |
| Y7 | Yüksek | Eksik sayaç içeren eski playlistte toLocaleString çağrısı ekranı tamamen durdurabiliyordu. Eksik sayı artık çizgiyle gösteriliyor. |
| O1 | Orta | Dil tercihleri başlangıçta sıfırlanıyordu. Ses dili, yazı dili ve kapalı seçimi profil bazında saklanıyor. Kaynak değişiminde eski seçim geçersiz kılınıyor. |
| O2 | Orta | DASH modülü ve yerel harici altyazı bağlantısı eksikti. Media3 1.8.0 DASH ve aynı adlı altyazılar eklendi. |
| O3 | Orta | Geçici ağ ve sunucu hataları sonrasında oynatıcı duruyordu. Bağlantı, zaman aşımı, HTTP 408 ve 5xx için en çok iki ek hazırlama denemesi var. 401, 403, 404 ve 429 körlemesine tekrarlanmıyor. |
| O4 | Orta | Kaydedilen aktif playlist açılışta okunmadan temizleniyordu. İlk durum artık kayıtlı seçimden kuruluyor. |
| O5 | Orta | Başarısız Xtream yüklemeleri sınırsız kısmi katalog tutabiliyordu. En çok iki kayıt ve sonraki erişimde beş dakika yaş sınırı uygulandı. |
| O6 | Orta | Aynı hedefe eski odak denemeleri yarışabiliyordu. Yalnız son istek geçerli, pencere odağı kaybında iptal ediliyor. |
| O7 | Orta | Bazı hata mesajları ham ağ ayrıntılarını günlük veya köprüye aktarabiliyordu. Xtream, indirme tekrarı ve oynatıcı başlatma mesajları sadeleştirildi. Tüm loglar için gizlilik garantisi verilmez. |
| O8 | Orta | En yeni kategori sırası daima en eski yıla göre hesaplanıyor ve diğer sekmelerin yıllarını kullanıyordu. Yıl dizini etkin sekmede ve yalnızca gerektiğinde oluşturuluyor. |
| D1 | Düşük | Türkçe kategori filtresi kapalıyken gereksiz normalleştirme yapılıyordu. Bu yol artık erken dönüyor. |

## Ses ve altyazı

Android ekranı parça listesini doğrudan Media3 üzerinden alıyor. React içindeki örnek dil dizileri gerçek oynatıcı menüsünü beslemiyor. APK normalde doğrudan sağlayıcı adresini kullanıyor. Önceki altyazı iletişim kutusu açıldığı anda kullanılabilirliği sabitliyordu. Sonraki onTracksChanged olayları yalnız düğme saydamlığını güncelliyordu. Bu, menünün geç gelen izleri kaçırmasını açıklıyor. Kullanıcının sorunlu yayınında hangi etkenin devrede olduğu örnek olmadan belirlenemedi.

Yeni seçim doğrudan grup ve parça indeksiyle uygulanır. Seçim yolunda yeniden hazırlama veya başa sarma yoktur. Dil eksikse Ses 1 veya Altyazı 1 gösterilir. Media3 tarafından bildirilen desteklenmeyen izler işaretlenir. Ayrıştırıcının hiç bildirmediği izler listelenemez. Harici dosyalar yerel videonun yanında aynı kök isimle, isteğe bağlı .tr veya .en ekiyle aranır. Örnek video.tr.srt, video.en.vtt. ASS ve SSA için bağlantı eklendi. Biçimlendirme ve efektler doğrulanmadı. Çevrimiçi dosya seçici eklenmedi.

PGS, VobSub, DTS, AC3 ve EAC3 için evrensel destek garantisi yok. FFmpeg ile AC3, EAC3 ve DTS örnekleri üretildi ve bilgisayarda çözüldü. Android donanımı ve ses çıkışı doğrulanmadı. HLS indirme kodu ayrı sesli manifesti sessiz kaydetmemek için reddediyor. Çevrimiçi alternatif izlerin tamamını çevrimdışı pakete dönüştürme kapsam dışı kaldı.

## Denetim yöntemi ve kapsam sınırları

Toplam 2 kritik, 7 yüksek, 8 orta ve 1 düşük öncelikli bulguya kod düzeltmesi uygulandı. Bu sayı üretimde bağımsız olarak yeniden üretilen müşteri hatası sayısı değildir. K1, K2, Y2, Y3, Y7 ve O8 bildirilen belirtiler incelenirken ayrıca saptandı. Eski kayıtlar silinmedi. Ana profil için önceki konum değerleri korunuyor. Önceki ortak anahtarlar profili belirtmediğinden başka bir profilin kendi geçmişinde olmayan eski konumu kime ait olduğu bilinmeden aktarmadım.

- React, TypeScript ve Vite kontrolleri, otomatik sağlayıcı yönlendirmesi, başarısız kayıt, eşzamanlı silme, favori kategori, çocuk erişimi, geçmiş ve indirme regresyonları çalıştırıldı. Üretim paketinde 500 kB üzeri parçalar için Vite uyarısı sürüyor.
- scripts/android-storage-smoke.py üretim paketinde Android köprüsünü taklit eder. İki açılışta 11 sentetik anahtarın değerleri korundu. Bunlar iki katalog, playlistler, seçili bağlantı, silinen kimlikler, ayarlar, favoriler, test profili, indirme kaydı, geçmiş ve arayüz tercihini kapsıyor. PIN doğrulaması, biyometrik giriş ve Drive yedeğinin geri yüklenmesi bu testte yok.
- scripts/android-catalog-smoke.py üretim CSS dosyası, gerçek sanal ızgara ve medya kartı ile çalıştı. 1920×1080 Chromium'da 70.000 öğelik film ve dizi listelerinin her birinde 40 aşağı basışı, 25 tekrar, bırakma ve Enter sınandı. Üç sütunda tekil adımlar doğruydu. Tekrarlar sonunda 78 poster DOM'daydı. Bıraktıktan 180 ms sonraki odak ve kaydırma, sonraki 1,6 saniyede aynı kaldı. Sentetik posterler ağdan indirilmedi. 390 ve 840 piksel genişlikte dokunarak film kartı açma olayı geçti. TV donanımında kare hızı veya güç tüketimi ölçülmedi.
- Arama dizini yalnızca sorgu varken etkin sekme için oluşturuluyor. Varsayılan görünümde gereksiz filtre kopyası ve tarih taramaları azaltıldı. Katalogda aynı kimliğe sahip farklı nesnelerin arama metni birbirini ezmiyor.
- #91 üzerinde iki Android oynatıcı testi geçti. #92'de #90 ve #91 üzerine iki güncelleme, yeniden açılış ve dosya içeriği kontrolleri geçti. Akış testi başarısız oldu. İndirilen #92 test APK'sında FFmpeg çıktısı olan HLS ana listesinde iki ses girdisi vardı ancak EXT-X-STREAM-INF yoktu. #93 deterministik bir ana liste kullanıyor. Bu test üretim hatası, sağlayıcının gerçek HLS listesinin bozuk olduğunu göstermez.
- APK kurulum testi ve tarayıcı veri testleri birbirinden bağımsızdır. ADB hedefi 192.168.3.42:5555 bağlantıyı reddetti. Xiaomi TV Box ve Galaxy Z Fold 7 üzerinde hiçbir uygulama kaldırılmadı, kurulmadı veya veri değiştirilmedi.

## Cihazda kalan doğrulamalar

1. Kurulu sürümü kaldırmadan Android güncelleme ekranını kullanın. Ayrı kurulum veya kaldırma istenirse işlemi durdurun. Önce ve sonra playlist, profil, PIN, favori, geçmiş, dil, indirme ve kaldığı yer kayıtlarını karşılaştırın.
2. Daha önce menüsü boş kalan bir film ve dizi bölümünde ses ve CC menülerini hem açılışta hem oynarken deneyin. Dil değişiminde zamanın korunmasını, altyazı kapatmayı ve sonraki bölümde doğru dili kontrol edin. Aynı işlemleri ağ kapalıyken yerel videoyla tekrarlayın.
3. Canlı kanal geçişi, uzun süreli oynatma, bağlantı kaybı, USB indirme, duraklatma ve yeniden başlatmayı gerçek sağlayıcı ile sınayın. Sağlayıcı adresi değişirse düzenleme akışı yeni kataloğu doğrulamalı. 403 için hesap veya yetki, 404 için adres güncelliği incelenmeli.
4. Çocuk profilinde erişim, yaş doğrulaması, yetişkin filtreleri, gerçek kumanda tekrarı, uzun listeler ve katlanabilir cihazda yön değişimi fiziksel cihaz bekliyor. Anahtar sözcük filtresi etiketsiz içerik için yaş sınıflandırma garantisi vermez.

İleride çevrimdışı HLS paketleme, donanım kodek matrisi, uzun süreli bellek ölçümü ve gerçek Drive geri yükleme senaryoları önceliklidir. Yeni derlemelerde Actions bağımlı olduğu önceki APK arşivinin süresini kontrol edin.

## APK ve imza doğrulama

- [v1.5.40 Build 93 APK arşivi](https://github.com/Txgoood/xiptvplay/actions/runs/49158371367/artifacts/16694682795) 13 Mart 2027'ye kadar GitHub'da saklanacak. ZIP içindeki app-debug.apk kullanıcı uygulamasıdır. Test APK'sı gerekmez.
- Paket com.xiptvplay.app, versionCode 93, versionName 1.5.40, minSdk 24. Ayarlarda Engine v4.2.8 olarak gösteriliyor. Android Media3 bağımlılıkları 1.8.0. Java 21 ve Node 22 kullanıldı. Mevcut stableDebug ve Actions secret korundu.
- SHA-256 sertifika özeti `4cdbe5a278ff649d336a840cb7f7879a772802086f22c01887c1de1e32854721`
- APK SHA-256 `f9345d0eb97645091fec5bb2199248de5532b62f91244bb3c98364802a4f11c9`
- ZIP SHA-256 `cd2575fa170d426bf26c602491800a854cd2b3e33cf1b6fd5ca4a5deed0cba5c`
- Actions apksigner ve aapt kontrolleri geçti. Ayrıca #90–93 için indirilen dört GitHub arşivinin özeti, APK v2 imza bloğu, RSA imzası, içerik bloklarının SHA-256 değeri ve sertifika eşitliği bağımsız kontrol edildi. Bu karşılaştırma cihazdaki APK'nın gerçekten aynı sertifikayı kullandığını doğrudan ölçmez.
- GitHub'da 66 Node testi geçti. Gradle testDebugUnitTest, assembleDebug ve assembleDebugAndroidTest tamamlandı. Yerel üretim paketi yanında GitHub APK'sından çıkarılan web paketi de iki açılışlı sentetik kayıt testinden geçti. Android test APK'sından çıkarılan MKV ve MP4 dosyalarında ikişer AAC ve altyazı izi, MPEG-TS, HLS ve DASH örneklerinde Türkçe ve İngilizce AAC izleri FFprobe ile doğrulandı.
- Medya testlerinin sınırı ses izi değişikliklerini işiterek veya altyazı piksellerini görüntü karşılaştırmasıyla doğrulamamalarıdır. Aynı AAC örnekleri farklı dil etiketleriyle kullanıldı. Testler izleri, seçim parametrelerini ve oynatıcı durumunu ölçer.

## Android 15 emülatör sonuçları

Actions #473 başarıyla tamamlandı. API 35 Pixel 6 profilinde iki bağımsız emülatör kullanıldı.

| Güncelleme | adb install -r ve uygulama açılışı | Özel dosya içeriği ve tekrar açılış | Android oynatıcı testleri |
|---|---|---|---|
| [#90 → #93](https://github.com/Txgoood/xiptvplay/actions/runs/49158371367/job/151222197540) | Geçti | Geçti | 3/3 |
| [#92 → #93](https://github.com/Txgoood/xiptvplay/actions/runs/49158371367/job/151222197272) | Geçti | Geçti | 3/3 |

1. Yerel MPEG-TS, HLS ve DASH örneklerinin her birinde ses menüsü açıldı, en az iki giriş kontrol edildi, farklı bir satır seçildi ve oynatıcı hazır duruma geldi.
2. Çevrimdışı MKV ve MP4 üzerinde iki ses ve iki gömülü altyazı, ayrı MP4 üzerinde harici SRT ve VTT sınandı. Duraklatılmış oynatıcıda seçim parametreleri, konumun 250 ms tolerans içinde kalması ve altyazı kapatma doğrulandı.
3. Oynatma, duraklatma, kontrollerin gizlenmesi, yön değişimi, arka plandan dönme ve sonraki bölüm akışları geçti.

Bu kurulumlarda eski APK'nın özel indirme dizinine test dosyası yazıldı. Güncellemeden ve yeniden açılıştan sonra içeriği karşılaştırıldı. Gerçek profil, PIN ve indirilen videoların cihaz üstünde karşılaştırılması henüz yapılamadı.

## Değişen dosyalar

Build 90 ile Build 93 arasındaki 38 dosya aşağıdadır. Sonradan eklenen bu denetim raporu ve durum güncellemesi APK içeriğini değiştirmez.

```text
.github/workflows/main.yml
.gitignore
AGENTS.md
PROJECT_STATUS.md
android/app/build.gradle
android/app/src/androidTest/java/com/xiptvplay/app/NativePlayerControlsTest.java
android/app/src/main/java/com/xiptvplay/app/DownloadTarget.java
android/app/src/main/java/com/xiptvplay/app/NativeDownloadPlugin.java
android/app/src/main/java/com/xiptvplay/app/NativeMediaPlayerPlugin.java
android/app/src/main/java/com/xiptvplay/app/NativePlayerActivity.java
android/app/src/main/java/com/xiptvplay/app/TrackPolicy.java
android/app/src/test/java/com/xiptvplay/app/DownloadTargetTest.java
android/app/src/test/java/com/xiptvplay/app/TrackPolicyTest.java
scripts/android-catalog-smoke.py
scripts/android-emulator-smoke.sh
scripts/android-player-controls-smoke.sh
scripts/android-storage-smoke.py
scripts/check-android-update.py
scripts/generate-player-test-video.sh
src/App.tsx
src/components/player/VideoPlayerModal.tsx
src/components/screens/CatalogScreen.tsx
src/components/screens/FavoritesScreen.tsx
src/components/screens/PlaylistsScreen.tsx
src/services/catalogDiscovery.ts
src/services/downloadManager.ts
src/services/familyProfiles.ts
src/services/smartTrFilter.ts
src/services/storage.ts
src/services/tvNavigation.ts
src/services/xtreamClient.ts
tests/android-data-preservation.test.ts
tests/android-update.test.ts
tests/catalog-discovery.test.ts
tests/download-queue.test.ts
tests/merged-branch-regression.test.ts
tests/smartTrFilter.test.ts
tsconfig.json
```
