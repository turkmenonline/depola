package com.example.gdl

import android.Manifest
import android.app.Dialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.TextViewCompat
import com.yausername.ffmpeg.FFmpeg

class MainActivity : AppCompatActivity() {
    private lateinit var input: EditText
    private var rootFrame: FrameLayout? = null
    private lateinit var goButton: Button
    private lateinit var pageView: View
    private lateinit var clipboardCard: LinearLayout
    private lateinit var clipboardLink: TextView
    private var clipUrl: String? = null
    private var dismissedClip: String? = null
    private lateinit var activeDownloadsContainer: LinearLayout
    private val currentIndex = 0
    // Bu ekranda seçilen kalite yalnızca bir sonraki indirme için geçerli;
    // Ayarlar'daki varsayılanı kalıcı olarak değiştirmez.
    private var selectedQuality: String = Store.QUALITY_BEST
    private var selectedSubtitle: String = Store.SUBTITLE_OFF
    private var selectedCover: Boolean = false

    private var activeDetailDialog: Dialog? = null
    private var activeDetailId: Long = -1L
    private val dialogUpdateHandler = Handler(Looper.getMainLooper())
    private val dialogUpdateRunnable = object : Runnable {
        override fun run() {
            if (activeDetailDialog != null && activeDetailId != -1L) {
                updateOpenDetailDialog()
                dialogUpdateHandler.postDelayed(this, 1000)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            Store.applyTheme(this)
        } catch (_: Throwable) {}
        super.onCreate(savedInstanceState)
        try {
            FFmpeg.getInstance().init(applicationContext)
            Log.d("FFMPEG", "FFmpeg başarıyla başlatıldı.")
        } catch (e: Exception) {
            Log.e("FFMPEG", "FFmpeg başlatma hatası", e)
        }
        Store.cleanupPendingDownloads(this)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        fun d(v: Int) = Ui.dp(this, v)

        // Sayfa iskeleti: büyük başlık + kaydırınca küçülen başlık + yüzen tab bar
        val screen = Ui.screen(this, "Depola", currentIndex, R.drawable.ic_notif_downloading) { index ->
            navigateToTab(index, 0)
        }

        // Link alanı (kapsül)
        input = Ui.field(this, "Gönderi linkini yapıştırın").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_link, 0, 0, 0)
            compoundDrawablePadding = d(10)
            TextViewCompat.setCompoundDrawableTintList(this, ColorStateList.valueOf(Ui.hintClr(this@MainActivity)))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO) {
                    start(text.toString())
                    true
                } else false
            }
        }

        // Kalite: satırın sağında mavi değer + yukarı/aşağı ok; dokununca bağlam menüsü açılır.
        // Burada seçmek yalnızca bir sonraki indirmeyi etkiler, Ayarlar'ı değiştirmez.
        selectedQuality = Store.videoQuality(this)
        val qualityValue = Ui.text(this, Store.qualityLabel(selectedQuality), 17f, Ui.primary(this))
        val qualityTrailing = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(qualityValue, Ui.lp(Ui.WRAP, Ui.WRAP))
            addView(
                Ui.icon(this@MainActivity, R.drawable.ic_chevron_up_down, 14, Ui.primary(this@MainActivity)),
                Ui.lp(d(14), d(14), l = d(4))
            )
        }
        val qualityRow = Ui.listRow(this, "Kalite", trailing = qualityTrailing, onClick = {
            Ui.showMenu(this, qualityTrailing, Store.QUALITY_OPTIONS, selectedQuality) { v ->
                selectedQuality = v
                qualityValue.text = Store.qualityLabel(v)
            }
        })

        // Altyazı ve kapak: anahtarlı satırlar, yalnızca bir sonraki indirme için.
        // Altyazı açılınca dil seçenekleri satırın altında görünür, kapalıyken gizlenir.
        val subLangOptions = Store.SUBTITLE_OPTIONS.filter { it.second != Store.SUBTITLE_OFF }
        selectedSubtitle = Store.subtitleLang(this)
        selectedCover = Store.saveCover(this)
        var lastSubLang = if (selectedSubtitle != Store.SUBTITLE_OFF) selectedSubtitle else Store.SUBTITLE_TR

        val subtitleChipsHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun updateSubtitleChips() {
            subtitleChipsHolder.removeAllViews()
            if (selectedSubtitle == Store.SUBTITLE_OFF) {
                subtitleChipsHolder.visibility = View.GONE
                return
            }
            subtitleChipsHolder.visibility = View.VISIBLE
            val chips = Ui.qualityChips(this, subLangOptions, selectedSubtitle) { v ->
                selectedSubtitle = v
                lastSubLang = v
                updateSubtitleChips()
            }
            chips.setPadding(d(16), d(10), d(16), d(12))
            subtitleChipsHolder.addView(Ui.separator(this))
            subtitleChipsHolder.addView(chips, Ui.lp(Ui.MATCH, Ui.WRAP))
        }
        updateSubtitleChips()
        val subtitleRow = Ui.switchRow(this, "Altyazı", selectedSubtitle != Store.SUBTITLE_OFF) { on ->
            selectedSubtitle = if (on) lastSubLang else Store.SUBTITLE_OFF
            updateSubtitleChips()
        }
        val subtitleBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(subtitleRow, Ui.lp(Ui.MATCH, Ui.WRAP))
            addView(subtitleChipsHolder, Ui.lp(Ui.MATCH, Ui.WRAP))
        }
        val coverRow = Ui.switchRow(this, "Kapak fotoğrafını da indir", selectedCover) { on -> selectedCover = on }

        val optionsCard = Ui.iosGroupedCard(this, listOf(qualityRow, subtitleBlock, coverRow))

        val paste = Ui.button(this, "Yapıştır", Ui.Kind.TONAL) { pasteFromClipboard() }
        goButton = Ui.button(this, "İndir", Ui.Kind.FILLED) { start(input.text.toString()) }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(paste, Ui.lp(0, Ui.WRAP, 1f, r = d(6)))
            addView(goButton, Ui.lp(0, Ui.WRAP, 1f, l = d(6)))
        }

        activeDownloadsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        // Panodaki link önerisi (iOS "Yapıştır" kartı gibi): Yapıştır / İndir / kapat
        clipboardLink = Ui.text(this, "", 15f, Ui.textClr(this)).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        val clipDismiss = Ui.iconButton(this, R.drawable.ic_xmark, "Kapat") {
            dismissedClip = clipUrl
            clipboardCard.visibility = View.GONE
        }
        val clipHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(Ui.text(this@MainActivity, "Panoda link var", 13f, Ui.mutedClr(this@MainActivity), semi = true), Ui.lp(0, Ui.WRAP, 1f))
            addView(clipDismiss, Ui.lp(d(32), d(32)))
        }
        val clipPaste = Ui.button(this, "Yapıştır", Ui.Kind.TONAL, 40) {
            val u = clipUrl
            if (u != null) {
                input.setText(u)
                input.setSelection(input.text.length)
                dismissedClip = u
            }
            clipboardCard.visibility = View.GONE
        }
        val clipGo = Ui.button(this, "İndir", Ui.Kind.FILLED, 40) {
            val u = clipUrl
            dismissedClip = u
            clipboardCard.visibility = View.GONE
            if (u != null) start(u)
        }
        val clipButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(clipPaste, Ui.lp(0, Ui.WRAP, 1f, r = d(6)))
            addView(clipGo, Ui.lp(0, Ui.WRAP, 1f, l = d(6)))
        }
        clipboardCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(d(16), d(10), d(10), d(14))
            background = Ui.shape(Ui.cardBg(this@MainActivity), d(26).toFloat())
            addView(clipHeader, Ui.lp(Ui.MATCH, Ui.WRAP))
            addView(clipboardLink, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(2), r = d(6)))
            addView(clipButtons, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(12), r = d(6)))
        }

        screen.content.apply {
            addView(clipboardCard, Ui.lp(Ui.MATCH, Ui.WRAP, b = d(12)))
            addView(input, Ui.lp(Ui.MATCH, Ui.WRAP))
            addView(optionsCard, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(20)))
            addView(buttons, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(20)))
            addView(activeDownloadsContainer, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(28)))
        }

        val root = screen.root.apply {
            // Link kutusundan odağı alıp buraya verebilmek için (klavye kendiliğinden açılmasın)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        pageView = screen.page
        rootFrame = root
        setContentView(root)
        Ui.setupEdgeToEdge(this, root)
        // Soğuk açılışta (launcher'dan ilk açılış) Depola açılış animasyonu
        if (SplashOverlay.shouldPlay(this, savedInstanceState)) SplashOverlay.play(this)
        handleIntent(intent)
        handlePageAnimation(intent)
        checkAutoUpdateSilently()
    }

    /**
     * Ayarlar'daki periyot (günlük/haftalık/aylık) dolmuşsa yt-dlp'yi sessizce
     * günceller — kullanıcı hiç Ayarlar ekranına girmese bile, uygulamayı her
     * açtığında bu kontrol çalışır. Böylece YouTube gibi sık değişen
     * sitelerde "bir anda çalışmaz oldu" durumu en aza iner. Görünür bir arayüz
     * değişikliği yapmaz; hata olursa sessizce geçilir, bir sonraki açılışta
     * tekrar denenir. Gerçek güncelleme mantığı (dl.py:update_yt_dlp) zaten
     * Ayarlar ekranında kullanılan ile aynıdır.
     */
    private fun checkAutoUpdateSilently() {
        if (!Store.shouldAutoUpdate(this)) return
        val updatesDir = java.io.File(filesDir, "python_updates")
        Thread {
            try {
                if (!com.chaquo.python.Python.isStarted()) {
                    com.chaquo.python.Python.start(com.chaquo.python.android.AndroidPlatform(this))
                }
                val py = com.chaquo.python.Python.getInstance()
                val dlModule = py.getModule("dl")
                val channel = Store.updateChannel(this)
                dlModule.callAttr("update_yt_dlp", updatesDir.absolutePath, channel)
                Store.setLastUpdateCheck(this, System.currentTimeMillis())
            } catch (_: Exception) {
                // Sessizce geç: internet yoktur ya da sunucu yanıt vermemiştir,
                // bir sonraki uygulama açılışında zaten tekrar denenecek.
            }
        }.start()
    }

    fun refreshLiveDownloadBox() {
        updateActiveBox()
        if (activeDetailDialog != null && activeDetailId != -1L) {
            if (!DownloadService.activeDownloads.containsKey(activeDetailId)) {
                activeDetailDialog?.dismiss()
            } else {
                updateOpenDetailDialog()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) checkClipboard()
    }

    /** Panoda bir link varsa (ve henüz kapatılmadıysa) öneri kartını gösterir. */
    private fun checkClipboard() {
        try {
            // Öneri kartı kapalıysa bile "panodaki müzik linkini otomatik indir" açıksa panoya bakılır
            if (!Store.clipSuggest(this) && !Store.musicClipAuto(this)) {
                clipboardCard.visibility = View.GONE
                return
            }
            val cm = getSystemService(ClipboardManager::class.java)
            val t = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(this)?.toString()
            val url = if (t == null) null else Regex("https?://\\S+").find(t)?.value
            val alreadyActive = url != null && DownloadService.activeDownloads.values.any {
                DownloadService.normalizeUrl(it.url) == DownloadService.normalizeUrl(url)
            }
            // Müzik linki + "panodaki müzik linkini otomatik indir" açıksa sormadan indir (her link bir kez)
            if (url != null && Store.isMusicLink(url) && Store.musicClipAuto(this) && !alreadyActive &&
                url != dismissedClip && url != Store.lastAutoClip(this)
            ) {
                Store.setLastAutoClip(this, url)
                dismissedClip = url
                clipUrl = null
                clipboardCard.visibility = View.GONE
                startDownload(url, fromClip = true)
                return
            }
            if (!Store.clipSuggest(this) || url == null || url == dismissedClip || alreadyActive || input.text.toString().contains(url)) {
                clipUrl = null
                clipboardCard.visibility = View.GONE
                return
            }
            clipUrl = url
            clipboardLink.text = url
            clipboardCard.visibility = View.VISIBLE
        } catch (_: Throwable) {
        }
    }

    override fun onPause() {
        // Başka ekrana (Ayarlar, Geçmiş...) giderken link kutusundan odağı al ve klavyeyi kapat;
        // yoksa geri dönünce Android klavyeyi kendiliğinden tekrar açıyor.
        releaseInputFocus()
        super.onPause()
    }

    // Link kutusunun dışına dokunulunca odağı bırak ve klavyeyi kapat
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
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.hideSoftInputFromWindow(input.windowToken, 0)
            input.clearFocus()
            rootFrame?.requestFocus()
        } catch (_: Throwable) {
        }
    }

    override fun onResume() {
        super.onResume()
        // 1. Ekrana dönüldüğü an kartı güncel duruma eşitle
        refreshLiveDownloadBox()
        // 2. Uygulama açılınca biten indirmelerin sonuç bildirimlerini temizle;
        // yoksa uygulama simgesindeki sayı rozeti her indirmede artıp hiç gitmiyor.
        clearResultNotifications()
    }

    private fun clearResultNotifications() = DownloadService.clearResultNotifications(this)

    private val globalStateListener: () -> Unit = {
        runOnUiThread {
            refreshLiveDownloadBox()
        }
    }

    override fun onStart() {
        super.onStart()
        DownloadService.addStateListener(globalStateListener)
        refreshLiveDownloadBox()
    }

    override fun onStop() {
        DownloadService.removeStateListener(globalStateListener)
        activeDetailDialog?.dismiss()
        activeDetailDialog = null
        activeDetailId = -1L
        dialogUpdateHandler.removeCallbacks(dialogUpdateRunnable)
        super.onStop()
    }

    private fun updateActiveBox() {
        activeDownloadsContainer.removeAllViews()
        val downloads = DownloadService.activeDownloads.values.toList()
        if (downloads.isEmpty()) {
            activeDownloadsContainer.visibility = View.GONE
        } else {
            activeDownloadsContainer.visibility = View.VISIBLE
            val hasRunning = downloads.any { it.detail != "Sırada" }
            val headerTitle = if (hasRunning) "Şu anda indiriliyor" else "Sıradaki indirmeler"
            activeDownloadsContainer.addView(
                Ui.sectionHeader(this, headerTitle),
                Ui.lp(Ui.MATCH, Ui.WRAP, b = Ui.dp(this, 6))
            )
            val rows = downloads.map { createActiveDownloadRow(it) }
            activeDownloadsContainer.addView(Ui.iosGroupedCard(this, rows), Ui.lp(Ui.MATCH, Ui.WRAP))
        }
    }

    private fun createActiveDownloadRow(st: DownloadService.DownloadState): View {
        val c = this
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 14))
            background = Ui.ripple(Ui.shape(Color.TRANSPARENT, 0f), 0f)
            setOnClickListener {
                showActiveDetailDialog(st.id)
            }
        }

        val topRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val platformTv = Ui.text(c, st.platform, 17f, Ui.textClr(c)).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }

        val detailTv = Ui.text(c, st.detail, 15f, Ui.mutedClr(c)).apply {
            gravity = Gravity.END
            isSingleLine = true
        }

        topRow.addView(platformTv, Ui.lp(0, Ui.WRAP, 1f))
        topRow.addView(detailTv, Ui.lp(Ui.WRAP, Ui.WRAP, l = Ui.dp(c, 8)))
        topRow.addView(Ui.chevronIcon(c), Ui.lp(Ui.dp(c, 13), Ui.dp(c, 13), l = Ui.dp(c, 8)))

        val isQueued = (st.detail == "Sırada")
        val statusRow = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dotColor = if (isQueued) Ui.mutedClr(c) else Ui.primary(c)
        val dotView = View(c).apply {
            val dotSize = Ui.dp(c, 7)
            background = Ui.shape(dotColor, dotSize.toFloat())
            layoutParams = LinearLayout.LayoutParams(dotSize, dotSize).apply {
                marginEnd = Ui.dp(c, 6)
            }
        }

        val statusText = if (isQueued) "Sırada bekliyor" else "Şu anda indiriliyor"
        val statusTv = Ui.text(c, statusText, 13f, Ui.mutedClr(c)).apply {
            isSingleLine = true
        }

        statusRow.addView(dotView)
        statusRow.addView(statusTv)

        val progressBar = IosProgressBar(c).apply {
            if (isQueued || st.pct < 0) {
                isIndeterminate = true
            } else {
                isIndeterminate = false
                progress = st.pct
            }
        }

        row.addView(topRow, Ui.lp(Ui.MATCH, Ui.WRAP))
        row.addView(statusRow, Ui.lp(Ui.MATCH, Ui.WRAP, t = Ui.dp(c, 4)))
        row.addView(progressBar, Ui.lp(Ui.MATCH, Ui.dp(c, 4), t = Ui.dp(c, 10)))

        return row
    }

    private var openDetailCodeTv: TextView? = null
    private var openDetailProgressBar: IosProgressBar? = null

    private fun showActiveDetailDialog(id: Long) {
        val st = DownloadService.activeDownloads[id] ?: return
        activeDetailId = id
        val context = this

        fun buildDetailText(): String {
            val currSt = DownloadService.activeDownloads[id] ?: st
            val p = currSt.platform
            val u = currSt.url
            val det = currSt.detail
            val startT = currSt.startTime
            val startStr = if (startT > 0L) Ui.fullDate(startT) else "-"
            val elapsed = if (startT > 0L) (System.currentTimeMillis() - startT) / 1000 else 0L
            return "Platform: $p\nURL: $u\nDurum/Hız: $det\nBaşlangıç: $startStr\nGeçen Süre: $elapsed sn"
        }

        val statusText = if (st.detail == "Sırada") "Sırada" else "İndiriliyor"
        val badge = Ui.pill(context, statusText, Ui.primary(context), Ui.primaryBg(context))

        val dialog = Ui.sheet(context, "İndirme Detayı", badge) { body, _ ->
            // Kod kutusu
            val codeTv = Ui.text(context, buildDetailText(), 13f, Ui.textClr(context)).apply {
                typeface = Typeface.MONOSPACE
                letterSpacing = 0f
                setPadding(Ui.dp(context, 14), Ui.dp(context, 14), Ui.dp(context, 14), Ui.dp(context, 14))
            }
            openDetailCodeTv = codeTv

            val codeScroll = ScrollView(context).apply {
                background = Ui.shape(Ui.fill(context), Ui.dp(context, 18).toFloat())
                addView(codeTv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            }
            body.addView(codeScroll, Ui.lp(Ui.MATCH, Ui.dp(context, 180)))

            // İlerleme
            val dialogProgressBar = IosProgressBar(context).apply {
                if (st.detail == "Sırada" || st.pct < 0) {
                    isIndeterminate = true
                } else {
                    isIndeterminate = false
                    progress = st.pct
                }
            }
            openDetailProgressBar = dialogProgressBar
            body.addView(dialogProgressBar, Ui.lp(Ui.MATCH, Ui.dp(context, 4), t = Ui.dp(context, 16), b = Ui.dp(context, 20)))

            // Alt düğme: yıkıcı eylem, tam genişlik kapsül
            val cancelBtn = Ui.button(context, "İndirmeyi İptal Et", Ui.Kind.DANGER) {
                showCancelConfirmationDialog(context, id, activeDetailDialog)
            }
            body.addView(cancelBtn, Ui.lp(Ui.MATCH, Ui.WRAP))
        }

        activeDetailDialog = dialog
        dialog.setOnDismissListener {
            activeDetailDialog = null
            activeDetailId = -1L
            openDetailCodeTv = null
            openDetailProgressBar = null
            dialogUpdateHandler.removeCallbacks(dialogUpdateRunnable)
        }
        dialog.show()

        dialogUpdateHandler.removeCallbacks(dialogUpdateRunnable)
        dialogUpdateHandler.postDelayed(dialogUpdateRunnable, 1000)
    }

    private fun showCancelConfirmationDialog(context: Context, id: Long, parentDialog: Dialog?) {
        Ui.alert(
            context,
            "İndirmeyi İptal Et?",
            "Devam eden indirme durdurulacak ve dosya silinecektir.",
            confirmText = "İptal Et",
            destructive = true,
            cancelText = "Vazgeç"
        ) {
            DownloadService.cancelDownload(id)
            parentDialog?.dismiss()
        }.show()
    }

    private fun updateOpenDetailDialog() {
        if (activeDetailDialog == null || activeDetailId == -1L) return
        val st = DownloadService.activeDownloads[activeDetailId]
        if (st == null) {
            activeDetailDialog?.dismiss()
            return
        }
        openDetailCodeTv?.text = run {
            val p = st.platform
            val u = st.url
            val det = st.detail
            val startT = st.startTime
            val startStr = if (startT > 0L) Ui.fullDate(startT) else "-"
            val elapsed = if (startT > 0L) (System.currentTimeMillis() - startT) / 1000 else 0L
            "Platform: $p\nURL: $u\nDurum/Hız: $det\nBaşlangıç: $startStr\nGeçen Süre: $elapsed sn"
        }
        openDetailProgressBar?.let { pb ->
            if (st.detail == "Sırada" || st.pct < 0) {
                pb.isIndeterminate = true
            } else {
                pb.isIndeterminate = false
                pb.progress = st.pct
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
        handlePageAnimation(intent)
        refreshLiveDownloadBox()
    }

    private fun handleIntent(intent: Intent?) {
        val sharedUrl = intent?.getStringExtra("shared_url")
        if (!sharedUrl.isNullOrBlank()) {
            input.setText(sharedUrl)
            start(sharedUrl)
        }
    }

    private fun handlePageAnimation(intent: Intent?) {
        val fromIndex = intent?.getIntExtra("from_index", -1) ?: -1
        if (fromIndex != -1) {
            val fromRight = fromIndex < currentIndex
            Ui.animatePageIn(pageView, fromRight)
        }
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
            putExtra("from_index", this@MainActivity.currentIndex)
        }
        startActivity(intent)
        overridePendingTransition(0, 0)
    }

    private var touchDownX = 0f
    private var touchDownY = 0f
    private var isHorizontalSwipe = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.action) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = ev.rawX
                touchDownY = ev.rawY
                isHorizontalSwipe = false
                releaseFocusIfTouchOutside(ev)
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
        navigateToTab(1, 0)
    }

    private fun onSwipeRight() {
        // no-op
    }

    private fun pasteFromClipboard() {
        val cm = getSystemService(ClipboardManager::class.java)
        val t = cm?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()
        if (t.isNullOrBlank()) {
            Ui.toast(this, "Panoda metin yok")
        } else {
            input.setText(t.trim())
            input.setSelection(input.text.length)
        }
    }

    @Suppress("PrivateApi")
    private fun start(text: String) {
        // Metinde birden çok link varsa hepsi sıraya alınır
        val urls = Regex("https?://\\S+").findAll(text).map { it.value }.distinct().toList()
        if (urls.isEmpty()) {
            Ui.toast(this, "Geçerli link bulunamadı")
            return
        }
        urls.forEach { startDownload(it) }
        if (urls.size > 1) {
            Ui.toast(this, "${urls.size} link sıraya alındı")
        }
    }

    private fun startDownload(url: String, fromClip: Boolean = false) {
        val blocked = Ui.downloadBlockReason(this, url)
        if (blocked != null) {
            Ui.toast(this, blocked)
            return
        }
        // Kalite elle değiştirilmediyse müzik linki Ayarlar > Müzik'teki biçimle müzik olarak iner
        val quality = if (Store.isMusic(selectedQuality)) selectedQuality
        else if (Store.musicAutoLinks(this) && Store.isMusicLink(url) && selectedQuality == Store.QUALITY_BEST) Store.autoMusicQuality(this)
        else selectedQuality
        val i = Intent(this, DownloadService::class.java).apply {
            putExtra(DownloadService.EXTRA_URL, url)
            putExtra("custom_quality", quality)
            putExtra("custom_subtitle", selectedSubtitle)
            putExtra("custom_cover", selectedCover)
        }
        startForegroundService(i)
        if (fromClip) Ui.toast(this, "Müzik indirmesi başladı") else input.setText("")
    }
}
