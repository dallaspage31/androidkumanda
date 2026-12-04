package com.kumandan.tv.core

enum class ButtonActionType(val titleTr: String) {
    BLOCK_NONE("İşlev Yok (Tamamen Engelle)"),
    LAUNCH_APP("Uygulama Aç"),
    OPEN_BROWSER("Kumandan Tarayıcıyı Aç"),
    OPEN_BROWSER_URL("Tarayıcıda Belirli Site / Kısayol Aç"),
    SWITCH_HDMI_INPUTS("TV Giriş Seçici / HDMI Menüsü"),
    SYSTEM_HOME("Ana Ekran (Home)"),
    SYSTEM_BACK("Geri (Back)"),
    SYSTEM_RECENTS("Son Uygulamalar"),
    SYSTEM_QUICK_SETTINGS("Hızlı Ayarlar / Bildirimler"),
    OPEN_KUMANDAN("Kumandan Ayarlarını Aç");

    companion object {
        fun fromNameOrDefault(name: String?): ButtonActionType {
            if (name.isNullOrBlank()) return BLOCK_NONE
            return entries.firstOrNull { it.name == name } ?: BLOCK_NONE
        }
    }
}

data class ButtonRule(
    val id: String,
    val label: String,
    val keyCode: Int,
    val scanCode: Int,
    val matchKeyCodeOnly: Boolean = keyCode > 0,
    val actionType: ButtonActionType,
    val targetPackage: String? = null,
    val targetAppLabel: String? = null,
    val targetUrl: String? = null,
    val longPressActionType: ButtonActionType? = null,
    val longPressTargetPackage: String? = null,
    val longPressTargetAppLabel: String? = null,
    val longPressTargetUrl: String? = null,
    val excludedPackages: Set<String> = emptySet(),
    val enabled: Boolean = true
)

data class WebBookmark(
    val id: String,
    val title: String,
    val url: String,
    val colorHex: String = "#0EA5E9"
)

data class DetectedKeyEvent(
    val keyCode: Int,
    val scanCode: Int,
    val keyName: String,
    val friendlyLabel: String,
    val timestamp: String
)

data class SonyKeyPreset(
    val id: String,
    val label: String,
    val keyCode: Int,
    val scanCode: Int,
    val description: String
)

data class AppConfig(
    val watchdogEnabled: Boolean = true,
    val watchdogPackages: List<String> = DEFAULT_WATCHDOG_PACKAGES,
    val alwaysBlockLiveTv: Boolean = false,
    val launcherTakeoverEnabled: Boolean = false,
    val pinnedPackages: List<String> = emptyList(),
    val hiddenPackages: List<String> = emptyList(),
    val adBlockEnabled: Boolean = true,
    val strictRedirectGuard: Boolean = true,
    val desktopUserAgent: Boolean = true,
    val browserZoomPercent: Int = 100,
    val cursorSpeedMode: Int = 1, // 0 = Hassas, 1 = Dengeli, 2 = Hızlı
    val webServerEnabled: Boolean = true,
    val webServerPort: Int = 8765,
    val webPinEnabled: Boolean = false,
    val webPinCode: String = "",
    val otaUrl: String = DEFAULT_OTA_URL
) {
    companion object {
        const val DEFAULT_OTA_URL =
            "https://api.github.com/repos/dallaspage31/androidkumanda/releases/latest"

        val LIVE_TV_PACKAGES = listOf(
            "com.sony.dtv.tvx",
            "com.google.android.tv",
            "com.sony.dtv.tvinput.tuner",
            "com.sony.dtv.scrums.tv"
        )

        val DEFAULT_WATCHDOG_PACKAGES = listOf(
            "com.sony.dtv.tvx",
            "com.google.android.tv",
            "com.sony.dtv.tvinput.tuner",
            "com.sony.dtv.scrums.tv",
            "com.sony.dtv.osat.video",
            "com.sony.dtv.partnerkey",
            "com.amazon.amazonvideo.livingroom"
        )

        val STOCK_LAUNCHER_PACKAGES = listOf(
            "com.google.android.tvlauncher",
            "com.google.android.leanbacklauncher",
            "com.google.android.apps.tv.launcherx"
        )

        val SONY_RMF_TX310E_PRESETS = listOf(
            SonyKeyPreset("sony_tv", "TV Tuşu", 170, 377, "Canlı TV yayın açılışını engeller veya yeniden atar"),
            SonyKeyPreset("sony_btn4", "Uygulama Tuşu 1 (Google Play / BUTTON_4)", 191, 583, "Loglarda yakalanan BUTTON_4 tuşu"),
            SonyKeyPreset("sony_btn8", "Uygulama Tuşu 2 (Amazon / Netflix / BUTTON_8)", 195, 587, "Loglarda yakalanan BUTTON_8 tuşu"),
            SonyKeyPreset("sony_guide", "GUIDE (Program Rehberi)", 172, 0, "Sony TV Guide tuşu"),
            SonyKeyPreset("sony_red", "Kırmızı Tuş (PROG_RED)", 183, 0, "Teletekst / renkli kısa yol tuşu"),
            SonyKeyPreset("sony_green", "Yeşil Tuş (PROG_GREEN)", 184, 0, "Teletekst / renkli kısa yol tuşu"),
            SonyKeyPreset("sony_yellow", "Sarı Tuş (PROG_YELLOW)", 185, 0, "Teletekst / renkli kısa yol tuşu"),
            SonyKeyPreset("sony_blue", "Mavi Tuş (PROG_BLUE)", 186, 0, "Teletekst / renkli kısa yol tuşu"),
            SonyKeyPreset("sony_help", "HELP (Yardım Tuşu)", 259, 0, "Sony Help menüsü tuşu"),
            SonyKeyPreset("sony_explorer", "EXPLORER / Uygulama", 64, 0, "Sony RMF kumanda özel kısayol kodu")
        )

        val DEFAULT_BOOKMARKS = listOf(
            WebBookmark("bm_yt", "YouTube TV", "https://www.youtube.com/tv", "#EF4444"),
            WebBookmark("bm_tabii", "tabii (TRT Dizi & Film)", "https://www.tabii.com", "#10B981"),
            WebBookmark("bm_puhu", "PuhuTV (Ücretsiz Dizi/Film)", "https://puhutv.com", "#F59E0B"),
            WebBookmark("bm_trt_canli", "TRT Canlı İzle", "https://www.tabii.com/tr/watch/live/trt1", "#06B6D4"),
            WebBookmark("bm_kick", "Kick Canlı", "https://kick.com", "#22C55E"),
            WebBookmark("bm_twitch", "Twitch", "https://www.twitch.tv", "#A855F7"),
            WebBookmark("bm_plex", "Plex Ücretsiz Film", "https://watch.plex.tv", "#EAB308"),
            WebBookmark("bm_google", "Google Film & Dizi Ara", "https://www.google.com", "#38BDF8")
        )
    }
}
