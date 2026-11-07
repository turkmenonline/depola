package com.example.gdl

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONObject
import java.io.File

class SettingsActivity : AppCompatActivity() {
    private lateinit var ytDlpVersionText: TextView
    private lateinit var galleryDlVersionText: TextView
    private lateinit var domainRowsLayout: LinearLayout
    private lateinit var pageView: View
    private val currentIndex = 2

    private val mainHandler = Handler(Looper.getMainLooper())

    private fun cookieFile() = File(filesDir, "cookies.txt")

    private fun d(v: Int) = Ui.dp(this, v)

    private fun toast(t: String) = Ui.toast(this, t)

    /** Çerez kaynaklı site satırları: her satır bir anahtar, altında ince çizgi. */
    private fun updateStatus() {
        val f = cookieFile()
        val saved = f.exists() && f.length() > 0

        if (::domainRowsLayout.isInitialized) {
            domainRowsLayout.removeAllViews()
            if (saved) {
                val content = f.readText()
                val domains = Store.parseCookieDomains(content)
                if (domains.isNotEmpty()) {
                    domainRowsLayout.visibility = View.VISIBLE
                    domains.forEach { domain ->
                        val displayName = Store.getCookieDisplayName(domain)
                        val row = Ui.switchRow(this, displayName, Store.isCookieEnabled(this, domain)) { checked ->
                            Store.setCookieEnabled(this, domain, checked)
                        }
                        domainRowsLayout.addView(row, Ui.lp(Ui.MATCH, Ui.WRAP))
                        domainRowsLayout.addView(Ui.separator(this))
                    }
                } else {
                    domainRowsLayout.visibility = View.GONE
                }
            } else {
                domainRowsLayout.visibility = View.GONE
            }
        }
    }

    private fun saveCookies(raw: String, isMerge: Boolean = true) {
        val t = raw.replace("\r\n", "\n").trim()
        if (t.isEmpty()) {
            toast("Boş içerik")
            return
        }

        val f = cookieFile()
        val existing = if (f.exists() && f.length() > 0) f.readText() else ""
        val finalContent = if (isMerge && existing.isNotEmpty()) {
            Store.mergeCookies(existing, t)
        } else {
            if (!t.lineSequence().first().contains("Netscape HTTP Cookie File")) {
                "# Netscape HTTP Cookie File\n" + t
            } else {
                t
            }
        }

        f.writeText(finalContent.trimEnd() + "\n")
        updateStatus()
        val domains = Store.parseCookieDomains(finalContent)
        val domainCount = domains.size
        if (isMerge && existing.isNotEmpty()) {
            toast("Çerezler birleştirildi ($domainCount site)")
        } else {
            toast("Çerez kaydedildi")
        }
    }

    override fun onResume() {
        super.onResume()
        // Uygulama açılınca biten indirmelerin bildirimlerini temizle
        DownloadService.clearResultNotifications(this)
    }

    private fun loadEngineVersions() {
        val updatesDir = File(filesDir, "python_updates")
        Thread {
            try {
                if (!Python.isStarted()) Python.start(AndroidPlatform(this))
                val py = Python.getInstance()
                val dlModule = py.getModule("dl")
                val jsonStr = dlModule.callAttr("get_versions_json", updatesDir.absolutePath).toString()

                val obj = JSONObject(jsonStr)
                val ytVer = obj.optString("yt_dlp", "bilinmiyor")
                val gdlVer = obj.optString("gallery_dl", "bilinmiyor")

                val fullVer = "yt-dlp $ytVer • gallery-dl $gdlVer"
                Store.setCachedVersions(this, fullVer)

                mainHandler.post {
                    ytDlpVersionText.text = "Sürüm: $ytVer"
                    galleryDlVersionText.text = "Sürüm: $gdlVer"
                }

                if (Store.shouldAutoUpdate(this)) {
                    runYtDlpUpdate(isAuto = true)
                }
            } catch (_: Exception) {}
        }.start()
    }

