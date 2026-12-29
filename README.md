# Kumandan v4.3.0

**Kumandan** (`dallaspage31/androidkumanda`), Sony Android TV (MediaTek MT5891 / 2 GB RAM / Android 9 / RMF-TX310E) için geliştirilmiş **yerel donanım oynatıcılı (Media3 ExoPlayer 1.4.1)** reklamsız TV tarayıcısı, hafif & mikrofonlu TV klavyesi, ADB'siz ana ekran (Launcher), yerel ADB hızlandırıcı, kumanda tuş eşleyici ve LAN yönetim konsoludur.

## v4.3.0 Yenilikleri (Robot Doğrulama Teşhisi, Debloat Uyum Onarımı & Sistem Performansı)

- **Tarayıcı & Google Uyumu Tek Tuş Onarımı (`TvBoosterManager.repairWebAndGoogleCompat`):** Önceki debloat çalışmalarında uyutulmuş olabilecek Sony web/Vewd ve Google Feedback/Sync paketlerini (`WEB_AND_GOOGLE_COMPAT_ENTRIES`) Sony çöplerini bozmadan geri açar; `Chrome/WebView/Play Services` durumunu doğrular ve `animator_duration_scale` değerini `0.5x` yapar (`0.0x` ayarı Chromium'un `prefers-reduced-motion` sinyali vermesine ve doğrulama çarklarının takılmasına neden olabiliyordu).
- **Uyutulan Paketleri Gör & Aç (`📋 Uyutulan Paketleri Gör & Aç`):** Hızlandır sekmesinden TV'de `pm list packages -d` ile uyutulmuş tüm paketleri okunaklı etiketleriyle görüp tek tek geri açabilirsiniz.
- **Canlı Robot Doğrulama & WebView Teşhisi (`BrowserDiagnostics`):** Tarayıcı araç menüsünden WebView Chromium sürümünü (Android 9 Chrome 138 EOL sınırı dahil), canlı HTTP `Date` saat kaymasını (`±90 sn`), uyutulmuş uyumluluk paketlerini, `animator_duration_scale` değerini ve CGNAT/ortak IP test ipuçlarını tek ekranda gösterir.
- **Sistem Geneli Erişilebilirlik & CPU/RAM Optimizasyonu:**
  - `accessibility_service_config.xml`: Kullanılmayan `flagRetrieveInteractiveWindows` kaldırıldı ve `notificationTimeout` 150 ms'ye çıkarıldı (TV'deki tüm tarayıcılar ve uygulamalar için gereksiz Accessibility Tree yükü azaltıldı).
  - `KumandanAccessibilityService`: Her D-Pad/OK/Geri/Ses basışının log arabelleğini doldurup CPU harcaması giderildi.
  - `KumandanKeyboardService`: Her yön tuşunda 48 tuşun baştan çizilmesi yerine yalnızca eski ve yeni odaklanan 2 tuş güncellenir.
  - `LauncherActivity` & `MainActivity`: RAM temizleme arka plana taşındı, Play Services/Chrome/WebView/Asistan korunur, bloklayan `System.gc()` ve `WebView.clearCache` sızıntısı giderildi; `LanWebServer.getLocalIpAddress()` 10 sn önbelleklendi.
- **Tarayıcı & Donanım Oynatıcı İyileştirmeleri:** Aynı alan adındaki gizlenmiş reklam/bahis yönlendirmeleri (`/git/`, `/go/`, `/out/`, `/reklam/`, `out.php`) popup/yönlendirme kalkanıyla sessizce engellenir; `%65` yüklemede erken Akıllı Odak hazırlığı ve temiz doğrulama imleci geçişleri eklendi; `NativePlayerActivity` bölüm bitiminde odak doğrudan `Sonraki Bölüm` butonuna gider ve kumandanın fiziksel `STOP` tuşunu destekler.
- **%100 Kural & Ayar Koruması:** Tüm kayıtlı tuş eşlemeleri ve özel kısayollar aynı imza sertifikasıyla (`versionCode=12`) eksiksiz korunur.

## Önceki Sürümlerden Gelen Temel Özellikler

- **Gerçek WebView Kimliği, Popup Kalkanı & Doğrulama Koruması (`v4.2.0`).**
- **Tampon Testi (`24/48/64/96 MB`), Kaynak Değiştirme/Failover, Token Yenileme, `+85s` İntro Atla & `Sonraki Bölüm` (`v4.1.0`).**
- **Yerel Donanım Oynatıcı (`NativePlayerActivity`), Hafif & Sesli TV Klavye, Telefonsuz Yerel ADB Motoru & Safe Debloat, Tuş Eşleyici, LAN Web Paneli (`:8765`), USB Yedekleme & GitHub OTA.**

## Derleme ve Test

```bash
gradle testDebugUnitTest assembleRelease --no-daemon
```
