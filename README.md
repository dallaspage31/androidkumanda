# Kumandan v4.2.0

**Kumandan** (`dallaspage31/androidkumanda`), Sony Android TV (MediaTek MT5891 / 2 GB RAM / Android 9 / RMF-TX310E) için geliştirilmiş **yerel donanım oynatıcılı (Media3 ExoPlayer 1.4.1)** reklamsız TV tarayıcısı, hafif & mikrofonlu TV klavyesi, ADB'siz ana ekran (Launcher), yerel ADB hızlandırıcı, kumanda tuş eşleyici ve LAN yönetim konsoludur.

## v4.2.0 Yenilikleri (Tarayıcı Kimliği, Doğrulama Uyumu & Popup Kalkanı)

- **Gerçek Sistem WebView Kimliği (`BrowserIdentity`):** Sahte/sabit `Chrome/124.0.0.0 (X11; Linux x86_64)` User-Agent kaldırıldı. Varsayılan olarak TV'nin kendi orijinal `WebSettings.getDefaultUserAgent()` kimliği kullanılır (`TLS`, `Sec-CH-UA`, `navigator.platform` ve WebGL tutarlı). İsteğe bağlı Masaüstü modu açıldığında bile TV'de kurulu gerçek Chromium sürümünü kullanır.
- **Doğrulama Sayfası Koruması & Temiz JS:** Anti-bot kontrollerini tetikleyen `window.open` üzerine yazma kaldırıldı. Cloudflare/Turnstile/hCaptcha/reCAPTCHA altyapısı ile `about:srcdoc` izinli listeye alındı; doğrulama sayfalarında tüm JS enjeksiyonları atlanır ve kutucuğa manuel tıklamak için geçici imleç açılır. Çerezler (`cf_clearance` dahil) sayfa bitiminde ve duraklatmada kalıcı olarak diske yazılır (`CookieManager.flush()`).
- **Gerçek Popup / `target="_blank"` Kalkanı & Alt Çerçeve Ayrımı:** `setSupportMultipleWindows(true)` + sıfır sızıntılı `onCreateWindow` inceleme probu ile reklam açılır pencereleri ana sekmeyi ele geçirmeden engellenir. `shouldOverrideUrlLoading` artık iframe (`!isForMainFrame`) gezintilerini dış yönlendirme olarak engellemez ve sahte banner göstermez.
- **Reklam MP4 Otomatik Açılış Koruması (`StreamSniffer.shouldAutoOpenStream`):** Bilinmeyen alan adlarındaki kısa reklam/promo MP4 klipleri artık `NativePlayerActivity`'yi otomatik açmaz.
- **WebView Motor Bilgisi & Fiziksel Dokunma Zamanlaması:** Tarayıcı araç menüsünde kurulu Chrome/WebView sürümü ve Android 9 güncelleme uyarısı gösterilir; `TvCursorLayout` `ACTION_DOWN` → 65 ms → `ACTION_UP` parmak dokunma dizisi gönderir.
- **%100 Kural & Ayar Koruması:** Tüm kayıtlı tuş eşlemeleri ve özel kısayollar aynı imza sertifikasıyla (`versionCode=11`) eksiksiz korunur. Tek seferlik `browser_migrated_v42` geçişi yalnızca kimlik/yönlendirme ayarını güvenli varsayılana çeker.

## Önceki Sürümlerden Gelen Temel Özellikler

- **Tampon Testi (`24/48/64/96 MB`), Kaynak Değiştirme/Failover, Token Yenileme, `+85s` İntro Atla & `Sonraki Bölüm` (`v4.1.0`).**
- **Yerel Donanım Oynatıcı (`NativePlayerActivity`), Hafif & Sesli TV Klavye, Telefonsuz Yerel ADB Motoru & Safe Debloat, Tuş Eşleyici, LAN Web Paneli (`:8765`), USB Yedekleme & GitHub OTA.**

## Derleme ve Test

```bash
gradle testDebugUnitTest assembleRelease --no-daemon
```
