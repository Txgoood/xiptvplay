# XIPTV Play — Android geliştirme talimatı

## Tek resmî Android geliştirme dalı
- **Branch:** `feat/tv-experience-2.0` (görünür adı: **tek dal birleştirme**).
- **Repo:** `Txgoood/xiptvplay`.
- **Referans sürüm:** `v1.5.37`, Android `versionCode=90`.
- **Geçmiş kaynak dallar:** `fix-series-on-build248-20261101` (dizi/katalog temeli) ve `fix-download-cancel-season-queue` (indirme/depolama/oynatıcı çalışmaları). Bunlar geçmiş referans olarak saklanır; yeni özellik geliştirme veya APK derlemesi bu dallarda yapılmaz.
- **LG webOS:** ayrı repo, `Txgoood/xiptvplaywebosnew`; Android dalındaki kaynaklarla karıştırma.
- Yeni sohbette önce bu dosyayı, `PROJECT_STATUS.md` dosyasını ve güncel branch durumunu oku. Ardından istenen değişikliğe başla.

## Değişiklik öncesi ve sonrası
1. GitHub üzerinden ilgili kaynakları incele, çalışan davranışı koru; gerekirse eski iki dala bak.
2. Tek dalda değişiklik yap. Özellikle iki parmakla yakınlaştırma, download Range retry, native depolama istatistikleri, M3U sezon/bölüm toparlama, Xtream global dizi taraması, bölüm süreleri ve profillerin çalışmasını koru.
3. `npm run lint`, `node --import tsx --test tests/*.test.ts`, web build, Android Gradle ve GitHub Actions kontrollerinin sonuçlarını gerçek durumuyla bildir; doğrulanmamışı başarılı olarak sunma.
4. Her APK sürümünde monoton artan Android `versionCode` ve `versionName` kullan; uygulamanın `applicationId` değeri `com.xiptvplay.app` kalmalı.
5. Yalnızca onaylanmış mevcut sabit imza sertifikası ile APK yayınla. **Anahtarı koda koyma; `ANDROID_DEBUG_KEYSTORE_BASE64` secret'ı korunmalı.** İmza farklıysa APK'yı güncelleme olarak sunma.
6. Son yapılan gerçek değişiklikleri, commit ve doğrulanmış APK bağlantısını `PROJECT_STATUS.md` içinde güncelle. Başarılı derleme doğrulanamıyorsa bunu açıkça yaz.

## GitHub Actions
Build #90 temeli 5090e5048677da79525ebc2754045cedaabdc319, Actions #470. Geçmiş dallar da workflow tetikleyebilir. Yalnızca doğrulanmış Android dalına gönder.

## Değiştirilemez güncelleme şartı
- İlk APK #90 üzerine, sonrakiler bir önceki yayımlanan APK üzerine kurulmalıdır. Ayrı paket, yeni anahtar, uygulamayı kaldırma, veri temizleme ve sürüm düşürme yasaktır.
- stableDebug, Actions imzalama yöntemi ve sertifika SHA-1 7C:0C:EA:F5:56:EA:01:51:64:D6:66:D0:75:3B:00:6B:2E:4C:82:B5 korunur. Anahtar yoksa dur ve bildir. Her APK için apksigner ve aapt ile imza, paket, artan sürüm adı ve kodunu doğrula.
- Workflow başlığı XIPTV Play Android – vSürüm – Build No – kısa açıklama biçiminde olmalı. Önceki APK indirme adımını son onaylı Actions run-id ve artifact adıyla güncelle. Süresi dolmadan onaylı APK'yı güvenle arşivle. Emülatörde ve yetkili ADB varsa cihazda adb install -r ile gerçek güncellemeyi doğrula.
- Playlist ve sunucu bilgileri, profiller, favoriler, geçmiş, devam konumları, indirilen filmler/diziler ve dosyaları, PIN ve ebeveyn kontrolleri, dil ve ayarlar korunmalı. Geriye uyumlu, tekrarlanabilir veri geçişi kullan. Güncellemeden önce ve sonra her grubu kontrol et. Kimlik bilgileri ve anahtarları kaydetme veya loglama.
