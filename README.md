# Kumandan v4.1.0

**Kumandan** (`dallaspage31/androidkumanda`), Sony Android TV (MediaTek MT5891 / 2 GB RAM / Android 9 / RMF-TX310E) için geliştirilmiş **yerel donanım oynatıcılı (Media3 ExoPlayer 1.4.1)** reklamsız TV tarayıcısı, hafif & mikrofonlu TV klavyesi, ADB'siz ana ekran (Launcher), yerel ADB hızlandırıcı, kumanda tuş eşleyici ve LAN yönetim konsoludur.

## v4.1.0 Yenilikleri (Sade & Odaklı İyileştirme)

- **TV Tampon Testi & Profil Seçici (`BufferAdvisor` — `24 / 48 / 64 / 96 MB`):** TV'nin gerçek boş/toplam RAM'ini (`/proc/meminfo` + `ActivityManager.MemoryInfo`) ölçerek en güvenli tampon boyutunu önerir ve doğrudan `ExoPlayer` `DefaultLoadControl` tamponunu günceller.
- **Akıllı Token Yenileme (`Kaynağı Yenile`):** `HDFilmCehennemi` gibi sitelerde `X-Sp`/jeton süresi dolarsa (HTTP 401/403/410) tek tıkla bölüm sayfasını yenileyip **kaldığın saniyeden otomatik açar**.
- **Oynatıcı İçinden Kaynak Değiştirme + Otomatik Failover:** Yakalanan tüm akışlar oynatıcıya iletilir; bir kaynak hata verirse otomatik alternatife geçer veya OSD'deki **`Kaynaklar`** butonundan anında değiştirilir.
- **Dizi Konforu (`+85s İntro Atla` & `⏭ Sonraki Bölüm`):** Bölüm sayfasındaki sonraki bölüm bağlantısını yakalayıp son 40 saniyede ekranda tek tıkla geçiş düğmesi sunar.
- **Gizlilik Korumalı Akış Teşhis Günlüğü (`:8765` `/api/logs`):** Cookie/token gizleyerek HTTP durum kodlarını ve başlık adlarını loglar.
- **%100 Kural & Ayar Koruması:** Tüm kayıtlı tuş eşlemeleri ve özel kısayollar aynı imza sertifikasıyla (`versionCode=10`) eksiksiz korunur.

## Önceki Sürümlerden Gelen Temel Özellikler

- **Yerel Donanım Oynatıcı (`NativePlayerActivity`):** `HDFilmCehennemi`, `DiziBOX`, `DiziMag` akışlarını donmasız donanım hattında oynatır ve kalınan saniyeyi (`positionMs`) kaydeder.
- **Hafif & Sesli TV Klavye (`KumandanKeyboardService`), Telefonsuz Yerel ADB Motoru & Safe Debloat, Tuş Eşleyici, LAN Web Paneli (`:8765`), USB Yedekleme & GitHub OTA.**

## Derleme ve Test

```bash
gradle testDebugUnitTest assembleRelease --no-daemon
```
