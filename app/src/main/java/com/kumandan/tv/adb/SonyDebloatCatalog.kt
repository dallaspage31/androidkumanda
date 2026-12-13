package com.kumandan.tv.adb

data class DebloatEntry(
    val packageName: String,
    val label: String,
    val reason: String
)

object SonyDebloatCatalog {

    /**
     * Critical system, HDMI, panel, display, WebView, Play Services and Kumandan itself.
     * These packages must NEVER be disabled under any circumstance.
     */
    val CRITICAL_PROTECTED_PACKAGES: Set<String> = setOf(
        "com.kumandan.tv",
        "com.sony.dtv.tvx",
        "com.sony.dtv.tvinput.external",
        "com.sony.dtv.tvinput.tuner",
        "com.android.tv.settings",
        "com.sony.dtv.settingsprovider",
        "com.sony.dtv.panelsettings",
        "com.sony.dtv.braviasyncmenu",
        "com.sony.dtv.braviasyncservice",
        "com.sony.dtv.braviasyncsetting",
        "android",
        "com.android.systemui",
        "com.google.android.webview",
        "com.android.webview",
        "com.google.android.gms",
        "com.android.vending",
        "com.google.android.leanback.ime",
        "com.google.android.inputmethod.latin"
    )

    fun isSafeToDisable(packageName: String): Boolean {
        val trimmed = packageName.trim()
        return trimmed.isNotEmpty() && trimmed !in CRITICAL_PROTECTED_PACKAGES
    }

    val SAFE_DEBLOAT_ENTRIES: List<DebloatEntry> = listOf(
        DebloatEntry("tv.samba.ssm", "Samba Interactive TV (ACR)", "Ekran izleme telemetrisi ve RAM tüketimi"),
        DebloatEntry("com.google.android.backdrop", "Google Ekran Koruyucu", "Boşta ~70 MB RAM tüketen arka plan slaytı"),
        DebloatEntry("com.google.android.tvrecommendations", "Android TV Öneriler", "Ana ekran reklam/öneri kanalı servisi"),
        DebloatEntry("com.sony.dtv.discovery", "Sony İçerik Keşfet", "Sony öneri çubuğu arka plan servisi"),
        DebloatEntry("com.sony.dtv.sonyselect", "Sony Select", "Sony uygulama vitrini ve promosyonlar"),
        DebloatEntry("com.sony.dtv.sonyselect.overlay", "Sony Select Katmanı", "Sony Select arayüz eklentisi"),
        DebloatEntry("com.sony.dtv.promos", "Sony Promosyonlar", "Ana ekran tanıtım kartları"),
        DebloatEntry("com.sony.dtv.youview", "YouView (Sony)", "TR'de kullanılmayan yayın rehberi"),
        DebloatEntry("com.youview.tv.servicehost", "YouView Servisi", "Arka plan YouView barındırıcısı"),
        DebloatEntry("com.sony.dtv.demomode", "Sony Mağaza Demo Modu", "Mağaza teşhir modu servisi"),
        DebloatEntry("com.sony.dtv.multiscreendemo", "Sony Çoklu Ekran Demo", "Teşhir demo bileşeni"),
        DebloatEntry("com.sony.dtv.demosupport", "Sony Demo Desteği", "Teşhir destek servisi"),
        DebloatEntry("com.sony.dtv.hbbtvlauncher", "HbbTV Başlatıcı", "Kırmızı tuş HbbTV arka plan yükü"),
        DebloatEntry("com.sony.dtv.interactivetvutil", "Etkileşimli TV Aracı", "HbbTV/etkileşimli yayın yardımcı servisi"),
        DebloatEntry("com.sony.dtv.imanual", "Sony i-Manual", "Dahili kullanım kılavuzu uygulaması"),
        DebloatEntry("com.sony.dtv.smarthelp", "Sony Smart Help", "Sony dahili yardım rehberi"),
        DebloatEntry("com.sony.dtv.customersupport", "Sony Müşteri Desteği", "Arka plan destek uygulaması"),
        DebloatEntry("com.sony.dtv.sonybugreportsys", "Sony Hata Raporlayıcı", "Sistem hata log toplama servisi"),
        DebloatEntry("com.sony.dtv.sonyloglevelsettingsys", "Sony Log Seviyesi (Sys)", "Geliştirici günlük kayıt servisi"),
        DebloatEntry("com.sony.dtv.sonyloglevelsettingvnd", "Sony Log Seviyesi (Vnd)", "Üretici günlük kayıt servisi"),
        DebloatEntry("com.sony.dtv.system.crashlog", "Sony Çökme Logları", "Telemetri çökme raporu toplayıcı"),
        DebloatEntry("com.sony.dtv.b2b.hotelmode", "B2B Otel Modu", "Kurumsal otel kısıtlama servisi"),
        DebloatEntry("com.sony.dtv.b2b.prosettings", "B2B Pro Ayarlar", "Kurumsal ticari ekran modu"),
        DebloatEntry("com.sony.dtv.b2b.rs232csupport", "B2B RS232 Desteği", "Ticari seri port kontrol servisi"),
        DebloatEntry("com.sony.dtv.b2b.vendorprotocol", "B2B Üretici Protokolü", "Ticari kontrol servisi"),
        DebloatEntry("com.sony.dtv.b2b.noderuntime.normal", "Sony B2B Node Runtime", "B2B HTML5 çalışma zamanı"),
        DebloatEntry("com.sony.dtv.osat.music", "Sony Müzik (OSAT)", "Eski Sony müzik uygulaması"),
        DebloatEntry("com.sony.dtv.smartmediaapp", "Sony Medya Oynatıcı (Eski)", "KULLANILMIYORSA arka planda tarama yapar"),
        DebloatEntry("com.vewd.core.integration.dia", "Vewd Core Entegrasyonu", "Eski Opera/Vewd TV web bileşeni"),
        DebloatEntry("com.sony.dtv.browser.webappruntime", "Sony WebApp Runtime", "Sony dahili web bileşeni"),
        DebloatEntry("com.sony.dtv.browser.ceb", "Sony CEB Tarayıcı", "Eski dahili tarayıcı"),
        DebloatEntry("com.google.android.play.games", "Google Play Oyunlar", "TV oyun profili arka plan servisi"),
        DebloatEntry("com.google.android.videos", "Google Play Filmler", "Eski film vitrini ve bildirimleri"),
        DebloatEntry("com.google.android.music", "Google Play Müzik", "Artık kapalı olan Google Müzik"),
        DebloatEntry("com.google.android.feedback", "Google Geri Bildirim", "Hata geri bildirim servisi"),
        DebloatEntry("com.google.android.tv.bugreportsender", "Android TV Hata Gönderici", "Arka plan rapor servisi"),
        DebloatEntry("com.android.printspooler", "Yazdırma Biriktiricisi", "TV'de gereksiz yazıcı servisi"),
        DebloatEntry("com.android.providers.calendar", "Takvim Depolaması", "TV'de gereksiz takvim sağlayıcı"),
        DebloatEntry("com.google.android.syncadapters.calendar", "Google Takvim Eşitleme", "Arka plan senkronizasyon servisi"),
        DebloatEntry("com.android.providers.contacts", "Kişiler Depolaması", "TV'de gereksiz kişi sağlayıcı"),
        DebloatEntry("com.google.android.syncadapters.contacts", "Google Kişiler Eşitleme", "Arka plan senkronizasyon servisi")
    )

