package com.omnijtv.app.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class UiMode(val title: String, val subtitle: String) {
    OMNI("Omni Grid", "Large oversized channel tiles with bold focus borders"),
    CLASSIC("Classic List", "Fast vertical list with logos, numbers, and EPG")
}

@Serializable
enum class ChannelSourceType(val label: String) {
    DEMO("Demo Test Streams"),
    JIOTV_GO("JioTV Go Server"),
    CUSTOM_M3U("Custom M3U Playlist")
}

@Serializable
enum class AppThemeMode(val label: String) {
    SYSTEM("System Default"),
    DARK("Dark"),
    LIGHT("Light")
}

@Serializable
enum class VideoQuality(
    val label: String,
    val shortBadge: String,
    val maxWidth: Int,
    val maxHeight: Int
) {
    AUTO("Auto (Up to 4K UHD)", "AUTO", Int.MAX_VALUE, Int.MAX_VALUE),
    UHD_4K("4K UHD (2160p)", "4K", 3840, 2160),
    FHD_1080P("Full HD (1080p)", "1080p", 1920, 1080),
    HD_720P("HD (720p)", "720p", 1280, 720),
    SD_480P("SD (480p)", "480p", 854, 480),
    LOW_360P("Data Saver (360p)", "360p", 640, 360)
}

@Serializable
enum class AspectRatioMode(val label: String, val description: String) {
    AUTO("Auto (Smart 16:9 / 4:3)", "Fills 16:9 HD/4K while keeping 4:3 PAL SD proportioned"),
    FIT("Fit Screen", "Shows full picture without cropping"),
    FILL("Stretch to Fill", "Fills entire screen edges"),
    ZOOM("Zoom", "Crops edges to remove black bars")
}

@Serializable
enum class RemoteDpadMode(val title: String, val description: String) {
    DPAD_ONLY(
        "Mode A – D-Pad Only",
        "D-Pad Up/Down switches channels directly in fullscreen"
    ),
    CHANNEL_BUTTONS_ONLY(
        "Mode B – Channel Buttons Only",
        "CH+/CH- switches channels; D-Pad Up/Down opens Mini EPG / Channel Drawer"
    ),
    BOTH(
        "Mode C – Both (Default)",
        "Both D-Pad Up/Down and CH+/CH- switch channels seamlessly"
    )
}

@Serializable
enum class AccessibilityScale(
    val label: String,
    val fontMultiplier: Float,
    val tileMultiplier: Float
) {
    STANDARD("Standard", 1.0f, 1.0f),
    LARGE("Large", 1.18f, 1.15f),
    EXTRA_LARGE("Extra Large", 1.35f, 1.30f)
}

@Serializable
enum class BufferProfile(
    val label: String,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val playbackStartMs: Int,
    val rebufferMs: Int
) {
    LOW_LATENCY("Fast Zapping (Low Latency)", 5_000, 18_000, 1_500, 2_500),
    BALANCED("Balanced (Recommended)", 12_000, 40_000, 2_500, 4_500),
    HIGH_BUFFER("High Buffer (Weak Wi-Fi)", 25_000, 75_000, 4_000, 8_000)
}

@Serializable
enum class AppLanguage(
    val isoCode: String,
    val displayName: String,
    val nativeName: String
) {
    ALL("all", "All Languages", "All"),
    TAMIL("ta", "Tamil", "தமிழ்"),
    ENGLISH("en", "English", "English"),
    HINDI("hi", "Hindi", "हिन्दी"),
    MALAYALAM("ml", "Malayalam", "മലയാളം"),
    TELUGU("te", "Telugu", "తెలుగు"),
    KANNADA("kn", "Kannada", "ಕನ್ನಡ"),
    BENGALI("bn", "Bengali", "বাংলা"),
    MARATHI("mr", "Marathi", "मराठी");

    companion object {
        fun fromIso(code: String): AppLanguage {
            val normalized = code.trim().lowercase()
            return entries.firstOrNull { it.isoCode == normalized } ?: ENGLISH
        }

        val selectableBrowsingLanguages: List<AppLanguage>
            get() = entries.toList()

        val selectableAudioLanguages: List<AppLanguage>
            get() = entries.filter { it != ALL }
    }
}

@Serializable
enum class ChannelCategory(val label: String) {
    ALL("All"),
    FAVORITES("Favorites"),
    MY_LIST("My List"),
    ENTERTAINMENT("Entertainment"),
    MOVIES("Movies"),
    NEWS("News"),
    SPORTS("Sports"),
    MUSIC("Music"),
    KIDS("Kids"),
    INFOTAINMENT("Infotainment"),
    DEVOTIONAL("Devotional")
}
