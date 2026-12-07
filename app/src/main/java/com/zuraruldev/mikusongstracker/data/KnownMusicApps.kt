package com.zuraruldev.mikusongstracker.data

import java.util.Locale

/**
 * Curated directory and heuristic matcher for known Android music player apps so they can be
 * pre-enabled automatically while non-music media apps stay off by default.
 */
object KnownMusicApps {
    private val MUSIC_WORD_REGEX = Regex("\\bmusic\\b")

    private val CURATED_PACKAGES = setOf(
        // Streaming & cloud music players
        "com.spotify.music",
        "com.spotify.lite",
        "com.google.android.apps.youtube.music",
        "app.revanced.android.apps.youtube.music",
        "app.rvx.android.apps.youtube.music",
        "com.apple.android.music",
        "com.soundcloud.android",
        "deezer.android.app",
        "com.aspiro.tidal",
        "com.amazon.mp3",
        "com.bandcamp.android",
        "com.pandora.android",
        // Popular local / offline music players
        "com.maxmpz.audioplayer",
        "in.krosbits.musicolet",
        "com.piyush.music",
        "com.aimp.player",
        "org.videolan.vlc",
        "com.rhmsoft.pulsar",
        "com.rhmsoft.pulsar.pro",
        "code.name.monkey.retromusic",
        "com.musicplayer.blackplayerfree",
        "com.kodarkooperativet.blackplayerex",
        "org.oxygene.auxio",
        "app.symfonium.music.player",
        "com.kabouzeid.gramophone",
        "org.akanework.gramophone",
        "com.foobar2000.foobar2000",
        "com.shaiban.audioplayer.mplayer",
        "com.jetappfactory.jetaudio",
        "com.jetappfactory.jetaudioplus",
        "com.hiby.music",
        "com.fiio.music",
        "com.neutroncode.mp",
        // OEM & stock music players
        "com.sec.android.app.music",
        "com.heytap.music",
        "com.oppo.music",
        "com.coloros.music",
        "com.oneplus.music",
        "com.realme.music",
        "com.miui.player",
        "com.sonyericsson.music",
        "com.vivo.music",
        "com.android.music",
        "com.google.android.music",
    )

    private val EXCLUDED_PACKAGES = setOf(
        "com.google.android.youtube",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.ss.android.ugc.aweme",
        "com.instagram.android",
        "com.instagram.lite",
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "org.mozilla.fenix",
        "com.microsoft.emmx",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.brave.browser",
        "com.duckduckgo.mobile.android",
        "com.sec.android.app.sbrowser",
        "com.vivaldi.browser",
        "com.kiwibrowser.browser",
        "com.heytap.browser",
        "com.coloros.browser",
        "com.mi.globalbrowser",
        "com.android.browser",
        "com.UCMobile.intl",
        "com.yandex.browser",
        "com.facebook.katana",
        "com.facebook.orca",
        "com.snapchat.android",
        "com.twitter.android",
        "com.reddit.frontpage",
        "tv.twitch.android.app",
        "com.netflix.mediaclient",
        "com.whatsapp",
        "org.telegram.messenger",
        "com.discord",
        "com.google.android.apps.podcasts",
        "au.com.shiftyjelly.pocketcasts",
    )

    private val EXCLUDED_PACKAGE_TOKENS = listOf(
        ".browser",
        "sbrowser",
        "chrome",
        "firefox",
        "tiktok",
        "musically",
        "instagram",
        "youtube",
        "podcast",
        "whatsapp",
        "telegram",
        "discord",
        "netflix",
        "twitch",
    )

    private val EXCLUDED_LABEL_TOKENS = listOf(
        "tiktok",
        "musical.ly",
        "instagram",
        "browser",
        "youtube",
        "podcast",
        "ringtone",
        "whatsapp",
        "telegram",
        "discord",
    )

    private val MUSIC_LABEL_PHRASES = listOf(
        "music player",
        "mp3 player",
        "audio player",
        "offline music",
    )

    private val MUSIC_PACKAGE_TOKENS = listOf(
        ".music",
        "music.",
        "musicplayer",
        "mp3player",
        "audioplayer",
    )

    fun isLikelyMusicApp(packageName: String, appLabel: String): Boolean {
        val pkg = packageName.trim().lowercase(Locale.ROOT)
        if (pkg.isEmpty()) return false
        if (pkg in EXCLUDED_PACKAGES) return false
        if (pkg in CURATED_PACKAGES) return true

        val label = appLabel.trim().lowercase(Locale.ROOT)
        if (EXCLUDED_PACKAGE_TOKENS.any { pkg.contains(it) }) return false
        if (EXCLUDED_LABEL_TOKENS.any { label.contains(it) }) return false

        val labelMatches = MUSIC_LABEL_PHRASES.any { label.contains(it) } ||
            MUSIC_WORD_REGEX.containsMatchIn(label)
        val packageMatches = MUSIC_PACKAGE_TOKENS.any { pkg.contains(it) }
        return labelMatches || packageMatches
    }
}
