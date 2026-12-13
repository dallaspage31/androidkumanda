# Kumandan v3.2.0

**Kumandan** (`dallaspage31/androidkumanda`), Sony Android TV (özellikle Sony RMF-TX310E kumandalı KD-55XF9005 televizyonlar) için geliştirilmiş reklamsız akıllı TV tarayıcısı, hafif & mikrofonlu TV klavyesi, ADB gerektirmeyen ana ekran (Launcher), telefonsuz yerel ADB hızlandırıcı, kumanda tuş eşleyici ve yerel ağ (LAN) yönetim konsolu uygulamasıdır.

## v3.2.0 Yenilikleri

- **Ücretsiz Film & Dizi İzleme Kısayolları + Otomatik Ayna (Mirror) Alan Adı Takibi:** Varsayılan Hızlı Giriş kısayolları `HDFilmCehennemi`, `FilmMakinesi`, `HDFilmizle`, `JetFilmizle`, `DiziBOX`, `Dizipal`, `Dizigom` ve `DDizi` olarak yenilendi; adres değişimlerinde tek tıkla **Güncel Adresi Bul (Google)** ve otomatik kısayol güncelleme çubuğu eklendi. Mevcut kullanıcı kısayolları ve kayıtlı tüm tuş kuralları yükseltmede %100 korunur (`kumandan_rules_autobackup.json` ek güvencesiyle).
- **Klasik Kumanda Dostu Çift Gezinme Modu (`Akıllı Odak` ↔ `İmleç`):**
  - **Akıllı Odak Modu (`🎮 Akıllı`):** TV ok tuşlarıyla doğrudan posterler, bölüm/kaynak butonları, arama kutuları ve video oynatıcıları mavi odak çerçevesiyle atlar; imleçle uğraşmadan tek tıkla seçim yapar.
  - **Geliştirilmiş İmleç Modu (`🎯 İmleç`):** Hassas mikro adım + yumuşak ivmelenme, tıklanabilir hedef üzerinde yeşil halka geri bildirimi ve CSS iç kaydırma desteği sunar.
  - Sayfa içinde **OK tuşuna 500ms basılı tutarak** bulunduğunuz noktada iki mod arasında anında geçiş yapabilir, `Oynat/Duraklat`, `İleri/Geri Sar` medya tuşlarını ve `Geri` ile CSS tam ekran video çıkışını kullanabilirsiniz.
- **Kumandan Hafif & Sesli TV Klavye (`KumandanKeyboardService`):**
  - Emojisiz, GIF'siz, sıfır görsel şişkinlik (<2 MB RAM) ve **Mikrofonla Sesle Yazma (`tr-TR`)** destekli dahili Android TV klavyesi.
  - Sol/sağ uçtan satır içi hızlı atlama (wrap-around), site/arama kısayol çipleri (`.com`, `.nl`, `.to`, `.live`, `.biz`, `izle`, `türkçe dublaj`, `1080p`) ve kumanda renkli/medya tuşu kısayolları içerir.

## Önceki Sürümlerden Gelen Temel Özellikler

- **Telefonsuz On-TV Yerel ADB Motoru (`127.0.0.1:5555`) & Safe Debloat (~500 MB RAM Tasarrufu):** HDMI, tuner, ayarlar, ses servisleri ve WebView korunarak gereksiz Sony/Google arka plan yüklerini tek tıkla uyutur ve geri açar; `WRITE_SECURE_SETTINGS` ile Erişilebilirlik Servisini otomatik aktif tutar.
- **Sony RMF-TX310E Tuş Eşleyici & Watchdog:** Kısa/uzun basış kuralları, 1x/3x güvenli tuş öğrenme ve yanlışlıkla açılan `Canlı TV (tvx)` / partner uygulamalarını geri döndürme.
- **LAN Web Konsolu (`:8765`), USB Flash Yöneticisi & GitHub OTA:** Aynı ağdan uzaktan metin gönderme, USB'den `.apk`/`.json` yedek kurma ve GitHub Releases üzerinden tek tıkla güncelleme.

## Derleme ve Test

```bash
chmod +x gradlew
./gradlew testDebugUnitTest assembleRelease --no-daemon
```
