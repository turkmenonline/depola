package com.example.gdl

import android.app.ActivityOptions
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.util.Size
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class HistoryActivity : AppCompatActivity() {
    private lateinit var historyListLayout: LinearLayout
    private companion object {
        const val TYPE_VIDEO = "video"
        const val TYPE_PHOTO = "photo"
        const val TYPE_MUSIC = "music"
        const val TYPE_FAILED = "failed"
    }
    private lateinit var pageView: View
    private val currentIndex = 1
    private var hist: List<JSONObject> = emptyList()
    private var pendingExportText: String = ""
    private var selecting = false
    private var searchQuery = ""
    // Filtreler (Filtre sayfasından): tür ve platform; null = hepsi
    // Performans: ilk açılışta liste kareler arasına yayılarak kurulur; sonraki yenilemeler eşzamanlıdır
    // (kaydırma konumu bozulmasın). reloadGen eski, yarım kalmış kurulumları iptal eder.
    private var loadedOnce = false
    private var reloadGen = 0
    private var lastBuiltRaw: String? = null
    private var reloadPosted = false
    private val typeFilter = mutableSetOf<String>()
    private val platformFilter = mutableSetOf<String>()
    private lateinit var searchField: EditText
    private val selectedIds = mutableSetOf<Long>()
    private lateinit var backCallback: OnBackPressedCallback

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.openOutputStream(uri)?.use {
                it.write(pendingExportText.toByteArray(Charsets.UTF_8))
            }
            Ui.toast(this, "TXT kaydedildi")
        } catch (e: Exception) {
            Ui.toast(this, "Kaydedilemedi: ${e.message}", long = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            Store.applyTheme(this)
        } catch (_: Throwable) {}
        super.onCreate(savedInstanceState)

        // Sayfa iskeleti: büyük başlık + kaydırınca küçülen başlık + yüzen tab bar
        val screen = Ui.screen(this, "Geçmiş", currentIndex) { index ->
            navigateToTab(index, 1)
        }

        searchField = Ui.field(this, "Ara").apply {
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    releaseInputFocus()
                    true
                } else false
            }
            visibility = View.GONE
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    searchQuery = s?.toString()?.trim()?.lowercase() ?: ""
                    reloadHistory()
                }
            })
        }
        screen.content.addView(searchField, Ui.lp(Ui.MATCH, Ui.WRAP, b = Ui.dp(this, 16)))

        historyListLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        screen.content.addView(historyListLayout, Ui.lp(Ui.MATCH, Ui.WRAP))

        pageView = screen.page
        setContentView(screen.root)
        // Hiçbir yazı alanı kendiliğinden odak almasın (klavye kendiliğinden açılmasın)
        screen.root.isFocusable = true
        screen.root.isFocusableInTouchMode = true
        focusRoot = screen.root
        screen.root.requestFocus()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        Ui.setupEdgeToEdge(this, screen.root)
        handlePageAnimation(intent)

        // Seçim modundayken geri tuşu önce seçimi kapatır
        backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                exitSelection()
            }
        }
        onBackPressedDispatcher.addCallback(this, backCallback)
    }

    private fun enterSelection(firstId: Long) {
        selecting = true
        selectedIds.clear()
        selectedIds.add(firstId)
        backCallback.isEnabled = true
        reloadHistory()
    }

    private fun exitSelection() {
        selecting = false
        selectedIds.clear()
        backCallback.isEnabled = false
        reloadHistory()
    }

    private fun toggleSelected(id: Long) {
        if (!selectedIds.remove(id)) selectedIds.add(id)
        reloadHistory()
    }

    private fun confirmDeleteSelected() {
        val count = selectedIds.size
        if (count == 0) return
        Ui.alert(
            this,
            "$count Kaydı Sil",
            "Seçilen indirme kayıtları geçmişten silinecek. Galerideki dosyalara dokunulmaz.",
            confirmText = "Sil",
            destructive = true,
            cancelText = "Vazgeç"
        ) {
            Store.deleteHistoryItems(this, selectedIds.toSet())
            exitSelection()
        }.show()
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
            putExtra("from_index", this@HistoryActivity.currentIndex)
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
        navigateToTab(2, 1)
    }

    private fun onSwipeRight() {
        navigateToTab(0, 1)
    }

    /** Açık indirme detayındaki önizleme ızgarasını yeniler (detay kapalıysa null). */
    private var refreshDetailGrid: (() -> Unit)? = null

    override fun onResume() {
        super.onResume()
        DownloadService.clearResultNotifications(this)
        // İlk açılışta ağır kurulum sekme geçiş animasyonunu takıltmasın diye bir sonraki kareye ertelenir
        if (loadedOnce) {
            reloadHistory()
        } else {
            // Sekme geçişinde sayfa kayarak girer (220 ms); liste kurulumu animasyonu bölmesin, bittikten sonra başlasın
            val slideIn = intent?.getIntExtra("from_index", -1) != -1
            historyListLayout.postDelayed({ reloadHistory() }, if (slideIn) 230L else 0L)
        }
        // Galeride dosya silinip geri dönülünce açık detay kartı da hemen güncellensin
        refreshDetailGrid?.invoke()
    }

    private val globalStateListener: () -> Unit = {
        runOnUiThread {
            // Liste yalnızca biten kayıtları gösterir; kayıtlar değişmediyse (ilerleme güncellemeleri) yeniden kurma,
            // değiştiyse de art arda gelenleri tek yenilemede topla
            if (Store.historyRaw(this) !== lastBuiltRaw && !reloadPosted) {
                reloadPosted = true
                historyListLayout.postDelayed({
                    reloadPosted = false
                    reloadHistory()
                }, 200)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        DownloadService.addStateListener(globalStateListener)
    }

    override fun onStop() {
        super.onStop()
        DownloadService.removeStateListener(globalStateListener)
    }

    /** Günün başlangıcı (yerel saat) — gün başlıkları için anahtar. */
    private fun dayKey(ts: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = ts
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun dayLabel(key: Long): String {
        val today = dayKey(System.currentTimeMillis())
        val yesterday = dayKey(today - 12L * 3600L * 1000L)
        return when (key) {
            today -> "Bugün"
            yesterday -> "Dün"
            else -> SimpleDateFormat("d MMMM yyyy", Locale("tr", "TR")).format(Date(key))
        }
    }

    private fun reloadHistory() {
        fun d(v: Int) = Ui.dp(this, v)
        lastBuiltRaw = Store.historyRaw(this)
        val gen = ++reloadGen
        hist = Store.history(this).filter { item ->
            val s = item.optString("status", "")
            s != DownloadService.STATUS_QUEUED && s != DownloadService.STATUS_DOWNLOADING
        }
        historyListLayout.removeAllViews()
        searchField.visibility = if (hist.isEmpty()) View.GONE else View.VISIBLE

        if (hist.isEmpty()) {
            historyListLayout.addView(
                Ui.emptyState(
                    this,
                    R.drawable.ic_history,
                    "Henüz İndirme Yok",
                    "Yapılan indirmeler burada listelenir."
                ),
                Ui.lp(Ui.MATCH, Ui.WRAP)
            )
            loadedOnce = true
            return
        }

        // Filtre satırı (boş sonuçta da görünür ki filtre temizlenebilsin)
        historyListLayout.addView(buildFilterRow(), Ui.lp(Ui.MATCH, Ui.WRAP))

        // Arama (platform adı, link ya da durum) + tür + platform filtresi birlikte uygulanır
        val shown = hist.filter { item ->
            val url = item.optString("url", "")
            val platform = Store.getPlatformName(url)
            val searchOk = searchQuery.isEmpty() ||
                platform.lowercase().contains(searchQuery) ||
                url.lowercase().contains(searchQuery) ||
                item.optString("status", "").lowercase().contains(searchQuery)
            // Aynı grupta seçilenlerden biri yeter (VEYA); tür ve platform grupları birlikte sağlanmalı (VE)
            val typeOk = typeFilter.isEmpty() || recordTypes(item).any { it in typeFilter }
            val platformOk = platformFilter.isEmpty() || platform in platformFilter
            searchOk && typeOk && platformOk
        }
        if (shown.isEmpty()) {
            historyListLayout.addView(
                Ui.emptyState(this, R.drawable.ic_history, "Sonuç Yok", "Arama ve filtrene uyan kayıt bulunamadı."),
                Ui.lp(Ui.MATCH, Ui.WRAP)
            )
            loadedOnce = true
            return
        }

        // Seçim modunda üstte: kaç kayıt seçili + Tümünü seç / Bitti / Tekrar İndir / Sil
        if (selecting) {
            selectedIds.retainAll(hist.map { it.optLong("id", -1L) }.toSet())
            val shownIds = shown.map { it.optLong("id", -1L) }.toSet()
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(d(16), d(14), d(16), d(14))
                background = Ui.shape(Ui.cardBg(this@HistoryActivity), d(26).toFloat())
            }
            bar.addView(
                Ui.text(this, if (selectedIds.isEmpty()) "Kayıt seçin" else "${selectedIds.size} kayıt seçildi", 17f, Ui.textClr(this), semi = true),
                Ui.lp(Ui.MATCH, Ui.WRAP, b = d(12))
            )
            fun small(label: String, kind: Ui.Kind, onClick: () -> Unit) =
                Ui.button(this, label, kind, 40, onClick).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setPadding(d(8), 0, d(8), 0)
                }
            val allSelected = selectedIds.containsAll(shownIds)
            val btnAll = small(if (allSelected) "Seçimi kaldır" else "Tümünü seç", Ui.Kind.OUTLINE) {
                if (allSelected) selectedIds.removeAll(shownIds) else selectedIds.addAll(shownIds)
                reloadHistory()
            }
            val btnDone = small("Bitti", Ui.Kind.OUTLINE) { exitSelection() }
            val btnRetry = small("Tekrar İndir", Ui.Kind.TONAL) { retrySelected() }
            val btnDelete = small("Sil", Ui.Kind.DANGER) { confirmDeleteSelected() }
            btnRetry.alpha = if (selectedIds.isEmpty()) 0.4f else 1f
            btnDelete.alpha = if (selectedIds.isEmpty()) 0.4f else 1f
            val row1 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(btnAll, Ui.lp(0, Ui.WRAP, 1f, r = d(6)))
                addView(btnDone, Ui.lp(0, Ui.WRAP, 1f, l = d(6)))
            }
            val row2 = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(btnRetry, Ui.lp(0, Ui.WRAP, 1f, r = d(6)))
                addView(btnDelete, Ui.lp(0, Ui.WRAP, 1f, l = d(6)))
            }
            bar.addView(row1, Ui.lp(Ui.MATCH, Ui.WRAP))
            bar.addView(row2, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(12)))
            historyListLayout.addView(bar, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(12)))
        }

        // Başarısız indirmeler için tek dokunuşluk "Hepsini tekrar dene" kartı
        if (!selecting && searchQuery.isEmpty()) {
            val failedUrls = retryableFailedUrls()
            if (failedUrls.isNotEmpty()) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(d(16), d(10), d(10), d(10))
                    background = Ui.shape(Ui.cardBg(this@HistoryActivity), d(26).toFloat())
                }
                card.addView(
                    Ui.text(this, "${failedUrls.size} başarısız indirme", 16f, Ui.textClr(this)),
                    Ui.lp(0, Ui.WRAP, 1f)
                )
                val btn = Ui.button(this, "Hepsini tekrar dene", Ui.Kind.TONAL, 40) {
                    retryUrls(failedUrls)
                }.apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setPadding(d(14), 0, d(14), 0)
                }
                card.addView(btn, Ui.lp(Ui.WRAP, Ui.WRAP))
                historyListLayout.addView(card, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(12)))
            }
        }

        // Aynı güne ait indirmeler tek bir inset grouped grupta, gün başlığıyla
        var firstGroupDone = false
        fun buildRow(h: JSONObject): View {
            val itemId = h.optLong("id", -1L)
            val row = HistoryRow(this)
            row.bind(h)
            row.setSelection(selecting, selectedIds.contains(itemId))
            row.setOnClickListener {
                if (selecting) toggleSelected(itemId) else showItem(h)
            }
            row.setOnLongClickListener {
                if (!selecting) enterSelection(itemId)
                true
            }
            return row
        }
        fun addGroup(key: Long, rows: List<View>) {
            // İlk gün başlığı üstteki bloktan (filtre satırı vb.) kısa aralıkla; sonraki günler arası daha geniş
            val topGap = if (!firstGroupDone && historyListLayout.childCount > 0) d(16)
                else if (historyListLayout.childCount == 0) 0 else d(24)
            firstGroupDone = true
            historyListLayout.addView(
                Ui.sectionHeader(this, dayLabel(key)),
                Ui.lp(Ui.MATCH, Ui.WRAP, t = topGap, b = d(6))
            )
            // Ayırıcı, simge + boşluktan sonra (metnin başladığı yerden) başlar
            historyListLayout.addView(Ui.iosGroupedCard(this, rows, if (selecting) 104 else 68), Ui.lp(Ui.MATCH, Ui.WRAP))
        }

        // Ardışık aynı gün kayıtları bir grup (önceki davranışla aynı)
        val groups = ArrayList<Pair<Long, MutableList<JSONObject>>>()
        shown.forEach { h ->
            val ts = h.optLong("timestamp", h.optLong("id", System.currentTimeMillis()))
            val key = dayKey(ts)
            if (groups.isEmpty() || groups.last().first != key) groups.add(key to mutableListOf(h))
            else groups.last().second.add(h)
        }

        // İlk açılışta satırlar kare başına birkaç tane kurulur (ilk karede 4, sonra 6'şar); gün kartı, günün
        // satırları bitince eklenir. Sonraki yenilemelerde hepsi tek seferde kurulur ki kaydırma konumu bozulmasın.
        var gi = 0
        var ri = 0
        var pending = ArrayList<View>()
        var first = true
        fun renderBatch() {
            if (gen != reloadGen) return // araya yeni bir yenileme girdi, bu kurulum iptal
            val limit = if (loadedOnce) Int.MAX_VALUE else if (first) 4 else 6
            first = false
            var n = 0
            while (gi < groups.size && n < limit) {
                val g = groups[gi]
                while (ri < g.second.size && n < limit) {
                    pending.add(buildRow(g.second[ri]))
                    ri++
                    n++
                }
                if (ri >= g.second.size) {
                    addGroup(g.first, pending)
                    pending = ArrayList()
                    ri = 0
                    gi++
                }
            }
            if (gi < groups.size) historyListLayout.post { renderBatch() } else loadedOnce = true
        }
        renderBatch()
    }

    /** Kaydın türleri: kaydedilen dosyaların MediaStore yolundan (video/foto/müzik); hatalıysa "failed". */
    private fun recordTypes(h: JSONObject): Set<String> {
        val out = HashSet<String>()
        if (DownloadService.isFailureStatus(h.optString("status", ""))) out.add(TYPE_FAILED)
        val files = h.optJSONArray("files") ?: return out
        for (i in 0 until files.length()) {
            val u = files.optString(i, "")
            when {
                u.contains("/audio/") -> out.add(TYPE_MUSIC)
                u.contains("/video/") -> out.add(TYPE_VIDEO)
                u.contains("/images/") -> out.add(TYPE_PHOTO)
            }
        }
        return out
    }

    private fun typeLabel(k: String) = when (k) {
        TYPE_VIDEO -> "Video"
        TYPE_PHOTO -> "Fotoğraf"
        TYPE_MUSIC -> "Müzik"
        else -> "Başarısız"
    }

    private fun filterSummary(): String {
        val parts = typeFilter.map { typeLabel(it) } + platformFilter
        return when {
            parts.isEmpty() -> "Tümü"
            parts.size <= 2 -> parts.joinToString(" · ")
            else -> "${parts.size} seçili"
        }
    }

    /** Arama kutusunun altında tek satır: "Filtre  Müzik · YouTube  ›". Dokununca seçim sayfası açılır. */
    private fun buildFilterRow(): View {
        // Geçmişte olmayan platform seçili kalmasın
        val platforms = hist.map { Store.getPlatformName(it.optString("url", "")) }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        platformFilter.retainAll(platforms.toSet())
        val row = Ui.listRow(this, "Filtre", value = filterSummary(), chevron = true, onClick = {
            showFilterSheet(platforms)
        })
        return Ui.iosGroupedCard(this, listOf(row))
    }

    /** Alttan açılan filtre sayfası: Tür ve Platform, onay işaretli çoklu seçim listeleri; seçim anında uygulanır. */
    private fun showFilterSheet(platforms: List<String>) {
        val c: Context = this
        fun d(v: Int) = Ui.dp(c, v)
        val typeOptions: List<Pair<String?, String>> = listOf(
            null to "Tümü",
            TYPE_VIDEO to "Video",
            TYPE_PHOTO to "Fotoğraf",
            TYPE_MUSIC to "Müzik",
            TYPE_FAILED to "Başarısız"
        )
        val platformOptions: List<Pair<String?, String>> =
            listOf<Pair<String?, String>>(null to "Tümü") + platforms.map { it to it }

        val dialog = Ui.sheet(c, "Filtre") { body, dismiss ->
            fun optionSection(
                header: String,
                options: List<Pair<String?, String>>,
                selected: MutableSet<String>
            ) {
                val holder = FrameLayout(c)
                fun render() {
                    holder.removeAllViews()
                    val rows = options.map { (key, label) ->
                        // "Tümü" (key = null): hiçbiri seçili değilse işaretli; dokununca seçimi temizler
                        val isOn = if (key == null) selected.isEmpty() else key in selected
                        Ui.checkRow(c, label, isOn) {
                            when {
                                key == null -> selected.clear()
                                key in selected -> selected.remove(key)
                                else -> selected.add(key)
                            }
                            render()
                            reloadHistory()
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
            optionSection("Tür", typeOptions, typeFilter)
            if (platforms.size >= 2) {
                optionSection("Platform", platformOptions, platformFilter)
            }
            body.addView(
                Ui.button(c, "Bitti", Ui.Kind.FILLED) { dismiss() },
                Ui.lp(Ui.MATCH, Ui.WRAP, t = d(4))
            )
        }
        dialog.show()
    }

    /** Seçili kayıtların linklerini yeniden sıraya alır. */
    private fun retrySelected() {
        val urls = hist.filter { selectedIds.contains(it.optLong("id", -1L)) }
            .map { it.optString("url", "") }
            .filter { it.isNotEmpty() }
            .distinct()
        if (urls.isEmpty()) return
        retryUrls(urls)
        exitSelection()
    }

    private fun retryUrls(urls: List<String>) {
        urls.forEach { u ->
            val i = Intent(this, DownloadService::class.java).apply {
                putExtra(DownloadService.EXTRA_URL, u)
            }
            startForegroundService(i)
        }
        Ui.toast(this, "${urls.size} indirme sıraya alındı")
        reloadHistory()
    }

    /**
     * Başarısız/yarıda kalmış olup henüz çözülmemiş linkler. Aynı link sonradan başarıyla inmişse
     * ya da şu an sırada/indiriliyorsa sayılmaz; böylece karta iki kez basınca kopya indirme oluşmaz.
     */
    private fun retryableFailedUrls(): List<String> {
        val all = Store.history(this)
        val handled = HashSet<String>()
        all.forEach { h ->
            if (!DownloadService.isFailureStatus(h.optString("status", ""))) handled.add(h.optString("url", ""))
        }
        return all.filter { DownloadService.isRetryableStatus(it.optString("status", "")) }
            .map { it.optString("url", "") }
            .filter { it.isNotEmpty() && it !in handled }
            .distinct()
    }

    /**
     * Kaydedilen dosyaların küçük resimlerini 3'lü ızgara halinde döndürür; birine dokununca o dosya açılır.
     * İndirme detayı kartına gömülü olarak kullanılır (artık ayrı bir "Dosyaları Aç" sayfası açmaz).
     */
    private fun buildFileGrid(files: List<String>, cardW: Int, maxHeightRatio: Float = 0.42f): Pair<View, Int> {
        val c = this
        fun d(v: Int) = Ui.dp(c, v)
        val gap = d(8)
        val cols = 3
        val thumb = (cardW - gap * (cols - 1)) / cols

        // Eski kayıtlarda sıra dosya sistemine bağlıydı: tüm adlar okunabiliyorsa gönderi sırasına göre diz
        val names = files.map { uriStr ->
            try {
                contentResolver.query(Uri.parse(uriStr), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                    if (cur.moveToFirst()) cur.getString(0) else null
                }
            } catch (_: Exception) {
                null
            }
        }
        val ordered = if (names.all { it != null }) {
            files.indices.sortedWith { x, y -> Store.naturalCompare(names[x]!!, names[y]!!) }.map { files[it] }
        } else {
            files
        }

        val grid = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        var rowLayout: LinearLayout? = null
        ordered.forEachIndexed { index, uriStr ->
            if (index % cols == 0) {
                val r = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
                rowLayout = r
                grid.addView(r, Ui.lp(Ui.MATCH, Ui.WRAP, t = if (index == 0) 0 else gap))
            }
            val uri = Uri.parse(uriStr)
            // Silinmiş dosya: yerinde gri bir "Silinmiş" karosu (dokunulamaz)
            if (!fileExists(uriStr)) {
                val gone = FrameLayout(c).apply {
                    background = Ui.shape(Ui.fill(c), d(14).toFloat())
                    addView(
                        Ui.text(c, "Silinmiş", 13f, Ui.mutedClr(c), semi = true).apply {
                            gravity = android.view.Gravity.CENTER
                        },
                        FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                    )
                }
                rowLayout?.addView(gone, Ui.lp(thumb, thumb, l = if (index % cols == 0) 0 else gap))
                return@forEachIndexed
            }
            val cell = FrameLayout(c).apply {
                background = Ui.ripple(Ui.shape(Ui.fill(c), d(14).toFloat()), d(14).toFloat())
                clipToOutline = true
                setOnClickListener { openSavedFile(uriStr, it) }
            }
            val iv = android.widget.ImageView(c).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            }
            cell.addView(iv, FrameLayout.LayoutParams(thumb, thumb))
            val mime = try { contentResolver.getType(uri) ?: "" } catch (_: Exception) { "" }
            if (mime.startsWith("video")) {
                val badge = Ui.text(c, "▶", 13f, android.graphics.Color.WHITE).apply {
                    gravity = android.view.Gravity.CENTER
                    background = Ui.shape(0x99000000.toInt(), d(999).toFloat())
                }
                cell.addView(
                    badge,
                    FrameLayout.LayoutParams(d(26), d(26), android.view.Gravity.BOTTOM or android.view.Gravity.START).apply {
                        setMargins(d(6), 0, 0, d(6))
                    }
                )
            }
            Thread {
                try {
                    val bmp = contentResolver.loadThumbnail(uri, Size(thumb, thumb), null)
                    runOnUiThread { iv.setImageBitmap(bmp) }
                } catch (_: Exception) {
                }
            }.start()
            rowLayout?.addView(cell, Ui.lp(thumb, thumb, l = if (index % cols == 0) 0 else gap))
        }
        val scroll = ScrollView(c).apply {
            isVerticalScrollBarEnabled = false
            addView(grid, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        // 3 satıra (3x3) kadar kart büyür; sonrasında yükseklik sabit kalır ve içerik kaydırılır
        val rows = (ordered.size + cols - 1) / cols
        val h = if (rows > 3) thumb * 3 + gap * 2 else Ui.WRAP
        return scroll to h
    }

    /** Dosya hâlâ galeride duruyor mu? (Silinmişse okuma hata verir.) */
    private fun fileExists(uriStr: String): Boolean {
        return try {
            contentResolver.openInputStream(Uri.parse(uriStr))?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    /** Kaydedilen dosyayı uygun uygulamada açar. */
    private fun openSavedFile(uriStr: String, source: View? = null) {
        try {
            val uri = Uri.parse(uriStr)
            contentResolver.openInputStream(uri)?.close()
            val mime = contentResolver.getType(uri) ?: "*/*"
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            // Sağdan kayma yerine: küçük resimden büyüyerek (iOS gibi), kaynak yoksa yumuşak solma
            val options = if (source != null && source.width > 0) {
                ActivityOptions.makeScaleUpAnimation(source, 0, 0, source.width, source.height)
            } else {
                ActivityOptions.makeCustomAnimation(this, android.R.anim.fade_in, android.R.anim.fade_out)
            }
            startActivity(i, options.toBundle())
        } catch (_: java.io.FileNotFoundException) {
            Ui.toast(this, "Dosya silinmiş")
        } catch (_: Exception) {
            Ui.toast(this, "Dosya açılamadı")
        }
    }

    /** Log metninden kullanıcıya anlamlı, kısa bir olası neden çıkarır. */
    private fun diagnose(status: String, log: String): String? {
        val l = log.lowercase()
        fun has(vararg k: String) = k.any { l.contains(it) }
        return when {
            has("empty media response", "redirect to login", "accounts/login", "login required", "log in to") ->
                "Instagram bu istemciye medya vermedi (giriş duvarı). Genelde bağlı olduğun ağın IP'si kısıtlandığında olur. Wi-Fi ↔ mobil veri değiştirip birkaç dakika sonra tekrar dene."
            has("sign in to confirm") ->
                "YouTube bot doğrulaması istiyor. Ağı değiştirip tekrar dene."
            has("error 429", "too many requests") ->
                "Çok fazla istek: site geçici olarak sınırladı. Biraz bekle, ağı değiştir."
            has("403 forbidden", "http error 403", "error 403", "unexpected response from webpage") ->
                "Site isteği normal şekilde yanıtlamadı (403 / beklenmeyen yanıt). Genelde sitenin bot koruması ya da ağ IP'si yüzünden olur. Ağ değiştirince de aynıysa, site bu istemciyi engelliyor demektir."
            has("unable to resolve host", "network is unreachable", "timed out", "connection reset", "name or service not known", "failed to resolve") ->
                "Ağ/bağlantı hatası. İnternet bağlantını kontrol et."
            has("private video", "this video is private", "video unavailable", "has been removed", "not available in your country") ->
                "İçerik özel, silinmiş ya da bölgende kullanılamıyor."
            has("unsupported url") ->
                "Bu link desteklenmiyor."
            has("requested format is not available") ->
                "İstenen kalite/format yok. Kaliteyi değiştirip dene."
            has("kullanıcı tarafından iptal") ->
                "İndirmeyi sen iptal ettin."
            status.contains("Yarıda kaldı") || status.contains("Başarısız") ->
                "İndirme başarısız oldu. Sebep için aşağıdaki logdaki hata satırına bak."
            else -> null
        }
    }

    /** Paylaşılabilir tam rapor metni. */
    private fun buildReport(h: JSONObject): String {
        val url = h.optString("url")
        val status = h.optString("status")
        val log = h.optString("log")
        val ts = h.optLong("timestamp", h.optLong("id", 0L))
        val dateStr = if (ts > 0L) {
            SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale("tr", "TR")).format(Date(ts))
        } else "-"
        val appVer = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        } catch (_: Throwable) { "?" }
        val sb = StringBuilder()
        sb.append("indir - İndirme Raporu\n")
        sb.append("Uygulama: ").append(appVer).append('\n')
        sb.append("Cihaz: ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
            .append(" (Android ").append(android.os.Build.VERSION.RELEASE)
            .append(", API ").append(android.os.Build.VERSION.SDK_INT).append(")\n")
        sb.append("Platform: ").append(Store.getPlatformName(url)).append('\n')
        sb.append("Tarih: ").append(dateStr).append('\n')
        sb.append("Durum: ").append(status).append('\n')
        diagnose(status, log)?.let { sb.append("Olası neden: ").append(it).append('\n') }
        sb.append("URL: ").append(url).append("\n\n")
        sb.append("---------- LOG ----------\n")
        sb.append(log.ifBlank { "(log boş)" })
        return sb.toString()
    }


    /** Tek bir geçmiş kaydını onay alarak siler. */
    private fun confirmDelete(h: JSONObject, afterDelete: () -> Unit) {
        val id = h.optLong("id", -1L)
        Ui.alert(
            this,
            "Kaydı Sil",
            "Bu indirme kaydı geçmişten silinecek. Galerideki dosyaya dokunulmaz.",
            confirmText = "Sil",
            destructive = true,
            cancelText = "Vazgeç"
        ) {
            Store.deleteHistoryItem(this, id)
            reloadHistory()
            afterDelete()
        }.show()
    }

    private fun showItem(h: JSONObject) {
        val url = h.getString("url")
        val context = this
        fun d(v: Int) = Ui.dp(context, v)

        val status = h.optString("status", "")
        val isSuccess = Regex("""^(✓ )?\d+ dosya( kaydedildi)?$""").matches(status.trim())
        val badge = if (isSuccess) {
            Ui.pill(context, "İndirildi", Ui.ok(context), Ui.okBg(context))
        } else {
            Ui.pill(context, "İndirilemedi", Ui.err(context), Ui.errBg(context))
        }

        val files = mutableListOf<String>()
        h.optJSONArray("files")?.let { arr ->
            for (i in 0 until arr.length()) files.add(arr.getString(i))
        }

        val dialog = Ui.sheet(context, "İndirme Detayı", badge) { body, dismiss ->
            val logStr = h.optString("log", "")

            // Olası neden (yalnızca hata durumunda)
            val diag = if (isSuccess) null else diagnose(status, logStr)
            if (diag != null) {
                val diagTv = Ui.text(context, "Olası neden: " + diag, 14f, Ui.err(context)).apply {
                    setPadding(d(14), d(12), d(14), d(12))
                    background = Ui.shape(Ui.errBg(context), d(18).toFloat())
                }
                body.addView(diagTv, Ui.lp(Ui.MATCH, Ui.WRAP, b = d(12)))
            }

            // Rapor metni (URL + log); hem ayrı log sayfasında hem Kopyala/Paylaş/TXT'de kullanılır
            val ts = h.optLong("timestamp", h.optLong("id", 0L))
            val dateStr = if (ts > 0L) {
                SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale("tr", "TR")).format(Date(ts))
            } else "-"
            val codeText = "Tarih: " + dateStr + "\n" +
                "Platform: " + Store.getPlatformName(url) + "\n" +
                "Durum: " + status + "\n" +
                "URL: " + url + "\n\n" + logStr

            fun smallButton(label: String, onClick: () -> Unit) =
                Ui.button(context, label, Ui.Kind.OUTLINE, 44, onClick).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setPadding(d(8), 0, d(8), 0)
                }

            /** Her çağrıda YENİ butonlar üretir: aynı View iki kez eklenirse uygulama çöker. */
            fun buildReportRow(): LinearLayout {
            val copyBtn = smallButton("Kopyala") {
                val cm = getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("indir rapor", buildReport(h)))
                // Android 13+ kopyalamada kendi bildirimini gösterir; çift görünmesin diye bizimki sadece eski sürümlerde
                if (android.os.Build.VERSION.SDK_INT < 33) Ui.toast(context, "Rapor kopyalandı")
            }
            val shareBtn = smallButton("Paylaş") {
                try {
                    val dir = java.io.File(cacheDir, "reports").apply { mkdirs() }
                    dir.listFiles()?.forEach { it.delete() }
                    val file = java.io.File(
                        dir,
                        "indir_rapor_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".txt"
                    )
                    file.writeText(buildReport(h), Charsets.UTF_8)
                    val uri = androidx.core.content.FileProvider.getUriForFile(context, "$packageName.fileprovider", file)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, "indir raporu")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        clipData = ClipData.newRawUri("indir rapor", uri)
                    }
                    val chooser = Intent.createChooser(send, "Raporu paylaş").apply {
                        putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, ShareActivity::class.java)))
                    }
                    startActivity(chooser)
                } catch (e: Exception) {
                    Ui.toast(context, "Paylaşılamadı: ${e.message}", long = true)
                }
            }
            val txtBtn = smallButton("TXT") {
                pendingExportText = buildReport(h)
                try {
                    exportLauncher.launch("indir_rapor_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".txt")
                } catch (_: Exception) {
                    Ui.toast(context, "Dosya seçici açılamadı")
                }
            }
            return LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(copyBtn, Ui.lp(0, Ui.WRAP, 1f, r = d(4)))
                addView(shareBtn, Ui.lp(0, Ui.WRAP, 1f, l = d(4), r = d(4)))
                addView(txtBtn, Ui.lp(0, Ui.WRAP, 1f, l = d(4)))
            }
            }

            /** Log metnini + Kopyala/Paylaş/TXT'yi ayrı bir sayfada gösterir ("Logu Aç"). */
            fun openLogSheet() {
                val logDialog = Ui.sheet(context, "İndirme Ayrıntıları") { logBody, _ ->
                    val codeTv = Ui.text(context, codeText, 13f, Ui.textClr(context)).apply {
                        typeface = Typeface.MONOSPACE
                        letterSpacing = 0f
                        setTextIsSelectable(true)
                        setPadding(d(14), d(14), d(14), d(14))
                    }
                    val codeScroll = ScrollView(context).apply {
                        background = Ui.shape(Ui.fill(context), d(18).toFloat())
                        addView(codeTv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
                    }
                    val boxHeight = (resources.displayMetrics.heightPixels * 0.5).toInt()
                    logBody.addView(codeScroll, Ui.lp(Ui.MATCH, boxHeight, b = d(12)))
                    logBody.addView(buildReportRow(), Ui.lp(Ui.MATCH, Ui.WRAP))
                }
                logDialog.show()
            }

            if (files.isNotEmpty()) {
                // Dosya varsa: log kutusunun yerinde doğrudan önizleme ızgarası gösterilir.
                // Log, Kopyala/Paylaş/TXT ile birlikte "Logu Aç" arkasına taşındı.
                val cardW = minOf((resources.displayMetrics.widthPixels * 0.92f).toInt(), d(440)) - d(40)
                val holder = FrameLayout(context)
                // Izgarayı (yeniden) kurar; galeriden dönünce silinen dosyalar "Silinmiş" görünsün diye de çağrılır
                fun fillGrid() {
                    val oldY = (holder.getChildAt(0) as? ScrollView)?.scrollY ?: 0
                    holder.removeAllViews()
                    val (grid, gridH) = buildFileGrid(files, cardW)
                    holder.addView(grid, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, gridH))
                    if (oldY > 0) grid.post { grid.scrollY = oldY }
                }
                fillGrid()
                body.addView(holder, Ui.lp(Ui.MATCH, Ui.WRAP, b = d(12)))
                refreshDetailGrid = { fillGrid() }
            } else {
                // Dosya yoksa (başarısız indirme): gösterilecek önizleme olmadığı için log direkt görünür.
                val codeTv = Ui.text(context, codeText, 13f, Ui.textClr(context)).apply {
                    typeface = Typeface.MONOSPACE
                    letterSpacing = 0f
                    setTextIsSelectable(true)
                    setPadding(d(14), d(14), d(14), d(14))
                }
                val codeScroll = ScrollView(context).apply {
                    background = Ui.shape(Ui.fill(context), d(18).toFloat())
                    addView(codeTv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
                }
                val boxHeight = (resources.displayMetrics.heightPixels * 0.26).toInt()
                body.addView(codeScroll, Ui.lp(Ui.MATCH, boxHeight, b = d(12)))
                body.addView(buildReportRow(), Ui.lp(Ui.MATCH, Ui.WRAP, b = d(12)))
            }

            // Belirgin eylem: tam genişlik kapsül. Kapatmak için sağ üstteki ✕ ya da aşağı kaydırma.
            val retryBtn = Ui.button(context, "Tekrar İndir", if (files.isEmpty()) Ui.Kind.FILLED else Ui.Kind.TONAL) {
                val intent = Intent(context, DownloadService::class.java).apply {
                    putExtra(DownloadService.EXTRA_URL, url)
                }
                context.startForegroundService(intent)
                Ui.toast(context, "İndirme sıraya alındı")
                dismiss()
            }
            if (files.isNotEmpty()) {
                // Dosya varsa "Tekrar İndir" (sol) ve "Logu Aç" (sağ) yan yana
                val logBtn = Ui.button(context, "Ayrıntılar", Ui.Kind.FILLED) {
                    openLogSheet()
                }
                val pair = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(retryBtn, Ui.lp(0, Ui.WRAP, 1f, r = d(4)))
                    addView(logBtn, Ui.lp(0, Ui.WRAP, 1f, l = d(4)))
                }
                body.addView(pair, Ui.lp(Ui.MATCH, Ui.WRAP))
            } else {
                body.addView(retryBtn, Ui.lp(Ui.MATCH, Ui.WRAP))
            }

            val deleteBtn = Ui.button(context, "Bu Kaydı Sil", Ui.Kind.DANGER) {
                confirmDelete(h) { dismiss() }
            }
            body.addView(deleteBtn, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(12)))

            // Geçmiş satırlarındaki gibi zaman bilgisi, başlığın hemen altında ("Bugün 14:32", "Dün 21:05", "28 Eki, 22:12")
            val whenStr = Store.formatTimestamp(ts)
            val top = body.getChildAt(0) as? LinearLayout
            if (whenStr.isNotEmpty() && top != null) {
                (top.getChildAt(0).layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = 0
                val whenTv = Ui.text(context, whenStr, 14f, Ui.mutedClr(context))
                top.addView(whenTv, Ui.lp(Ui.MATCH, Ui.WRAP, b = d(14)))
            }
        }
        dialog.setOnDismissListener { refreshDetailGrid = null }
        dialog.show()
    }
}
