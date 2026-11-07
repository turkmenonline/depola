package com.example.gdl

import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

/** Ayarlar > Müzik: müzik indirme ayarlarının ayrı sayfası. */
class MusicSettingsActivity : AppCompatActivity() {
    private fun d(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            Store.applyTheme(this)
        } catch (_: Throwable) {}
        super.onCreate(savedInstanceState)

        val c: Context = this
        val screen = Ui.screen(this, "Müzik", 2) { }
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

        fun section(parent: LinearLayout, header: String?, card: View, vararg footers: View) {
            val topGap = if (parent === content && content.childCount <= 2) d(0) else d(26)
            if (header != null) {
                parent.addView(Ui.sectionHeader(c, header), Ui.lp(Ui.MATCH, Ui.WRAP, t = topGap, b = d(6)))
                parent.addView(card, Ui.lp(Ui.MATCH, Ui.WRAP))
            } else {
                parent.addView(card, Ui.lp(Ui.MATCH, Ui.WRAP, t = topGap))
            }
            footers.forEach { parent.addView(it, Ui.lp(Ui.MATCH, Ui.WRAP, t = d(8))) }
        }

        // ---- Çıkış biçimi ----
        // MP3'e özel ayarlar (kalite, örnekleme oranı) yalnızca MP3 seçiliyken görünür
        val mp3Block = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val formatHolder = FrameLayout(c).apply { setPadding(d(16), d(12), d(16), d(12)) }
        val formats = listOf("Orijinal M4A" to Store.MUSIC_FORMAT_M4A, "MP3'e dönüştür" to Store.MUSIC_FORMAT_MP3)
        // Segment kontrolü kendini yeniden çizmediği için seçimde yeniden kurulur
        fun renderFormat() {
            val sel = formats.indexOfFirst { it.second == Store.musicFormat(c) }.coerceAtLeast(0)
            formatHolder.removeAllViews()
            formatHolder.addView(
                Ui.segmentedControl(c, formats.map { it.first }, sel) { idx ->
                    Store.setMusicFormat(c, formats[idx].second)
                    renderFormat()
                },
                FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP)
            )
            mp3Block.visibility = if (Store.musicFormat(c) == Store.MUSIC_FORMAT_MP3) View.VISIBLE else View.GONE
        }
        section(
            content, "Çıkış biçimi",
            Ui.iosGroupedCard(c, listOf(formatHolder)),
            Ui.sectionFooter(c, "M4A, kaynak AAC olduğu için kalite kaybı olmadan hızlı iner. MP3 yeniden kodlanır. Müzik linkleri (YouTube Music, SoundCloud, Bandcamp) paylaşınca ya da yapıştırınca bu biçimle iner. İndir ekranında Kalite'den MP3 ya da M4A (müzik) seçmek bunu geçersiz kılar.")
        )

        // ---- MP3 (yalnızca MP3 seçiliyken) ----
        fun menuRow(title: String, options: List<Pair<String, String>>, current: String, unit: String, onPick: (String) -> Unit): View {
            var selected = current
            fun label(v: String) = options.firstOrNull { it.second == v }?.first?.let { if (v == "0" || v == "auto") it else "$it $unit" } ?: ""
            val valueText = Ui.text(c, label(selected), 17f, Ui.primary(c))
            val trailing = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(valueText, Ui.lp(Ui.WRAP, Ui.WRAP))
                addView(
                    Ui.icon(c, R.drawable.ic_chevron_up_down, 14, Ui.primary(c)),
                    Ui.lp(d(14), d(14), l = d(4))
                )
            }
            return Ui.listRow(c, title, trailing = trailing, onClick = {
                Ui.showMenu(c, trailing, options, selected) { v ->
                    selected = v
                    valueText.text = label(v)
                    onPick(v)
                }
            })
        }
        val bitrateRow = menuRow("Kalite", Store.MUSIC_BITRATES, Store.musicBitrate(c), "kbps") { Store.setMusicBitrate(c, it) }
        val rateRow = menuRow("Örnekleme oranı", Store.MUSIC_SAMPLE_RATES, Store.musicSampleRate(c), "Hz") { Store.setMusicSampleRate(c, it) }
        section(
            mp3Block, "MP3",
            Ui.iosGroupedCard(c, listOf(bitrateRow, rateRow)),
            Ui.sectionFooter(c, "En yüksek: değişken hızlı en iyi kalite. Örnekleme oranı \"Kaynak\" ise değiştirilmez.")
        )
        content.addView(mp3Block, Ui.lp(Ui.MATCH, Ui.WRAP))
        renderFormat()

        // ---- Otomatik indirme ----
        val clipRow = Ui.switchRow(c, "Panodaki müzik linkini otomatik indir", Store.musicClipAuto(c)) { checked ->
            Store.setMusicClipAuto(c, checked)
        }
        section(
            content, "Otomatik indirme",
            Ui.iosGroupedCard(c, listOf(clipRow)),
            Ui.sectionFooter(c, "Müzik linki kopyalayıp uygulamayı açınca indirme kendiliğinden başlar. Android arka planda panoyu okutmadığı için uygulama kapalıyken çalışmaz; her zaman çalışan yol Paylaş → İndir'dir.")
        )

        // ---- Oynatma listesi / albüm ----
        val playlistRow = Ui.switchRow(c, "Listeyi ve albümü komple indir", Store.musicPlaylist(c)) { checked ->
            Store.setMusicPlaylist(c, checked)
        }
        section(
            content, "Oynatma listesi",
            Ui.iosGroupedCard(c, listOf(playlistRow)),
            Ui.sectionFooter(c, "YouTube / YouTube Music oynatma listesi ve albüm linkleri, SoundCloud setleri ve Bandcamp albümleri tüm parçalarıyla iner; her parçaya sıra numarası ve albüm adı yazılır. Tek şarkı linkleri (ör. listeden açılan video) yine tek şarkı olarak iner. Telefonu doldurmasın diye bir seferde en fazla 100 parça alınır; kullanılamayan parçalar atlanır.")
        )

        // ---- Etiket ve kapak ----
        val squareRow = Ui.switchRow(c, "Kapağı kare kırp", Store.musicSquareCover(c)) { checked ->
            Store.setMusicSquareCover(c, checked)
        }
        val squareHolder = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(squareRow, Ui.lp(Ui.MATCH, Ui.WRAP))
            visibility = if (Store.musicEmbedCover(c)) View.VISIBLE else View.GONE
        }
        val coverRow = Ui.switchRow(c, "Kapak resmini göm", Store.musicEmbedCover(c)) { checked ->
            Store.setMusicEmbedCover(c, checked)
            squareHolder.visibility = if (checked) View.VISIBLE else View.GONE
        }
        val splitRow = Ui.switchRow(c, "Sanatçı ve şarkıyı ayır", Store.musicSplitTitle(c)) { checked ->
            Store.setMusicSplitTitle(c, checked)
        }
        val emojiRow = Ui.switchRow(c, "Emojiyi kaldır", Store.musicNoEmoji(c)) { checked ->
            Store.setMusicNoEmoji(c, checked)
        }
        val yearRow = Ui.switchRow(c, "Yıl ve albüm etiketi yaz", Store.musicYearAlbum(c)) { checked ->
            Store.setMusicYearAlbum(c, checked)
        }
        section(
            content, "Etiket ve kapak",
            Ui.iosGroupedCard(c, listOf(coverRow, squareHolder, splitRow, emojiRow, yearRow)),
            Ui.sectionFooter(c, "Başlık, sanatçı ve kapak dosyanın içine gömülür; dosya adı \"Sanatçı - Şarkı\" olur. \"Sanatçı - Şarkı\" biçimindeki başlıklar ayrılır, (Official Video) gibi ekler temizlenir. Kapak, mümkünse YouTube Music'in yüksek çözünürlüklü albüm görseli olarak alınır.")
        )

        setContentView(screen.root)
        Ui.setupEdgeToEdge(this, screen.root)
    }
}
