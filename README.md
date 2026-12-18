# Kumandan v4.0.0

**Kumandan** (`dallaspage31/androidkumanda`), Sony Android TV (özellikle MediaTek MT5891 / 2 GB RAM / Android 9 / RMF-TX310E kumandalı KD-55XF9005) için geliştirilmiş **yerel donanım oynatıcılı (Media3 ExoPlayer)** reklamsız TV tarayıcısı, hafif & mikrofonlu TV klavyesi, ADB'siz ana ekran (Launcher), telefonsuz yerel ADB hızlandırıcı, kumanda tuş eşleyici ve LAN yönetim konsoludur.

## v4.0.0 Yenilikleri (Büyük Mimari Geçiş)

- **Yerel Donanım Oynatıcı (`NativePlayerActivity` — Media3 ExoPlayer 1.4.1):** Artık videolar WebView / Chromium MSE yerine doğrudan IPTV uygulamalarının kullandığı donanım hızlandırmalı **ExoPlayer + SurfaceView** motorunda oynar. `HDFilmCehennemi` (`fastplay.mom` + `X-Sp`), `DiziBOX` (`molystream /embed/sheila/` + `Referer`) ve `DiziMag` (`japierdolevid` / `epikplayer` + `.vtt`/`.srt` altyazı) yayınları otomatik yakalanıp **ses kopması, donma ve başa sarma olmadan** yerel oynatıcıya aktarılır.
- **Sony KD-55XF9005 (2 GB RAM) Özel Tampon & Kurtarma:** 24 MB tavanlı `DefaultLoadControl` (15–45 sn tampon), `setEnableDecoderFallback(true)`, otomatik yeniden bağlanma ve istenirse tek tıkla **Dış Oynatıcıda Aç (VLC / Just Player / Kodi / Nova)**.
- **Gerçek "Kaldığın Yerden Devam Et" (`positionMs`):** Her bölümün süresi ve kalınan dakikası otomatik kaydedilir; tokenlı yayın adresleri değişse bile bölüm yeniden açıldığında kalınan saniyeden başlar.
- **Tarayıcı Kilitlenme & İmleç Onarımı:** `[data-id]` odak tuzağı ve tuş başına 500 düğümlü `getComputedStyle` kasılması kaldırıldı, klasik **beyaz ok imleci** (30fps, yumuşak hızlanma, kilitlenme korumalı) getirildi, kaydırma sırasında araç çubuğu zıplaması ve `killBackgroundProcesses` donması tamamen temizlendi, `<select>` (DiziBOX `/2/`, `/3/` kaynak listesi) için yerel TV menüsü ve `onRenderProcessGone` kurtarması eklendi.
- **%100 Kural & Ayar Koruması:** Kayıtlı tüm tuş kuralları, PIN/LAN ayarları ve özel kısayollar aynı imza sertifikasıyla (`versionCode=9`) yükseltmede eksiksiz korunur.

## Önceki Sürümlerden Gelen Temel Özellikler

- **Ücretsiz Film & Dizi Kısayolları + Otomatik Ayna (Mirror) Takibi:** `HDFilmCehennemi`, `DiziBOX`, `DiziMag`, `FilmMakinesi`, `HDFilmizle`, `JetFilmizle`, `Dizipal`, `Dizigom`, `DDizi`.
- **Kumandan Hafif & Sesli TV Klavye (`KumandanKeyboardService`):** Emojisiz, mikrofonla sesle yazma (`tr-TR`) destekli hafif TV klavyesi.
- **Telefonsuz On-TV Yerel ADB Motoru (`127.0.0.1:5555`) & Safe Debloat (~500 MB RAM Tasarrufu).**
- **Sony RMF-TX310E Tuş Eşleyici, LAN Web Konsolu (`:8765`), USB Yedekleme & GitHub OTA.**

## Derleme ve Test

```bash
gradle testDebugUnitTest assembleRelease --no-daemon
```
