# Kumandan v5.0.0

**Kumandan** (`dallaspage31/androidkumanda`), Sony Android TV (MediaTek MT5891 / 2 GB RAM / Android 9 / RMF-TX310E) için geliştirilmiş **gömülü Mozilla GeckoView (Firefox 153 ESR)** + yedek Sistem WebView çift motorlu TV tarayıcısı, **yerel donanım oynatıcılı (Media3 ExoPlayer 1.10.1)** akış oynatıcı, hafif & mikrofonlu TV klavyesi, ADB'siz ana ekran (Launcher), yerel ADB hızlandırıcı, kumanda tuş eşleyici ve LAN yönetim konsoludur.

## v5.0.0 Yenilikleri (Gömülü Firefox 153 ESR / GeckoView Çift Motor Mimarisi)

- **Gömülü Mozilla GeckoView — Firefox 153 ESR (`org.mozilla.geckoview:geckoview-armeabi-v7a:153.0.20260810162159`):** Android 9'da Chrome/WebView 138'de kalma sınırını aşmak için modern TLS 1.3, HTTP/3, ES2025/2026 JS ve güncel Web API motorunu doğrudan APK içine gömer.
- **Tek Tuş Çift Motor Geçişi (`🦊 Firefox 153 ESR ↔ 🌐 Sistem WebView`):** Varsayılan motor **Firefox 153 ESR**'dir; gerekirse Tarayıcı Araç Menüsü'nden veya Ana Ekran → Tarayıcı panelinden tek tuşla **Sistem WebView** yedeğine dönülebilir. Dinamik motor konteyneri sayesinde RAM'de yalnızca seçili motor açılır; Launcher, Erişilebilirlik Servisi ve Klavye açılışında GeckoRuntime başlatılmaz (tembel tekil yükleme / lazy singleton).
- **2 GB RAM / Sony MT5891 Ayarı (`GeckoRuntimeHost`):** Fission/izole çoklu süreç kapalı (`fissionEnabled=false`, `isolatedProcessEnabled=false`, `appZygoteProcessEnabled=false`), `lowMemoryDetection=true`, `glMsaaLevel=0`, `suspendMediaWhenInactive=true` ve `onTrimMemory` ağ/görsel önbellek temizliği ile 2 GB RAM TV'de kararlı çalışır; içerik süreci bellekten düşerse otomatik oturum kurtarma (`onCrash`/`onKill`) açık sayfayı yeniden yükler.
- **İzole Firefox WebExtension Köprüsü (`assets/kumandan_ext/`):**
  - Sayfa ortamından tamamen izole içerik betiği (`content.js`) sayesinde Cloudflare / Turnstile doğrulama sayfalarına kesinlikle dokunulmaz ve normal sayfalarda da `window.*` kirletilmeden Akıllı Odak, İmleç, Oynatıcı Kontrolleri, Bölüm Bulucu ve Kozmetik Reklam Temizleyici çalışır.
  - Arka plan betiği (`background.js`), `webRequest.onBeforeRequest` ile `AdBlockEngine` kurallarını doğrudan ağ katmanında uygular ve `webRequest.onSendHeaders` ile gerçek `Referer` / `Cookie` / özel başlıkları yakalayarak **Media3 ExoPlayer 1.10.1** donanım oynatıcısına kusursuz aktarır.
- **OTA & LAN Hazırlığı:** `OtaUpdater` zaman aşımı ve `LanWebServer` APK yükleme sınırı (200 MB) gömülü GeckoView APK boyutuna göre genişletildi.
- **%100 Kural & Ayar Koruması:** Tüm kayıtlı kumanda tuş kuralları (`rules_json`), kısayollar ve izleme geçmişi aynı imza sertifikasıyla (`versionCode=13`) eksiksiz korunur; mevcut kurulumlar üzerine doğrudan güncellenir.

## Önceki Sürümlerden Gelen Temel Özellikler

- **Robot Doğrulama Teşhisi, Tek Tuş Uyum Onarımı & Sistem Geneli CPU/RAM Optimizasyonu (`v4.3.0`).**
- **Gerçek WebView Kimliği, Popup Kalkanı & Doğrulama Koruması (`v4.2.0`).**
- **Tampon Testi (`24/48/64/96 MB`), Kaynak Değiştirme/Failover, Token Yenileme, `+85s` İntro Atla & `Sonraki Bölüm` (`v4.1.0`).**
- **Yerel Donanım Oynatıcı (`NativePlayerActivity`), Hafif & Sesli TV Klavye, Telefonsuz Yerel ADB Motoru & Safe Debloat, Tuş Eşleyici, LAN Web Paneli (`:8765`), USB Yedekleme & GitHub OTA.**

## Derleme ve Test

```bash
gradle testDebugUnitTest assembleRelease --no-daemon
```