    private fun runYtDlpUpdate(isAuto: Boolean = false) {
        if (!isAuto) toast("yt-dlp güncellemesi başlatıldı…")
        ytDlpVersionText.text = "Güncelleniyor…"
        val updatesDir = File(filesDir, "python_updates")

        Thread {
            try {
                if (!Python.isStarted()) Python.start(AndroidPlatform(this))
                val py = Python.getInstance()
                val dlModule = py.getModule("dl")
                val channel = Store.updateChannel(this)

                val newVer = dlModule.callAttr("update_yt_dlp", updatesDir.absolutePath, channel).toString()
                Store.setLastUpdateCheck(this, System.currentTimeMillis())

                mainHandler.post {
                    ytDlpVersionText.text = "Sürüm: $newVer"
                    toast("yt-dlp başarıyla güncellendi!")
                }
            } catch (e: Exception) {
                mainHandler.post {
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: e.toString()
                    loadEngineVersions()
                    if (!isAuto) toast("yt-dlp hatası: $msg")
                }
            }
        }.start()
    }

    private fun runGalleryDlUpdate() {
        toast("gallery-dl güncellemesi başlatıldı…")
        galleryDlVersionText.text = "Güncelleniyor…"
        val updatesDir = File(filesDir, "python_updates")

        Thread {
            try {
                if (!Python.isStarted()) Python.start(AndroidPlatform(this))
                val py = Python.getInstance()
                val dlModule = py.getModule("dl")

                val newVer = dlModule.callAttr("update_gallery_dl", updatesDir.absolutePath).toString()

                mainHandler.post {
                    galleryDlVersionText.text = "Sürüm: $newVer"
                    toast("gallery-dl başarıyla güncellendi!")
                }
            } catch (e: Exception) {
                mainHandler.post {
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: e.toString()
                    loadEngineVersions()
                    toast("gallery-dl hatası: $msg")
                }
            }
        }.start()
    }


    /** Motoru bir önceki çalışan sürüme (yedek yoksa uygulamayla gelen sürüme) döndürür. */
    private fun runRollback(pyFn: String, engineName: String) {
        toast("$engineName geri alınıyor…")
        val updatesDir = File(filesDir, "python_updates")
        Thread {
            try {
                if (!Python.isStarted()) Python.start(AndroidPlatform(this))
                val dlModule = Python.getInstance().getModule("dl")
                val ver = dlModule.callAttr(pyFn, updatesDir.absolutePath).toString()
                Store.setAutoUpdatePeriod(this, Store.AUTO_UPDATE_DISABLED)
                mainHandler.post {
                    loadEngineVersions()
                    toast("$engineName $ver sürümüne dönüldü. Otomatik güncelleme kapatıldı.")
                }
            } catch (e: Exception) {
                mainHandler.post {
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: e.toString()
                    loadEngineVersions()
                    toast("Geri alınamadı: $msg")
                }
            }
        }.start()
    }

