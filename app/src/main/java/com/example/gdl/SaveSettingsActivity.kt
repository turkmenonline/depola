package com.example.gdl

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

/** Ayarlar > Kaydetme: klasör adı, hazır dosya adı biçimi ve şablonların ayrı sayfası. */
class SaveSettingsActivity : AppCompatActivity() {
    private fun d(v: Int) = Ui.dp(this, v)
    private fun toast(t: String) = Ui.toast(this, t)
    private var focusRoot: View? = null
    private lateinit var album: EditText
    private lateinit var galleryTemplateEdit: EditText
    private lateinit var ytdlpTemplateEdit: EditText

    // ---- Dosya adı biçimi (özel metin + parçalar) ----

    private sealed class NamePiece {
        class Lit(val text: String) : NamePiece()
        class Tok(val key: String) : NamePiece()
    }

    /** Biçimde kullanılabilen parçalar; ASCII yazımlar da kabul edilir ({kullanici} gibi). */
    private val nameTokenKeys = mapOf(
        "kullanıcı" to "user", "kullanici" to "user",
        "başlık" to "title", "baslik" to "title",
        "tarih" to "date", "id" to "id",
        "platform" to "platform",
        "tür" to "type", "tur" to "type",
        "sıra" to "num", "sira" to "num"
    )

    private fun parseNamePattern(p: String): List<NamePiece> {
        val out = mutableListOf<NamePiece>()
        var last = 0
        for (m in Regex("\\{([^{}]+)\\}").findAll(p)) {
            if (m.range.first > last) out += NamePiece.Lit(p.substring(last, m.range.first))
            val key = nameTokenKeys[m.groupValues[1].trim().lowercase(java.util.Locale.ROOT)]
            if (key != null) out += NamePiece.Tok(key) // tanınmayan {..} sessizce atılır
            last = m.range.last + 1
        }
        if (last < p.length) out += NamePiece.Lit(p.substring(last))
        return out
    }

    /**
     * Biçimden bir motor şablonu (video = yt-dlp, foto = gallery-dl) ya da örnek ad üretir.
     * Düz metindeki dosya adında yasak karakterler ve süslü parantezler atılır.
     */
    private fun renderName(pieces: List<NamePiece>, video: Boolean, sample: Boolean): String {
        val sb = StringBuilder()
        var hasId = false
        var hasNum = false
        for (pc in pieces) {
            when (pc) {
                is NamePiece.Lit -> {
                    val t = pc.text.replace(Regex("[/\\\\:*?\"<>|{}\\r\\n]"), "")
                    sb.append(if (video && !sample) t.replace("%", "%%") else t)
                }
                is NamePiece.Tok -> when (pc.key) {
                    "user" -> sb.append(if (sample) "ahmet" else if (video) "%(uploader,channel|Bilinmiyor)s" else "{username|author[name]|category}")
                    "title" -> sb.append(if (sample) "Güzel manzara" else if (video) "%(title).120B" else "{title[:80]|content[:80]|id}")
                    "date" -> sb.append(if (sample) "2026-10-31" else if (video) "%(upload_date>%Y-%m-%d|Tarihsiz)s" else "{date:%Y-%m-%d}")
                    "id" -> { hasId = true; sb.append(if (sample) "A1b2C3" else if (video) "%(id)s" else "{tweet_id|post_shortcode|id}") }
                    "platform" -> sb.append(if (sample) "twitter" else if (video) "%(extractor)s" else "{category}")
                    "type" -> sb.append(if (video) "video" else "photo")
                    "num" -> if (!video) { hasNum = true; sb.append(if (sample) "1" else "{num}") }
                }
            }
        }
        // Çakışmayı önlemek için ID (ve fotoğrafta sıra no) yoksa sona eklenir
        if (!hasId) {
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(if (sample) "[A1b2C3]" else if (video) "[%(id)s]" else "[{tweet_id|post_shortcode|id}]")
        }
        if (!video && !hasNum) sb.append(if (sample) "_1" else "_{num}")
        sb.append(if (sample) (if (video) ".mp4" else ".jpg") else if (video) ".%(ext)s" else ".{extension}")
        return sb.toString().trim()
    }

