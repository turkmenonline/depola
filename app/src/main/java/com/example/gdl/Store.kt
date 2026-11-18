package com.example.gdl

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Store {
    const val THEME_SYSTEM = 0
    const val THEME_LIGHT = 1
    const val THEME_DARK = 2

    const val QUALITY_BEST = "best"
    const val QUALITY_2160P = "2160p"
    const val QUALITY_1440P = "1440p"
    const val QUALITY_1080P = "1080p"
    const val QUALITY_720P = "720p"
    const val QUALITY_360P = "360p"
    const val QUALITY_AUDIO_ONLY = "audio_only"
    /** Müzik hazır dosyası: MP3 ya da M4A + gömülü kapak + başlık/sanatçı (Ayarlar > Müzik). */
    const val QUALITY_MUSIC_MP3 = "music_mp3"
    const val QUALITY_MUSIC_M4A = "music_m4a"
    fun isMusic(q: String) = q.startsWith("music")

    /** Hem Ayarlar'daki varsayılan seçici hem de İndir ekranındaki tek seferlik
     * seçici bu listeyi kullanır; sıralama görünüm sırasıdır. */
    val QUALITY_OPTIONS: List<Pair<String, String>> = listOf(
        "En iyi" to QUALITY_BEST,
        "2160p" to QUALITY_2160P,
        "1440p" to QUALITY_1440P,
        "1080p" to QUALITY_1080P,
        "720p" to QUALITY_720P,
        "360p" to QUALITY_360P,
        "Ses" to QUALITY_AUDIO_ONLY,
        "MP3" to QUALITY_MUSIC_MP3,
        "M4A (müzik)" to QUALITY_MUSIC_M4A
    )

    fun qualityLabel(value: String): String =
        QUALITY_OPTIONS.firstOrNull { it.second == value }?.first ?: "En iyi"

    /** Varsayılan kalite her zaman "en iyi"; İndir ekranından tek seferlik değiştirilir. */
    @Suppress("UNUSED_PARAMETER")
    fun videoQuality(c: Context): String = QUALITY_BEST

    // ---- Altyazı ----
    const val SUBTITLE_OFF = "off"
    const val SUBTITLE_TR = "tr"
    const val SUBTITLE_EN = "en"
    const val SUBTITLE_TR_EN = "tr,en"

    val SUBTITLE_OPTIONS: List<Pair<String, String>> = listOf(
        "Kapalı" to SUBTITLE_OFF,
        "Türkçe" to SUBTITLE_TR,
        "English" to SUBTITLE_EN,
        "Türkçe + English" to SUBTITLE_TR_EN
    )

    fun subtitleLabel(value: String): String =
        SUBTITLE_OPTIONS.firstOrNull { it.second == value }?.first ?: "Kapalı"

    fun subtitleLang(c: Context): String = prefs(c).getString("subtitle_lang", SUBTITLE_OFF) ?: SUBTITLE_OFF
    fun setSubtitleLang(c: Context, v: String) {
        prefs(c).edit().putString("subtitle_lang", v).apply()
    }

    /** true: altyazı videonun içine gömülür (oynatıcıda aç/kapa). false: ayrı .srt dosyası. */
    fun subtitleEmbedded(c: Context): Boolean = prefs(c).getBoolean("subtitle_embedded", true)
    fun setSubtitleEmbedded(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("subtitle_embedded", v).apply()
    }

    // ---- Müzik modu ----
    /** Kapak resmi dosyanın içine gömülür. */
    fun musicEmbedCover(c: Context): Boolean = prefs(c).getBoolean("music_cover", true)
    fun setMusicEmbedCover(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("music_cover", v).apply()
    }

    /** Gömülen kapak ortadan kare kırpılır (müzik çalarlar için). */
    fun musicSquareCover(c: Context): Boolean = prefs(c).getBoolean("music_square", true)
    fun setMusicSquareCover(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("music_square", v).apply()
    }

    /** "Sanatçı - Şarkı" biçimindeki başlık sanatçı ve şarkı adı olarak ayrılır. */
    fun musicSplitTitle(c: Context): Boolean = prefs(c).getBoolean("music_split", true)
    fun setMusicSplitTitle(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("music_split", v).apply()
    }

    const val MUSIC_FORMAT_M4A = "m4a"
    const val MUSIC_FORMAT_MP3 = "mp3"

    /** Otomatik müzik indirmelerinin biçimi (Ayarlar > Müzik): orijinal M4A ya da MP3'e dönüştür. */
    fun musicFormat(c: Context): String =
        if (prefs(c).getString("music_format", MUSIC_FORMAT_M4A) == MUSIC_FORMAT_MP3) MUSIC_FORMAT_MP3 else MUSIC_FORMAT_M4A
    fun setMusicFormat(c: Context, v: String) {
        prefs(c).edit().putString("music_format", v).apply()
    }

    fun autoMusicQuality(c: Context): String =
        if (musicFormat(c) == MUSIC_FORMAT_MP3) QUALITY_MUSIC_MP3 else QUALITY_MUSIC_M4A

    /** Müzik sitesi linki mi? (music.youtube.com, SoundCloud, Bandcamp) */
    fun isMusicLink(url: String): Boolean {
        val u = url.lowercase()
        return u.contains("music.youtube.com") || u.contains("soundcloud.com") || u.contains("bandcamp.com")
    }

    /** Müzik linkleri (paylaş / yapıştır) kalite elle seçilmemişse her zaman müzik olarak iner. */
    @Suppress("UNUSED_PARAMETER")
    fun musicAutoLinks(c: Context): Boolean = true

    /** Uygulama açılınca panoda müzik linki varsa sormadan indir (Android arka planda panoyu okutmaz). */
    fun musicClipAuto(c: Context): Boolean = prefs(c).getBoolean("music_clip_auto", false)
    fun setMusicClipAuto(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("music_clip_auto", v).apply()
    }
    fun lastAutoClip(c: Context): String = prefs(c).getString("last_auto_clip", "") ?: ""
    fun setLastAutoClip(c: Context, v: String) {
        prefs(c).edit().putString("last_auto_clip", v).apply()
    }

    /** MP3 kalitesi: "0" = en yüksek (VBR), diğerleri sabit kbps. */
    val MUSIC_BITRATES: List<Pair<String, String>> = listOf(
        "En yüksek" to "0", "320" to "320", "256" to "256", "192" to "192", "128" to "128"
    )
    fun musicBitrate(c: Context): String = prefs(c).getString("music_bitrate", "0") ?: "0"
    fun setMusicBitrate(c: Context, v: String) {
        prefs(c).edit().putString("music_bitrate", v).apply()
    }

    /** MP3 örnekleme oranı: "auto" = kaynakla aynı. */
    val MUSIC_SAMPLE_RATES: List<Pair<String, String>> = listOf(
        "Kaynak" to "auto", "44100" to "44100", "48000" to "48000"
    )
    fun musicSampleRate(c: Context): String = prefs(c).getString("music_sample_rate", "auto") ?: "auto"
    fun setMusicSampleRate(c: Context, v: String) {
        prefs(c).edit().putString("music_sample_rate", v).apply()
    }

    /** Başlık ve sanatçıdan emojiler temizlenir. */
    fun musicNoEmoji(c: Context): Boolean = prefs(c).getBoolean("music_no_emoji", false)
    fun setMusicNoEmoji(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("music_no_emoji", v).apply()
    }

    /** Yıl ve albüm etiketi yazılır (varsa). */
    fun musicYearAlbum(c: Context): Boolean = prefs(c).getBoolean("music_year_album", true)
    fun setMusicYearAlbum(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("music_year_album", v).apply()
    }

    /** Soğuk açılışta Depola açılış animasyonu oynasın mı (Ayarlar > Görünüm). */
    fun splashEnabled(c: Context): Boolean = prefs(c).getBoolean("splash_enabled", true)
    fun setSplashEnabled(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("splash_enabled", v).apply()
    }

    // ---- İndirme sonucu bildirimi ----
    const val NOTIFY_NORMAL = "normal"   // sesli, varsayılan
    const val NOTIFY_QUIET = "quiet"     // gösterilir ama sessiz
    const val NOTIFY_ERRORS = "errors"   // yalnızca başarısızlıkta
    const val NOTIFY_OFF = "off"         // hiç gösterilmez

    fun notifyMode(c: Context): String {
        val v = prefs(c).getString("notify_mode", NOTIFY_NORMAL) ?: NOTIFY_NORMAL
        return if (v == NOTIFY_QUIET || v == NOTIFY_ERRORS || v == NOTIFY_OFF) v else NOTIFY_NORMAL
    }
    fun setNotifyMode(c: Context, v: String) {
        prefs(c).edit().putString("notify_mode", v).apply()
    }

    /** true: müzikte oynatma listesi / albüm linki verilirse tüm liste iner (aksi halde tek parça). */
    fun musicPlaylist(c: Context): Boolean = prefs(c).getBoolean("music_playlist", true)
    fun setMusicPlaylist(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("music_playlist", v).apply()
    }

    /** Python tarafına giden müzik ayarları (JSON). */
    fun musicOptionsJson(c: Context): String =
        org.json.JSONObject()
            .put("cover", musicEmbedCover(c))
            .put("square", musicSquareCover(c))
            .put("split", musicSplitTitle(c))
            .put("bitrate", musicBitrate(c))
            .put("sample_rate", musicSampleRate(c))
            .put("no_emoji", musicNoEmoji(c))
            .put("year_album", musicYearAlbum(c))
            .put("playlist", musicPlaylist(c))
            .toString()

    /** true: video indirilirken kapak fotoğrafı da galeriye ayrı bir görsel olarak kaydedilir. */
    fun saveCover(c: Context): Boolean = prefs(c).getBoolean("save_cover", false)
    fun setSaveCover(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("save_cover", v).apply()
    }

    /** Yalnızca Wi-Fi'da indirme (sınırsız/ücretsiz olmayan ağda indirme başlatılmaz). */
    fun wifiOnly(c: Context): Boolean = prefs(c).getBoolean("wifi_only", false)
    fun setWifiOnly(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("wifi_only", v).apply()
    }

    /** Uygulama açılınca panodaki linki indirme önerisi olarak göster. */
    fun clipSuggest(c: Context): Boolean = prefs(c).getBoolean("clip_suggest", true)
    fun setClipSuggest(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("clip_suggest", v).apply()
    }

    /** Şu an kullanılan ağ kotalı (mobil veri gibi) mı? */
    fun isMetered(c: Context): Boolean {
        return try {
            val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            cm.isActiveNetworkMetered
        } catch (_: Throwable) {
            false
        }
    }

    private fun prefs(c: Context) = c.getSharedPreferences("gdl", Context.MODE_PRIVATE)

    fun themeMode(c: Context): Int = prefs(c).getInt("theme_mode", THEME_SYSTEM)

    fun setThemeMode(c: Context, mode: Int) {
        prefs(c).edit().putInt("theme_mode", mode).apply()
    }

    fun applyTheme(c: Context) {
        val mode = when (themeMode(c)) {
            THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    /** Galeri/İndirilenler altındaki klasör adı. Eski varsayılanlar ("GalleryDl", "İndir") yeni varsayılana ("Depola") çevrilir. */
    fun album(c: Context): String {
        val v = prefs(c).getString("album", null)?.trim().orEmpty()
        return if (v.isEmpty() || v == "GalleryDl" || v == "İndir") "Depola" else v
    }

    fun setAlbum(c: Context, v: String) {
        val name = v.trim().ifEmpty { "Depola" }
        prefs(c).edit().putString("album", name).apply()
    }

    fun photoTemplate(c: Context): String {
        val t = prefs(c).getString("template", "") ?: ""
        return if (t.isEmpty()) "{username|author[name]|category} [{tweet_id|post_shortcode|id}]_{num}.{extension}" else t
    }

    fun rawPhotoTemplate(c: Context): String = prefs(c).getString("template", "") ?: ""

    fun setPhotoTemplate(c: Context, v: String) = setGalleryTemplate(c, v)

    fun galleryTemplate(c: Context): String = photoTemplate(c)

    fun setGalleryTemplate(c: Context, v: String) {
        val t = v.trim()
        if (t.contains("/") || t.contains("\\")) {
            throw IllegalArgumentException("Şablon dosya adı içinde klasör ayırıcı (/ ve \\) içeremez")
        }
        prefs(c).edit().putString("template", t).apply()
    }

    fun template(c: Context): String = galleryTemplate(c)

    fun setTemplate(c: Context, v: String) = setGalleryTemplate(c, v)

    fun videoTemplate(c: Context): String {
        val t = prefs(c).getString("ytdlp_template", "") ?: ""
        return if (t.isEmpty()) "%(title).200B [%(id)s].%(ext)s" else t
    }

    fun rawYtdlpTemplate(c: Context): String = prefs(c).getString("ytdlp_template", "") ?: ""

    /** Dosya adı biçimi penceresinde son yazılan biçim (yalnızca pencereyi doldurmak için). */
    fun namePattern(c: Context): String {
        val v = prefs(c).getString("name_pattern", "") ?: ""
        return if (v.isBlank()) "{kullanıcı} [{id}]" else v
    }

    fun setNamePattern(c: Context, v: String) {
        prefs(c).edit().putString("name_pattern", v).apply()
    }

    fun setYtdlpTemplate(c: Context, v: String) {
        val t = v.trim()
        if (t.contains("/") || t.contains("\\")) {
            throw IllegalArgumentException("Şablon dosya adı içinde klasör ayırıcı (/ ve \\) içeremez")
        }
        prefs(c).edit().putString("ytdlp_template", t).apply()
    }

    fun ytdlpTemplate(c: Context): String = videoTemplate(c)

    fun setVideoTemplate(c: Context, v: String) = setYtdlpTemplate(c, v)

    // Geçmiş JSON'u (loglarla birlikte yüzlerce KB) her çağrıda yeniden ayrıştırılmasın.
    // SharedPreferences, değer değişmedikçe aynı String nesnesini döndürür; bu yüzden kimlik karşılaştırması yeter.
    // Önbellekteki JSONObject'ler DEĞİŞTİRİLMEMELİ; değiştirecek kod parseHistory ile kendi kopyasını almalı.
    private var histCacheRaw: String? = null
    private var histCache: List<JSONObject> = emptyList()

    /** Ham geçmiş metni; değişip değişmediğini kimlik (===) karşılaştırmasıyla anlamak için. */
    fun historyRaw(c: Context): String = prefs(c).getString("history", "[]") ?: "[]"

    private fun parseHistory(raw: String): List<JSONObject> {
        val arr = JSONArray(raw)
        return (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    @Synchronized
    fun history(c: Context): List<JSONObject> {
        val raw = historyRaw(c)
        if (raw === histCacheRaw) return histCache
        val list = parseHistory(raw)
        histCacheRaw = raw
        histCache = list
        return list
    }

    @Synchronized
    fun cleanupPendingDownloads(c: Context) {
        val list = parseHistory(historyRaw(c)).toMutableList() // önbellekteki nesneleri değiştirmemek için taze kopya
        var changed = false
        for (i in 0 until list.size) {
            val item = list[i]
            val status = item.optString("status", "")
            if (status == "İndiriliyor" || status == "Sırada") {
                item.put("status", "Yarıda kaldı")
                changed = true
            }
        }
        if (changed) {
            val arr = JSONArray()
            list.forEach { arr.put(it) }
            prefs(c).edit().putString("history", arr.toString()).apply()
        }
    }

    @Synchronized
    fun upsert(c: Context, id: Long, url: String, status: String, log: String, files: List<String> = emptyList()) {
        val list = history(c).toMutableList()
        val o = JSONObject()
        o.put("id", id)
        o.put("url", url)
        o.put("status", status)
        o.put("log", log)
        if (files.isNotEmpty()) {
            val fa = JSONArray()
            files.forEach { fa.put(it) }
            o.put("files", fa)
        }
        val idx = list.indexOfFirst { it.getLong("id") == id }
        val timestamp = if (idx >= 0 && list[idx].has("timestamp")) {
            list[idx].getLong("timestamp")
        } else {
            id
        }
        o.put("timestamp", timestamp)
        if (idx >= 0) list[idx] = o else list.add(0, o)
        val arr = JSONArray()
        list.take(50).forEach { arr.put(it) }
        prefs(c).edit().putString("history", arr.toString()).apply()
    }

    /** Rapor/log için o anki ağ türü (Wi-Fi, Mobil veri, VPN...). */
    fun networkLabel(c: Context): String {
        try {
            val cm = c.getSystemService(android.net.ConnectivityManager::class.java) ?: return "bilinmiyor"
            val net = cm.activeNetwork ?: return "bağlantı yok"
            val caps = cm.getNetworkCapabilities(net) ?: return "bağlantı yok"
            return when {
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobil veri"
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "bilinmiyor"
            }
        } catch (_: Throwable) {
            return "bilinmiyor"
        }
    }

    private val platformCache = HashMap<String, String>()

    fun getPlatformName(url: String): String {
        platformCache[url]?.let { return it }
        val name = computePlatformName(url)
        if (platformCache.size > 500) platformCache.clear()
        platformCache[url] = name
        return name
    }

    private fun computePlatformName(url: String): String {
        val host = try {
            url.toUri().host ?: url
        } catch (_: Exception) {
            url
        }.lowercase().removePrefix("www.")

        return when {
            host.contains("instagram") -> "Instagram"
            host.contains("youtube") || host.contains("youtu.be") -> "YouTube"
            host.contains("tiktok") -> "TikTok"
            host.contains("twitter") || host.contains("x.com") -> "X"
            host.contains("pinterest") -> "Pinterest"
            host.contains("reddit") -> "Reddit"
            host.contains("facebook") || host.contains("fb.watch") -> "Facebook"
            host.contains("twitch") -> "Twitch"
            host.contains("spotify") -> "Spotify"
            host.contains("soundcloud") -> "SoundCloud"
            host.contains("vimeo") -> "Vimeo"
            else -> {
                val parts = host.split(".")
                val name = if (parts.size >= 2) parts[parts.size - 2] else parts[0]
                name.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
        }
    }

    fun getPlatformIconRes(platform: String): Int {
        return when (platform.lowercase()) {
            "instagram" -> R.drawable.ic_platform_instagram
            "youtube" -> R.drawable.ic_platform_youtube
            "tiktok" -> R.drawable.ic_platform_tiktok
            "x", "twitter" -> R.drawable.ic_platform_x
            else -> R.drawable.ic_platform_web
        }
    }

    // SimpleDateFormat oluşturmak pahalı; iş parçacığı başına bir kez kurulur
    private val trLocale = Locale("tr", "TR")
    private val fmtTime = ThreadLocal.withInitial { SimpleDateFormat("HH:mm", trLocale) }
    private val fmtDayMonth = ThreadLocal.withInitial { SimpleDateFormat("d MMM, HH:mm", trLocale) }
    private val fmtDayMonthYear = ThreadLocal.withInitial { SimpleDateFormat("d MMM yyyy, HH:mm", trLocale) }

    fun formatTimestamp(timeMs: Long): String {
        if (timeMs <= 0L) return ""
        val date = Date(timeMs)
        val calendarNow = Calendar.getInstance()
        val calendarTarget = Calendar.getInstance().apply { time = date }

        val timeStr = fmtTime.get()!!.format(date)

        val isSameDay = calendarNow.get(Calendar.YEAR) == calendarTarget.get(Calendar.YEAR) &&
                        calendarNow.get(Calendar.DAY_OF_YEAR) == calendarTarget.get(Calendar.DAY_OF_YEAR)

        if (isSameDay) {
            return "Bugün $timeStr"
        }

        val calendarYesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val isYesterday = calendarYesterday.get(Calendar.YEAR) == calendarTarget.get(Calendar.YEAR) &&
                          calendarYesterday.get(Calendar.DAY_OF_YEAR) == calendarTarget.get(Calendar.DAY_OF_YEAR)
        if (isYesterday) {
            return "Dün $timeStr"
        }

        val dateFormat = if (calendarNow.get(Calendar.YEAR) == calendarTarget.get(Calendar.YEAR)) {
            fmtDayMonth.get()!!
        } else {
            fmtDayMonthYear.get()!!
        }
        return dateFormat.format(date)
    }

    /** Geçmişten tek bir kaydı siler (galerideki dosyalara dokunmaz). */
    @Synchronized
    fun deleteHistoryItem(c: Context, id: Long) {
        val arr = JSONArray()
        history(c).filter { it.optLong("id", -1L) != id }.forEach { arr.put(it) }
        prefs(c).edit().putString("history", arr.toString()).apply()
    }

    /**
     * "Doğal" sıralama: sayılar sayı olarak karşılaştırılır (foto_2, foto_10'dan önce gelir).
     * Gönderideki dosya sırasını (…_1, …_2, … …_10) korumak için kullanılır.
     */
    fun naturalCompare(a: String, b: String): Int {
        val x = a.lowercase()
        val y = b.lowercase()
        var i = 0
        var j = 0
        while (i < x.length && j < y.length) {
            val cx = x[i]
            val cy = y[j]
            if (cx.isDigit() && cy.isDigit()) {
                val si = i
                while (i < x.length && x[i].isDigit()) i++
                val sj = j
                while (j < y.length && y[j].isDigit()) j++
                val nx = x.substring(si, i).trimStart('0')
                val ny = y.substring(sj, j).trimStart('0')
                if (nx.length != ny.length) return nx.length - ny.length
                val c = nx.compareTo(ny)
                if (c != 0) return c
            } else {
                if (cx != cy) return cx.compareTo(cy)
                i++
                j++
            }
        }
        return (x.length - i) - (y.length - j)
    }

    /** Birden çok geçmiş kaydını tek seferde siler. */
    @Synchronized
    fun deleteHistoryItems(c: Context, ids: Set<Long>) {
        val arr = JSONArray()
        history(c).filter { it.optLong("id", -1L) !in ids }.forEach { arr.put(it) }
        prefs(c).edit().putString("history", arr.toString()).apply()
    }

    @Synchronized
    fun clearHistory(c: Context) {
        prefs(c).edit().remove("history").apply()
    }

    const val CHANNEL_STABLE = "Stable"
    const val CHANNEL_NIGHTLY = "Nightly"

    const val AUTO_UPDATE_DISABLED = 0
    const val AUTO_UPDATE_DAILY = 1
    const val AUTO_UPDATE_WEEKLY = 2
    const val AUTO_UPDATE_MONTHLY = 3

    fun updateChannel(c: Context): String = prefs(c).getString("update_channel", CHANNEL_STABLE) ?: CHANNEL_STABLE

    fun setUpdateChannel(c: Context, v: String) {
        prefs(c).edit().putString("update_channel", v).apply()
    }

    fun autoUpdatePeriod(c: Context): Int = prefs(c).getInt("auto_update_period", AUTO_UPDATE_DISABLED)

    fun setAutoUpdatePeriod(c: Context, period: Int) {
        prefs(c).edit().putInt("auto_update_period", period).apply()
    }

    fun lastUpdateCheck(c: Context): Long = prefs(c).getLong("last_update_check", 0L)

    fun setLastUpdateCheck(c: Context, timeMs: Long) {
        prefs(c).edit().putLong("last_update_check", timeMs).apply()
    }

    fun cachedVersions(c: Context): String = prefs(c).getString("cached_versions", "Yükleniyor…") ?: "Yükleniyor…"

    fun setCachedVersions(c: Context, v: String) {
        prefs(c).edit().putString("cached_versions", v).apply()
    }

    fun shouldAutoUpdate(c: Context): Boolean {
        val period = autoUpdatePeriod(c)
        if (period == AUTO_UPDATE_DISABLED) return false
        val last = lastUpdateCheck(c)
        val now = System.currentTimeMillis()
        val intervalMs = when (period) {
            AUTO_UPDATE_DAILY -> 24 * 3600 * 1000L
            AUTO_UPDATE_WEEKLY -> 7 * 24 * 3600 * 1000L
            AUTO_UPDATE_MONTHLY -> 30 * 24 * 3600 * 1000L
            else -> return false
        }
        return (now - last) >= intervalMs
    }

    fun cleanCookieDomain(rawDomain: String): String {
        var d = rawDomain.trim().lowercase()
        if (d.startsWith("#httponly_")) {
            d = d.substring("#httponly_".length)
        }
        while (d.startsWith(".")) {
            d = d.substring(1)
        }
        if (d.startsWith("www.")) {
            d = d.substring(4)
        }
        return d
    }

    fun parseCookieKey(line: String): String? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("#") && !trimmed.startsWith("#HttpOnly_", ignoreCase = true)) return null

        val parts = if (trimmed.contains("\t")) {
            trimmed.split("\t")
        } else {
            trimmed.split(Regex("\\s+"))
        }

        if (parts.size >= 6) {
            val domain = cleanCookieDomain(parts[0])
            val path = parts[2].trim().ifEmpty { "/" }
            val name = parts[5].trim()
            if (domain.isNotEmpty() && name.isNotEmpty()) {
                return "$domain|$path|$name"
            }
        } else if (parts.size >= 2) {
            val domain = cleanCookieDomain(parts[0])
            val name = parts.last().trim()
            if (domain.isNotEmpty() && name.isNotEmpty()) {
                return "$domain|/|$name"
            }
        }
        return null
    }

    fun mergeCookies(existingText: String, newText: String): String {
        val cookieMap = LinkedHashMap<String, String>()

        fun processText(text: String) {
            text.lineSequence().forEach { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty()) return@forEach
                val key = parseCookieKey(trimmed)
                if (key != null) {
                    cookieMap[key] = trimmed
                }
            }
        }

        processText(existingText)
        processText(newText)

        if (cookieMap.isEmpty()) {
            var cleanNew = newText.trim()
            if (cleanNew.isNotEmpty() && !cleanNew.startsWith("# Netscape")) {
                cleanNew = "# Netscape HTTP Cookie File\n" + cleanNew
            }
            return cleanNew
        }

        val sb = StringBuilder()
        sb.append("# Netscape HTTP Cookie File\n")
        cookieMap.values.forEach { cookieLine ->
            sb.append(cookieLine).append("\n")
        }
        return sb.toString()
    }

    fun parseCookieDomains(rawCookieText: String): List<String> {
        val domains = LinkedHashSet<String>()
        rawCookieText.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            if (trimmed.startsWith("#") && !trimmed.startsWith("#HttpOnly_", ignoreCase = true)) return@forEach

            val parts = if (trimmed.contains("\t")) {
                trimmed.split("\t")
            } else {
                trimmed.split(Regex("\\s+"))
            }

            if (parts.isNotEmpty()) {
                val domain = cleanCookieDomain(parts[0])
                if (domain.contains(".") && domain.length >= 3) {
                    domains.add(domain)
                }
            }
        }
        return domains.toList()
    }

    fun isCookieEnabled(c: Context, domain: String): Boolean {
        return prefs(c).getBoolean("cookie_domain_$domain", true)
    }

    fun setCookieEnabled(c: Context, domain: String, enabled: Boolean) {
        prefs(c).edit().putBoolean("cookie_domain_$domain", enabled).apply()
    }

    fun isCookieDomainEnabled(c: Context, domain: String): Boolean = isCookieEnabled(c, domain)
    fun setCookieDomainEnabled(c: Context, domain: String, enabled: Boolean) = setCookieEnabled(c, domain, enabled)

    fun getCookieDisplayName(domain: String): String {
        val d = domain.lowercase()
        return when {
            d.contains("instagram") -> "Instagram"
            d.contains("youtube") || d.contains("youtu.be") -> "YouTube"
            d.contains("tiktok") -> "TikTok"
            d.contains("twitter") || d.contains("x.com") -> "X"
            d.contains("pinterest") -> "Pinterest"
            d.contains("reddit") -> "Reddit"
            d.contains("facebook") || d.contains("fb.watch") -> "Facebook"
            d.contains("twitch") -> "Twitch"
            d.contains("spotify") -> "Spotify"
            d.contains("soundcloud") -> "SoundCloud"
            d.contains("vimeo") -> "Vimeo"
            else -> {
                val parts = d.split(".")
                val name = if (parts.size >= 2) parts[parts.size - 2] else parts[0]
                name.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
        }
    }
}