    /** Güncelleme kanalı ve otomatik güncelleme periyodu: alttan açılan sayfa, onay işaretli seçim listeleri. */
    private fun showUpdateSettingsDialog() {
        val c: Context = this
        var currentCh = Store.updateChannel(this)
        var currentPeriod = Store.autoUpdatePeriod(this)

        val channelOptions = listOf(
            Store.CHANNEL_STABLE to "Stable (PyPI Kararlı)",
            Store.CHANNEL_NIGHTLY to "Nightly (GitHub En Son)"
        )
        val periodOptions = listOf(
            Store.AUTO_UPDATE_DISABLED to "Devre dışı bırakıldı",
            Store.AUTO_UPDATE_DAILY to "Her gün",
            Store.AUTO_UPDATE_WEEKLY to "Her hafta",
            Store.AUTO_UPDATE_MONTHLY to "Her ay"
        )

        val dialog = Ui.sheet(c, "Güncelleme Ayarları") { body, dismiss ->
            fun <T> optionSection(
                header: String,
                options: List<Pair<T, String>>,
                current: () -> T,
                onPick: (T) -> Unit
            ) {
                val holder = FrameLayout(c)
                fun render() {
                    holder.removeAllViews()
                    val rows = options.map { (key, label) ->
                        Ui.checkRow(c, label, key == current()) {
                            onPick(key)
                            render()
                        }
                    }
                    holder.addView(
                        Ui.iosGroupedCard(c, rows, 16, Ui.sheetCardBg(c)),
                        FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP)
                    )
                }
                render()
                body.addView(Ui.sectionHeader(c, header), Ui.lp(Ui.MATCH, Ui.WRAP, t = d(4), b = d(6)))
                body.addView(holder, Ui.lp(Ui.MATCH, Ui.WRAP, b = d(16)))
            }

            optionSection("Güncelleme kanalı", channelOptions, { currentCh }) { currentCh = it }
            optionSection("Otomatik güncelleme", periodOptions, { currentPeriod }) { currentPeriod = it }

            // Sürüm geri alma: yeni sürüm bozuksa önceki çalışan sürüme dön
            fun rollbackRow(label: String, fn: String, engineName: String) =
                Ui.listRow(c, label, subtitle = "Önceki çalışan sürüme döner", chevron = true, onClick = {
                    Ui.alert(
                        c,
                        "$engineName geri alınsın mı?",
                        "Önceki sürüme dönülür. Bozuk sürüm yeniden inmesin diye otomatik güncelleme de kapatılır.",
                        confirmText = "Geri al"
                    ) {
                        dismiss()
                        runRollback(fn, engineName)
                    }
                })
            body.addView(Ui.sectionHeader(c, "Sürüm geri alma"), Ui.lp(Ui.MATCH, Ui.WRAP, t = d(4), b = d(6)))
            body.addView(
                Ui.iosGroupedCard(
                    c,
                    listOf(
                        rollbackRow("yt-dlp'yi geri al", "rollback_yt_dlp", "yt-dlp"),
                        rollbackRow("gallery-dl'yi geri al", "rollback_gallery_dl", "gallery-dl")
                    ),
                    16,
                    Ui.sheetCardBg(c)
                ),
                Ui.lp(Ui.MATCH, Ui.WRAP, b = d(16))
            )

            body.addView(
                Ui.button(c, "Onayla", Ui.Kind.FILLED) {
                    Store.setUpdateChannel(this@SettingsActivity, currentCh)
                    Store.setAutoUpdatePeriod(this@SettingsActivity, currentPeriod)
                    toast("Ayarlar kaydedildi")
                    dismiss()
                },
                Ui.lp(Ui.MATCH, Ui.WRAP, t = d(4))
            )
        }
        dialog.show()
    }

    /** Hangi sitelerin çerezlerinin silineceğini seçtiren uyarı. */
    private fun showDeleteCookiesDialog() {
        val c: Context = this
        val f = cookieFile()
        if (!f.exists() || f.length() == 0L) {
            toast("Kayıtlı çerez yok")
            return
        }

        val domains = Store.parseCookieDomains(f.readText())
        val selected = mutableMapOf<String, Boolean>()
        domains.forEach { selected[it] = true }

        Ui.alert(
            c,
            "Çerezleri Sil",
            "Kaldırmak istediğiniz çerezleri seçin:",
            confirmText = "Sil",
            destructive = true,
            cancelText = "Vazgeç",
            content = { body ->
                val rows = domains.map { domain ->
                    val check = Ui.icon(c, R.drawable.ic_check, 18, Ui.primary(c))
                    Ui.listRow(
                        c,
                        Store.getCookieDisplayName(domain),
                        trailing = check,
                        onClick = {
                            val now = !(selected[domain] ?: false)
                            selected[domain] = now
                            check.visibility = if (now) View.VISIBLE else View.INVISIBLE
                        }
                    )
                }
                val box = Ui.stack(c, rows).apply {
                    background = Ui.shape(Ui.fill(c), d(18).toFloat())
                    clipToOutline = true
                }
                body.addView(box, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(14)))
            }
        ) {
            val selectedDomains = selected.filter { it.value }.keys
            if (selectedDomains.isNotEmpty()) {
                val allDomains = selected.keys
                if (selectedDomains.containsAll(allDomains)) {
                    cookieFile().delete()
                    updateStatus()
                } else {
                    val currentContent = cookieFile().readText()
                    val remainingLines = mutableListOf<String>()
                    currentContent.lineSequence().forEach { line ->
                        val trimmed = line.trim()
                        if (trimmed.isEmpty() || (trimmed.startsWith("#") && !trimmed.startsWith("#HttpOnly_", ignoreCase = true))) {
                            remainingLines.add(line)
                        } else {
                            val parts = if (trimmed.contains("\t")) trimmed.split("\t") else trimmed.split(Regex("\\s+"))
                            if (parts.isNotEmpty()) {
                                val domain = Store.cleanCookieDomain(parts[0])
                                if (!selectedDomains.any { sd -> domain == sd || domain.endsWith(".$sd") }) {
                                    remainingLines.add(line)
                                }
                            } else {
                                remainingLines.add(line)
                            }
                        }
                    }
                    val hasData = remainingLines.any { it.trim().isNotEmpty() && !it.trim().startsWith("#") }
                    if (hasData) {
                        cookieFile().writeText(remainingLines.joinToString("\n").trimEnd() + "\n")
                    } else {
                        cookieFile().delete()
                    }
                    updateStatus()
                }
            }
        }.show()
    }

    private fun showClearHistoryDialog() {
        Ui.alert(
            this,
            "Geçmişi Temizle",
            "Tüm indirme kayıtları silinecektir. Galerideki dosyalarınıza dokunulmaz.",
            confirmText = "Temizle",
            destructive = true,
            cancelText = "Vazgeç"
        ) {
            Store.clearHistory(this)
            toast("Geçmiş temizlendi")
        }.show()
    }

    @Suppress("DEPRECATION")
    override fun finish() {
        super.finish()
        overridePendingTransition(0, 0)
    }

    @Suppress("DEPRECATION")
    private fun navigateToTab(targetIndex: Int, currentIndex: Int) {
        if (targetIndex == currentIndex) return
        val intent = when (targetIndex) {
            0 -> Intent(this, MainActivity::class.java)
            1 -> Intent(this, HistoryActivity::class.java)
            2 -> Intent(this, SettingsActivity::class.java)
            else -> return
        }.apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra("from_index", this@SettingsActivity.currentIndex)
        }
        startActivity(intent)
        overridePendingTransition(0, 0)
    }

    private var focusRoot: View? = null

    /** Yazı alanının dışına dokunulunca odağı bırak ve klavyeyi kapat. */
    private fun releaseFocusIfTouchOutside(ev: MotionEvent) {
        try {
            val f = currentFocus
            if (f is EditText) {
                val r = android.graphics.Rect()
                f.getGlobalVisibleRect(r)
                if (!r.contains(ev.rawX.toInt(), ev.rawY.toInt())) releaseInputFocus()
            }
        } catch (_: Throwable) {
        }
    }

    private fun releaseInputFocus() {
        try {
            val f = currentFocus
            val imm = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            imm?.hideSoftInputFromWindow((f ?: window.decorView).windowToken, 0)
            f?.clearFocus()
            focusRoot?.requestFocus()
        } catch (_: Throwable) {
        }
    }

    override fun onPause() {
        // Başka sayfaya giderken odağı bırak; yoksa dönünce klavye kendiliğinden açılıyor.
        releaseInputFocus()
        super.onPause()
    }


    private var touchDownX = 0f
    private var touchDownY = 0f
    private var isHorizontalSwipe = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.action) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = ev.rawX
                touchDownY = ev.rawY
                releaseFocusIfTouchOutside(ev)
                isHorizontalSwipe = false
            }
            MotionEvent.ACTION_MOVE -> {
                val deltaX = ev.rawX - touchDownX
                val deltaY = ev.rawY - touchDownY
                if (Math.abs(deltaX) > Math.abs(deltaY) && Math.abs(deltaX) > 25) {
                    isHorizontalSwipe = true
                }
            }
            MotionEvent.ACTION_UP -> {
                if (isHorizontalSwipe) {
                    val deltaX = ev.rawX - touchDownX
                    if (Math.abs(deltaX) > 100) {
                        if (deltaX > 0) {
                            onSwipeRight()
                        } else {
                            onSwipeLeft()
                        }
                        isHorizontalSwipe = false
                        return true
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun onSwipeLeft() {
        // no-op
    }

    private fun onSwipeRight() {
        navigateToTab(1, 2)
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            Store.applyTheme(this)
        } catch (_: Throwable) {}
        super.onCreate(savedInstanceState)

        val c: Context = this
        val screen = Ui.screen(this, "Ayarlar", currentIndex) { index ->
            navigateToTab(index, 2)
        }
        val content = screen.content

        // Başlık + grup + dipnot(lar) ekler
        fun section(header: String?, card: View, vararg footers: View) {
            val topGap = if (content.childCount <= 1) d(4) else d(26)
            if (header != null) {
                content.addView(Ui.sectionHeader(c, header), Ui.lp(Ui.MATCH, Ui.WRAP, t = topGap, b = d(6)))
                content.addView(card, Ui.lp(Ui.MATCH, Ui.WRAP))
            } else {
                content.addView(card, Ui.lp(Ui.MATCH, Ui.WRAP, t = topGap))
            }
            footers.forEach { content.addView(it, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(8))) }
        }

        // ---- Motorlar ----
        ytDlpVersionText = Ui.text(c, "Sürüm: Yükleniyor…", 13f, Ui.mutedClr(c))
        galleryDlVersionText = Ui.text(c, "Sürüm: Yükleniyor…", 13f, Ui.mutedClr(c))

        fun engineRow(title: String, sub: View, vararg buttons: View): LinearLayout =
            LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = d(60)
                setPadding(d(16), d(8), d(8), d(8))
                val col = LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(Ui.text(c, title, 17f, Ui.textClr(c)))
                    addView(sub, Ui.lp(Ui.WRAP, Ui.WRAP, t = d(2)))
                }
                addView(col, Ui.lp(0, Ui.WRAP, 1f))
                buttons.forEach { addView(it, Ui.lp(d(44), d(44))) }
            }

        val ytRow = engineRow(
            "yt-dlp (Video Motoru)",
            ytDlpVersionText,
            Ui.iconButton(c, R.drawable.ic_update, "Güncelle") { runYtDlpUpdate() },
            Ui.iconButton(c, R.drawable.ic_tab_settings, "Güncelleme ayarları") { showUpdateSettingsDialog() }
        )
        val gdlSub = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(galleryDlVersionText)
            addView(Ui.pill(c, "Kararlı", Ui.ok(c), Ui.okBg(c)), Ui.lp(Ui.WRAP, Ui.WRAP, l = d(8)))
        }
        val gdlRow = engineRow(
            "gallery-dl (Fotoğraf Motoru)",
            gdlSub,
            Ui.iconButton(c, R.drawable.ic_update, "Güncelle") { runGalleryDlUpdate() }
        )
        section("Motorlar", Ui.iosGroupedCard(c, listOf(ytRow, gdlRow)))

        // ---- Görünüm ----
        val themeHolder = FrameLayout(c).apply { setPadding(d(16), d(12), d(16), d(12)) }
        fun updateThemeSegment() {
            themeHolder.removeAllViews()
            val currentTheme = Store.themeMode(c)
            val themeModes = listOf(
                Pair("Sistem", Store.THEME_SYSTEM),
                Pair("Açık", Store.THEME_LIGHT),
                Pair("Koyu", Store.THEME_DARK)
            )
            val selIndex = themeModes.indexOfFirst { it.second == currentTheme }.coerceAtLeast(0)
            val seg = Ui.segmentedControl(c, themeModes.map { it.first }, selIndex) { idx ->
                val newMode = themeModes[idx].second
                if (Store.themeMode(c) != newMode) {
                    Store.setThemeMode(c, newMode)
                    Store.applyTheme(c)
                }
            }
            themeHolder.addView(seg, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        }
        updateThemeSegment()
        section(
            "Görünüm",
            Ui.iosGroupedCard(
                c,
                listOf(
                    themeHolder,
                    Ui.switchRow(c, "Açılış animasyonu", Store.splashEnabled(c)) { on ->
                        Store.setSplashEnabled(c, on)
                    }
                )
            ),
            Ui.sectionFooter(c, "Arayüz rengini tercihine göre ayarlar. Açılış animasyonu uygulama ilk açıldığında oynar; dokununca atlanır.")
        )

        // ---- Alt sayfalar: İndirme / Müzik / Kaydetme (tek kart) ----
        val downloadRow = Ui.listRow(c, "İndirme", subtitle = "Altyazı, kapak, Wi-Fi kısıtı, pano önerisi", chevron = true, onClick = {
            startActivity(Intent(this, DownloadSettingsActivity::class.java))
        })
        val musicRow = Ui.listRow(c, "Müzik", subtitle = "Çıkış biçimi, kapak, etiketler, otomatik indirme", chevron = true, onClick = {
            startActivity(Intent(this, MusicSettingsActivity::class.java))
        })
        val saveRow = Ui.listRow(c, "Kaydetme", subtitle = "Klasör adı, dosya adı biçimi, şablonlar", chevron = true, onClick = {
            startActivity(Intent(this, SaveSettingsActivity::class.java))
        })
        section(null, Ui.iosGroupedCard(c, listOf(downloadRow, musicRow, saveRow)))

        // ---- Çerez ----
        domainRowsLayout = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        updateStatus()

        @Suppress("DEPRECATION")
        val importRow = Ui.listRow(c, "Dosyadan aktar", titleColor = Ui.primary(c), onClick = {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            startActivityForResult(i, 1)
        })
        val deleteRow = Ui.listRow(c, "Çerezi sil", titleColor = Ui.err(c), onClick = { showDeleteCookiesDialog() })
        val cookieCard = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.shape(Ui.cardBg(c), d(26).toFloat())
            clipToOutline = true
            addView(domainRowsLayout, Ui.lp(Ui.MATCH, Ui.WRAP))
            addView(importRow, Ui.lp(Ui.MATCH, Ui.WRAP))
            addView(Ui.separator(c))
            addView(deleteRow, Ui.lp(Ui.MATCH, Ui.WRAP))
        }
        section(
            "Çerez",
            cookieCard,
            Ui.sectionFooter(c, "Giriş isteyen siteler için cookies.txt (Netscape biçimi)")
        )

        // ---- Geçmiş ----
        val clearRow = Ui.listRow(c, "Geçmişi temizle", titleColor = Ui.err(c), onClick = { showClearHistoryDialog() })
        section(
            "Geçmiş",
            Ui.iosGroupedCard(c, listOf(clearRow)),
            Ui.sectionFooter(c, "İndirme geçmişini ve kayıtlarını temizler. Galerideki dosyalara dokunmaz.")
        )

        pageView = screen.page
        setContentView(screen.root)
        // Hiçbir yazı alanı kendiliğinden odak almasın (klavye kendiliğinden açılmasın)
        screen.root.isFocusable = true
        screen.root.isFocusableInTouchMode = true
        focusRoot = screen.root
        screen.root.requestFocus()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        Ui.setupEdgeToEdge(this, screen.root)

        loadEngineVersions()
        handlePageAnimation(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePageAnimation(intent)
    }

    private fun handlePageAnimation(intent: Intent?) {
        val fromIndex = intent?.getIntExtra("from_index", -1) ?: -1
        if (fromIndex != -1) {
            val fromRight = fromIndex < currentIndex
            Ui.animatePageIn(pageView, fromRight)
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val txt = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (txt == null) toast("Dosya okunamadı") else saveCookies(txt, isMerge = true)
        }
    }
}
