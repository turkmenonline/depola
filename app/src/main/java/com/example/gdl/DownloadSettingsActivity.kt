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

/** Ayarlar > İndirme: altyazı, kapak, Wi-Fi ve pano ayarlarının ayrı sayfası. */
class DownloadSettingsActivity : AppCompatActivity() {
    private fun d(v: Int) = Ui.dp(this, v)
    private fun toast(t: String) = Ui.toast(this, t)
    private var focusRoot: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            Store.applyTheme(this)
        } catch (_: Throwable) {}
        super.onCreate(savedInstanceState)

        val c: Context = this
        val screen = Ui.screen(this, "İndirme", 2) { }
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

        val subtitleHolder = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val subLangOptions = Store.SUBTITLE_OPTIONS.filter { it.second != Store.SUBTITLE_OFF }
        var lastSubLang = Store.subtitleLang(c).let { if (it == Store.SUBTITLE_OFF) Store.SUBTITLE_TR else it }
        fun updateSubtitleSection() {
            subtitleHolder.removeAllViews()
            val current = Store.subtitleLang(c)
            val on = current != Store.SUBTITLE_OFF
            subtitleHolder.addView(Ui.switchRow(c, "Altyazıyı indir", on) { checked ->
                Store.setSubtitleLang(c, if (checked) lastSubLang else Store.SUBTITLE_OFF)
                updateSubtitleSection()
            }, Ui.lp(Ui.MATCH, Ui.WRAP))
            if (on) {
                val chips = Ui.qualityChips(c, subLangOptions, current) { subVal ->
                    if (Store.subtitleLang(c) != subVal) {
                        lastSubLang = subVal
                        Store.setSubtitleLang(c, subVal)
                        updateSubtitleSection()
                    }
                }
                chips.setPadding(d(16), d(10), d(16), d(12))
                subtitleHolder.addView(Ui.separator(c))
                subtitleHolder.addView(chips, Ui.lp(Ui.MATCH, Ui.WRAP))
                subtitleHolder.addView(Ui.separator(c))
                subtitleHolder.addView(Ui.switchRow(c, "Videonun içine göm", Store.subtitleEmbedded(c)) { checked ->
                    Store.setSubtitleEmbedded(c, checked)
                }, Ui.lp(Ui.MATCH, Ui.WRAP))
            }
        }
        updateSubtitleSection()
        val coverRow = Ui.switchRow(c, "Kapak fotoğrafını da kaydet", Store.saveCover(c)) { checked ->
            Store.setSaveCover(c, checked)
        }
        val wifiRow = Ui.switchRow(c, "Yalnızca Wi-Fi'da indir", Store.wifiOnly(c)) { checked ->
            Store.setWifiOnly(c, checked)
        }
        val clipRow = Ui.switchRow(c, "Panodaki linki öner", Store.clipSuggest(c)) { checked ->
            Store.setClipSuggest(c, checked)
        }
        section(
            null,
            Ui.iosGroupedCard(c, listOf(subtitleHolder, coverRow, wifiRow, clipRow)),
            Ui.sectionFooter(c, "Elle hazırlanmış altyazı yoksa otomatik altyazıya düşülür. Kapak görseli Galeri'ye ayrı fotoğraf olarak iner. Wi-Fi seçeneği açıkken kotalı (mobil veri) ağda indirme başlamaz.")
        )

        // ---- Bildirimler: indirme bitince ne olsun ----
        val notifyOptions = listOf(
            Store.NOTIFY_NORMAL to "Bildirim göster (sesli)",
            Store.NOTIFY_QUIET to "Sessiz bildirim",
            Store.NOTIFY_ERRORS to "Yalnızca hata olursa",
            Store.NOTIFY_OFF to "Gösterme"
        )
        val notifyHolder = FrameLayout(c)
        fun renderNotify() {
            notifyHolder.removeAllViews()
            val current = Store.notifyMode(c)
            val rows = notifyOptions.map { (key, label) ->
                Ui.checkRow(c, label, key == current) {
                    Store.setNotifyMode(c, key)
                    renderNotify()
                }
            }
            notifyHolder.addView(Ui.iosGroupedCard(c, rows), FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        }
        renderNotify()
        section(
            "İndirme bitince",
            notifyHolder,
            Ui.sectionFooter(c, "İndirme sürerken görünen ilerleme bildirimi Android gereği her zaman gösterilir; bu ayar yalnızca bittikten sonraki sonuç bildirimini etkiler.")
        )

        setContentView(screen.root)
        Ui.setupEdgeToEdge(this, screen.root)
    }
}