    val PARTNER_KEY_ENTRIES: List<DebloatEntry> = listOf(
        DebloatEntry("com.sony.dtv.partnerkey", "Sony Partner Tuş Yakalayıcı", "Kumandadaki Amazon/Google Play tuşlarının orijinal tepkisini susturur"),
        DebloatEntry("com.sony.dtv.partnerkeycn", "Sony Partner Key (CN)", "Kumanda özel tuş servisi")
    )

    val OPTIONAL_HEAVY_STREAMING_PACKAGES: List<DebloatEntry> = listOf(
        DebloatEntry("com.amazon.amazonvideo.livingroom", "Amazon Prime Video", "Kullanılmıyorsa bellek ve kısayol tuşu tetiklemesini durdurur"),
        DebloatEntry("com.netflix.ninja", "Netflix", "Boşta ~60 MB RAM tutabilen sistem paketi"),
        DebloatEntry("com.google.android.katniss", "Google Asistan (Sesli Arama)", "Kullanılmıyorsa RAM boşaltır (DİKKAT: Kapatılırsa kumanda mikrofonu ve sesli klavye çalışmaz)"),
        DebloatEntry("com.google.android.youtube.tvkids", "YouTube Kids", "Önyüklü çocuk uygulaması"),
        DebloatEntry("com.rakuten.tv", "Rakuten TV", "Sony önyüklü film servisi"),
        DebloatEntry("com.plexapp.android", "Plex", "Önyüklü medya istemcisi")
    )

    fun allKnownRestorablePackages(stockLaunchers: List<String>): List<String> {
        return (SAFE_DEBLOAT_ENTRIES.map { it.packageName } +
            PARTNER_KEY_ENTRIES.map { it.packageName } +
            OPTIONAL_HEAVY_STREAMING_PACKAGES.map { it.packageName } +
            stockLaunchers)
            .distinct()
            .filter { isSafeToDisable(it) }
    }
}