    /**
     * Dosya adı biçimi: istediğin metni yaz, parçaları ({kullanıcı}, {id}...) dokunarak ekle.
     * İki şablonu (gallery-dl + yt-dlp) üretip alanlara yazar; kendisi kaydetmez, indirme koduna dokunmaz.
     * Ayarlar'daki "Kaydet"e basılınca geçerli olur.
     */
    private fun showFileNameBuilder() {
        val c: Context = this
        val defaultPattern = "{kullanıcı} [{id}]"

        val dialog = Ui.sheet(c, "Dosya Adı Biçimi") { body, dismiss ->
            val edit = Ui.fieldPlain(c, defaultPattern).apply {
                inputType = InputType.TYPE_CLASS_TEXT
                setText(Store.namePattern(c))
                setSelection(text.length)
            }
            val videoEx = Ui.text(c, "", 15f, Ui.primary(c), semi = true)
            val photoEx = Ui.text(c, "", 15f, Ui.primary(c), semi = true)
            fun refresh() {
                val pcs = parseNamePattern(edit.text.toString().ifBlank { defaultPattern })
                videoEx.text = "Video: Instagram video by " + renderName(pcs, video = true, sample = true)
                photoEx.text = "Fotoğraf: Instagram photo by " + renderName(pcs, video = false, sample = true)
            }
            edit.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c1: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c1: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) = refresh()
            })

            body.addView(Ui.text(c, "Biçim", 13f, Ui.mutedClr(c)), Ui.lp(Ui.WRAP, Ui.WRAP, l = d(4)))
            body.addView(edit, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(4), b = d(10)))

            // Dokununca imlecin olduğu yere eklenen parçalar
            val chips = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            listOf("{kullanıcı}", "{başlık}", "{tarih}", "{id}", "{sıra}").forEach { tok ->
                val chip = Ui.pill(c, tok, Ui.primary(c), Ui.primaryBg(c)).apply {
                    setOnClickListener {
                        it.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                        val pos = edit.selectionStart.coerceAtLeast(0)
                        edit.text.insert(pos, tok)
                    }
                }
                chips.addView(chip, Ui.lp(Ui.WRAP, Ui.WRAP, r = d(6)))
            }
            val chipScroll = android.widget.HorizontalScrollView(c).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips)
            }
            body.addView(chipScroll, Ui.lp(Ui.MATCH, Ui.WRAP, b = d(12)))

            body.addView(Ui.text(c, "Örnek", 13f, Ui.mutedClr(c)), Ui.lp(Ui.WRAP, Ui.WRAP, l = d(4)))
            body.addView(videoEx, Ui.lp(Ui.MATCH, Ui.WRAP, l = d(4), t = d(2)))
            body.addView(photoEx, Ui.lp(Ui.MATCH, Ui.WRAP, l = d(4), t = d(2), b = d(6)))
            body.addView(
                Ui.sectionFooter(
                    c,
                    "Dosyanın başına uygulama zaten \"Platform photo by\" / \"Platform video by\" ekler (örn. Instagram photo by). " +
                        "Sen yalnızca devamını yaz, örneğin: {kullanıcı} [{id}]. Araya istediğin metni de ekleyebilirsin. " +
                        "{id} yoksa çakışmayı önlemek için sona eklenir."
                ),
                Ui.lp(Ui.MATCH, Ui.WRAP, b = d(14))
            )
            refresh()

            val applyBtn = Ui.button(c, "Uygula", Ui.Kind.FILLED) {
                val pattern = edit.text.toString().ifBlank { defaultPattern }
                val pcs = parseNamePattern(pattern)
                galleryTemplateEdit.setText(renderName(pcs, video = false, sample = false))
                ytdlpTemplateEdit.setText(renderName(pcs, video = true, sample = false))
                Store.setNamePattern(c, pattern)
                toast("Şablonlar dolduruldu, Kaydet'e basmayı unutma")
                dismiss()
            }
            val resetBtn = Ui.button(c, "Varsayılan", Ui.Kind.TONAL) {
                galleryTemplateEdit.setText("")
                ytdlpTemplateEdit.setText("")
                Store.setNamePattern(c, defaultPattern)
                toast("Varsayılana dönüldü, Kaydet'e basmayı unutma")
                dismiss()
            }
            val btnRow = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(resetBtn, Ui.lp(0, Ui.WRAP, 1f, r = d(4)))
                addView(applyBtn, Ui.lp(0, Ui.WRAP, 1f, l = d(4)))
            }
            body.addView(btnRow, Ui.lp(Ui.MATCH, Ui.WRAP))
        }
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            Store.applyTheme(this)
        } catch (_: Throwable) {}
        super.onCreate(savedInstanceState)

        val c: Context = this
        val screen = Ui.screen(this, "Kaydetme", 2) { }
        screen.navBar.visibility = View.GONE
        val content = screen.content
        content.setPadding(content.paddingLeft, content.paddingTop, content.paddingRight, d(32))

        // Geri: "‹ Ayarlar" (başlığın üstünde)
        val back = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = d(40)
            setPadding(d(4), 0, d(12), 0)
            addView(
                Ui.icon(c, R.drawable.ic_chevron_right, 14, Ui.primary(c)).apply { rotation = 180f },
                Ui.lp(d(14), d(14), r = d(6))
            )
            addView(Ui.text(c, "Ayarlar", 17f, Ui.primary(c)), Ui.lp(Ui.WRAP, Ui.WRAP))
            setOnClickListener { finish() }
        }
        content.addView(back, 0, Ui.lp(Ui.WRAP, Ui.WRAP))

        // Başlık + grup + dipnot(lar) ekler
        fun section(header: String?, card: View, vararg footers: View) {
            val topGap = if (content.childCount <= 2) d(0) else d(26)
            if (header != null) {
                content.addView(Ui.sectionHeader(c, header), Ui.lp(Ui.MATCH, Ui.WRAP, t = topGap, b = d(6)))
                content.addView(card, Ui.lp(Ui.MATCH, Ui.WRAP))
            } else {
                content.addView(card, Ui.lp(Ui.MATCH, Ui.WRAP, t = topGap))
            }
            footers.forEach { content.addView(it, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(8))) }
        }

        fun openLink(url: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Exception) {}
        }

        fun labeledField(title: String, edit: EditText, helper: String?, linkText: String?, linkUrl: String?): View =
            LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(d(16), d(12), d(16), d(12))
                // EditText'in varsayılan 48 dp asgari yüksekliği ve yazı boşluğu fazladan boşluk yaratıyordu
                edit.minimumHeight = 0
                edit.minHeight = 0
                edit.includeFontPadding = false
                addView(Ui.text(c, title, 17f, Ui.textClr(c)))
                addView(edit, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(2)))
                if (helper != null) addView(Ui.text(c, helper, 13f, Ui.mutedClr(c)), Ui.lp(Ui.WRAP, Ui.WRAP, t = d(2)))
                if (linkText != null && linkUrl != null) {
                    val link = Ui.text(c, linkText, 13f, Ui.primary(c)).apply {
                        setOnClickListener { openLink(linkUrl) }
                    }
                    addView(link, Ui.lp(Ui.WRAP, Ui.WRAP, t = d(2)))
                }
            }

        album = Ui.fieldPlain(c, "Depola").apply {
            inputType = InputType.TYPE_CLASS_TEXT
            setText(Store.album(c))
        }
        galleryTemplateEdit = Ui.fieldPlain(c, "{username|author[name]|category} [{tweet_id|post_shortcode|id}]_{num}.{extension}").apply {
            inputType = InputType.TYPE_CLASS_TEXT
            setText(Store.rawPhotoTemplate(c))
        }
        ytdlpTemplateEdit = Ui.fieldPlain(c, "%(title).200B [%(id)s].%(ext)s").apply {
            inputType = InputType.TYPE_CLASS_TEXT
            setText(Store.rawYtdlpTemplate(c))
        }

        section(
            null,
            Ui.iosGroupedCard(
                c,
                listOf(
                    Ui.listRow(
                        c, "Hazır dosya adı biçimi",
                        subtitle = "İstediğin metni ve parçaları (kullanıcı, başlık, tarih…) seçerek oluştur",
                        chevron = true,
                        onClick = { showFileNameBuilder() }
                    ),
                    labeledField("Galeri klasörü adı", album, "Pictures/… ve Movies/… altında oluşturulur", null, null),
                    labeledField(
                        "gallery-dl şablonu (X, Instagram ve diğer sosyal siteler)", galleryTemplateEdit, null,
                        "gallery-dl Kılavuzu", "https://github.com/mikf/gallery-dl/blob/master/docs/formatting.md"
                    ),
                    labeledField(
                        "yt-dlp şablonu (YouTube ve video siteleri)", ytdlpTemplateEdit, null,
                        "yt-dlp Kılavuzu (OUTPUT TEMPLATE)", "https://github.com/yt-dlp/yt-dlp#output-template"
                    )
                )
            )
        )

        val saveBtn = Ui.button(c, "Kaydet", Ui.Kind.FILLED) {
            val aText = album.text.toString()
            val gText = galleryTemplateEdit.text.toString().trim()
            val ytText = ytdlpTemplateEdit.text.toString().trim()

            if (gText.contains("/") || gText.contains("\\") || ytText.contains("/") || ytText.contains("\\")) {
                toast("Şablon dosya adı içinde klasör ayırıcı (/ ve \\) içeremez")
                return@button
            }

            if (gText.contains("%(") && gText.contains(")s")) {
                toast("Uyarı: gallery-dl şablonunda yt-dlp sözdizimi (%(...)s) kullanıldı")
            }
            if (ytText.contains("{") && ytText.contains("}")) {
                toast("Uyarı: yt-dlp şablonunda gallery-dl sözdizimi ({...}) kullanıldı")
            }

            var finalG = gText
            if (finalG.isNotEmpty() && !finalG.contains("{extension}", ignoreCase = true)) {
                finalG = finalG.removeSuffix(".") + ".{extension}"
            }

            var finalYt = ytText
            if (finalYt.isNotEmpty() && !finalYt.contains("%(ext)s")) {
                finalYt = finalYt.removeSuffix(".") + ".%(ext)s"
            }

            galleryTemplateEdit.setText(finalG)
            ytdlpTemplateEdit.setText(finalYt)

            try {
                Store.setAlbum(c, aText)
                Store.setGalleryTemplate(c, finalG)
                Store.setYtdlpTemplate(c, finalYt)
                toast("Kaydedildi")
            } catch (e: Exception) {
                toast("Hata: ${e.message}")
            }
        }
        content.addView(saveBtn, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(24)))

        setContentView(screen.root)
        // Hiçbir yazı alanı kendiliğinden odak almasın (klavye kendiliğinden açılmasın)
        screen.root.isFocusable = true
        screen.root.isFocusableInTouchMode = true
        focusRoot = screen.root
        screen.root.requestFocus()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        Ui.setupEdgeToEdge(this, screen.root)
    }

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

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.action == MotionEvent.ACTION_DOWN) releaseFocusIfTouchOutside(ev)
        return super.dispatchTouchEvent(ev)
    }
}
