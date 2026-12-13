# Kumandan v3.3.0

**Kumandan** (`dallaspage31/androidkumanda`), Sony Android TV (özellikle Sony RMF-TX310E kumandalı KD-55XF9005 televizyonlar) için geliştirilmiş reklamsız akıllı TV tarayıcısı, hafif & mikrofonlu TV klavyesi, ADB gerektirmeyen ana ekran (Launcher), telefonsuz yerel ADB hızlandırıcı, kumanda tuş eşleyici ve yerel ağ (LAN) yönetim konsolu uygulamasıdır.

## v3.3.0 Yenilikleri

- **Streaming Kaynak/Player Yakalayan Yeni Akıllı Odak (`BrowserSmartNav`):** Merkez mesafesi yerine gerçek AABB kenar izdüşümüne geçildi; `HDFilmCehennemi`, `FilmMakinesi`, `DiziBOX`, `HDFilmizle` ve `cursor: pointer` kaynak/bölüm sekmeleri ile `iframe` oynatıcıları asla atlanmaz, tembel yüklenen `data-src` oynatıcılar tek basışta açılır.
- **3 Katmanlı Hibrit Video Kontrolü:** Video üzerine odaklanıp oynatmayı başlattığınızda **Video Kontrolü** aktif olur; **OK** ile Oynat/Duraklat, **◀/▶** ile ±10 sn sarma, **OK basılı tutarak** imlece geçme, **▲/▼/Geri** ile gezinmeye dönme ve evrensel medya tuşları cross-origin iframe oynatıcılarında da çalışır.
- **Ses Kopması & Başa Sarma Düzeltmesi (Tampon Kapasitesi Korunarak):** Tam ekranda `WebView` görünür katman altında canlı tutulup HLS zamanlayıcılarının kısılması engellendi; `RENDERER_PRIORITY_IMPORTANT`, medya `AudioFocusRequest`, segment hızlı yolu (`.ts`/`.m4s`/`/hls/`) ve sınırlandırılmış kozmetik temizlikle yayın kararlılığı sağlandı.
- **▶️ İzlemeye Devam Et + ⚡ Sinema Modu + Midnight Glass Arayüz:** Açılan içerikler otomatik kaydedilip Launcher ve Tarayıcı Hızlı Giriş'e gelir; **⚡ Sinema** butonuyla araç çubuğu gizlenip arka plan RAM'i ferahlatılır ve video maksimum ekrana alınır.

## Önceki Sürümlerden Gelen Temel Özellikler

- **Ücretsiz Film & Dizi İzleme Kısayolları + Otomatik Ayna (Mirror) Takibi:** Kayıtlı tüm kullanıcı tuş kuralları ve kısayollar yükseltmede %100 korunur.
- **Kumandan Hafif & Sesli TV Klavye (`KumandanKeyboardService`):** Emojisiz, mikrofonla sesle yazma (`tr-TR`) destekli hafif Android TV klavyesi.
- **Telefonsuz On-TV Yerel ADB Motoru (`127.0.0.1:5555`) & Safe Debloat (~500 MB RAM Tasarrufu):** Sistem çekirdek bileşenlerini koruyarak gereksiz Sony/Google yüklerini uyutur; `WRITE_SECURE_SETTINGS` ile Erişilebilirlik Servisini canlı tutar.
- **Sony RMF-TX310E Tuş Eşleyici & LAN Web Konsolu (`:8765`) + GitHub OTA:** Kısa/uzun basış kuralları, Canlı TV/partner koruması, USB yedekleme ve tek tıkla GitHub Releases güncellemesi.

## Derleme ve Test

```bash
gradle testDebugUnitTest assembleRelease --no-daemon
```
