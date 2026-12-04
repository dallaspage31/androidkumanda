# Kumandan v3.1.0

**Kumandan** (`dallaspage31/androidkumanda`), Sony Android TV (özellikle Sony RMF-TX310E kumandalı televizyonlar) için geliştirilmiş reklamsız medya tarayıcısı, ADB gerektirmeyen ana ekran (Launcher), telefonsuz yerel ADB TV hızlandırıcı, gelişmiş kumanda tuş eşleyici ve yerel ağ (LAN) yönetim konsolu uygulamasıdır.

## v3.1.0 Yenilikleri

- **Telefonsuz On-TV Yerel ADB Motoru (`127.0.0.1:5555`):** Telefon veya bilgisayar bağlamadan, doğrudan TV üzerinden ADB yetkisi alarak sistem düzeyinde optimizasyon yapar.
- **Tek Tuş Sony KD-55XF9005 Safe Debloat (~500 MB RAM Tasarrufu):** HDMI, tuner, ayarlar ve WebView bileşenlerini koruyarak ~40 gereksiz Sony/Google arka plan paketini uyutur; stok Google Launcher'ı dondurma (0ms geçiş) ve tüm işlemleri tek tuşla geri açma desteği sunar.
- **Erişilebilirlik Oto-Koruma:** Kumandan Erişilebilirlik Servisi için yerel ADB üzerinden kesintisiz koruma sağlar.
- **USB Flash APK & Yedekleme Desteği:** Telefon/ağ olmadan doğrudan TV'ye takılı USB bellekten APK kurma, ayarları USB'ye yedekleme ve USB'den geri yükleme imkânı sunar.

## Öne Çıkan Özellikler

### 1. Android TV Launcher & Home Koruması
- **ADB'siz Home Koruması:** Erişilebilirlik Servisi üzerinden `Home` tuşunu yakalayarak stok reklamlı TV ana ekranı yerine doğrudan Kumandan ana ekranını açar.
- **Hızlı Web Girişleri:** YouTube TV, tabii, PuhuTV, TRT Canlı, Kick, Twitch, Plex gibi sitelere tek tıkla erişim ve özel kısayol ekleme.
- **Favori & Gizli Uygulamalar:** Uzun basış (`OK`) menüsü ile uygulamaları favorilere sabitleme veya listeden gizleme.
- **Hızlı TV Araçları:** Üst ve alt çubuktan doğrudan Tarayıcı, HDMI Giriş Seçici, RAM Temizleme, TV Ayarları ve Kumandan Ayarlarına erişim.

### 2. Reklamsız TV Tarayıcısı
- **Reklam & Yönlendirme Koruması:** Reklam, bahis ve pop-up alan adlarını ağ ve navigasyon katmanında engeller; şüpheli yönlendirmeler için üst uyarı çubuğu sunar.
- **TV Kumandasına Uygun Sanal İmleç:** D-Pad ile kontrol edilebilen 3 kademeli imleç hızı (Hassas, Dengeli, Hızlı) ve tam ekran HTML5 video desteği.
- **Esnek Tarayıcı Araçları:** Masaüstü (PC) / TV User-Agent geçişi, sayfa yakınlaştırma (%100–%150), önbellek/çerez temizleme, ayna (mirror) alan adı algılama ve telefondan tarayıcıya metin/URL gönderme.

### 3. Sony RMF-TX310E Tuş Eşleyici (Key Remapper) & Watchdog
- **Kısa & Uzun Basış Kuralları:** İstenmeyen `TV`, `Amazon`, `Netflix`, `Google Play`, `Guide` veya renkli tuşları tamamen engelleyin ya da uygulama açma, tarayıcı/site açma, HDMI giriş seçme, Home/Geri/Son Uygulamalar gibi işlevlere atayın.
- **Kolay Tuş Öğrenme:** 3 kez basarak güvenli öğrenme, 1 kez basarak hızlı öğrenme (`⚡`), son yakalanan tuşlar geçmişi ve hazır **Sony RMF-TX310E** tuş şablonları.
- **Sony TV Watchdog & Canlı TV (`tvx`) Engelleme:** Yanlışlıkla açılan `com.sony.dtv.tvx` ve stok partner uygulamalarını arka planda yakalayıp geri döndürür.
- **Acil Sıfırlama:** Erişilebilirlik kapalıyken veya takılma anında kumandadan 4 kez `EXIT` tuşuna basarak tüm kuralları güvenle sıfırlayabilirsiniz.

### 4. LAN Web Konsolu (`:8765`)
- TV ile aynı Wi-Fi/LAN ağındaki telefon veya bilgisayardan `http://<TV_IP>:8765` adresine girerek:
  - Kablosuz (USB'siz) APK yükleme ve kurma
  - Tuş kurallarını, tarayıcı kısayollarını ve ayarları düzenleme
  - TV tarayıcısına uzaktan yazı/arama gönderme
  - Canlı tanı loglarını (`keyCode` / `scanCode`) görüntüleme ve kopyalama
  - Opsiyonel PIN koruması ile web paneli güvenliği sağlama

### 5. GitHub OTA Güncellemeleri
- Ayarlar → **Güncelleme, Web & Loglar** sekmesinden `https://api.github.com/repos/dallaspage31/androidkumanda/releases/latest` (veya özel APK/JSON URL) üzerinden yeni sürümleri kontrol edip doğrudan TV'ye indirip kurabilirsiniz.

## Derleme ve Test

```bash
chmod +x gradlew
./gradlew testDebugUnitTest assembleRelease --no-daemon
```

Çıktı APK dosyası `app/build/outputs/apk/release/app-release.apk` konumunda oluşturulur.
