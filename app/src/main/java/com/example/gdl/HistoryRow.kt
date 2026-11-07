package com.example.gdl

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject

/**
 * Geçmiş listesindeki tek satır (iOS liste satırı): solda platform simgesi (yuvarlatılmış kare),
 * ortada platform adı + yol, sağda tarih + durum, en sağda ok.
 * Satırlar [Ui.iosGroupedCard] içinde gruplanır; ayırıcıyı grup çizer.
 */
class HistoryRow(c: Context) : LinearLayout(c) {
    private companion object {
        val DIGITS = Regex("\\d+")
    }

    private val tile = FrameLayout(c)
    private val iconView = ImageView(c).apply {
        scaleType = ImageView.ScaleType.CENTER_INSIDE
    }
    private val sym = Ui.text(c, "", 18f, Ui.err(c), semi = true)
    private val platformTitle = Ui.text(c, "", 17f, Ui.textClr(c))
    private val dateText = Ui.text(c, "", 15f, Ui.mutedClr(c))
    private val sub = Ui.text(c, "", 15f, Ui.mutedClr(c))
    private val statusText: TextView = Ui.text(c, "", 15f, Ui.ok(c))
    private val selBox = FrameLayout(c).apply { visibility = View.GONE }
    private val selCheck = Ui.icon(c, R.drawable.ic_check, 14, Color.WHITE)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = Ui.dp(c, 64)
        setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 12))
        background = Ui.ripple(Ui.shape(Ui.cardBg(c), 0f), 0f)

        val ts = Ui.dp(c, 40)
        val isz = Ui.dp(c, 24)
        tile.addView(iconView, FrameLayout.LayoutParams(isz, isz, Gravity.CENTER))
        sym.gravity = Gravity.CENTER
        tile.addView(sym, FrameLayout.LayoutParams(ts, ts))
        selBox.addView(selCheck, FrameLayout.LayoutParams(Ui.dp(c, 14), Ui.dp(c, 14), Gravity.CENTER))
        addView(selBox, Ui.lp(Ui.dp(c, 24), Ui.dp(c, 24), r = Ui.dp(c, 12)))
        addView(tile, Ui.lp(ts, ts))

        platformTitle.isSingleLine = true
        platformTitle.ellipsize = TextUtils.TruncateAt.END
        dateText.isSingleLine = true
        statusText.isSingleLine = true

        sub.isSingleLine = true
        sub.ellipsize = TextUtils.TruncateAt.MIDDLE

        val topRow = LinearLayout(c).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(platformTitle, Ui.lp(0, Ui.WRAP, 1f))
            addView(dateText, Ui.lp(Ui.WRAP, Ui.WRAP, l = Ui.dp(c, 8)))
        }
        val bottomRow = LinearLayout(c).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(sub, Ui.lp(0, Ui.WRAP, 1f))
            addView(statusText, Ui.lp(Ui.WRAP, Ui.WRAP, l = Ui.dp(c, 8)))
        }
        val col = LinearLayout(c).apply {
            orientation = VERTICAL
            addView(topRow, Ui.lp(Ui.MATCH, Ui.WRAP))
            addView(bottomRow, Ui.lp(Ui.MATCH, Ui.WRAP, t = Ui.dp(c, 2)))
        }
        addView(col, Ui.lp(0, Ui.WRAP, 1f, l = Ui.dp(c, 12)))
        addView(Ui.chevronIcon(c), Ui.lp(Ui.dp(c, 13), Ui.dp(c, 13), l = Ui.dp(c, 10)))
    }

    fun bind(h: JSONObject) {
        val c = context
        val url = h.getString("url")
        val status = h.getString("status")
        val timestamp = h.optLong("timestamp", h.optLong("id", System.currentTimeMillis()))

        val platform = Store.getPlatformName(url)
        val iconRes = Store.getPlatformIconRes(platform)
        val timeStr = Store.formatTimestamp(timestamp)

        platformTitle.text = platform
        dateText.text = timeStr

        val uri = try { Uri.parse(url) } catch (_: Exception) { null }
        val path = (uri?.path ?: "").trimEnd('/')
        sub.text = if (path.isEmpty()) url else path

        val kind = when {
            status.startsWith("✓") || status.endsWith("dosya") -> 1
            DownloadService.isFailureStatus(status) -> 2
            else -> 1
        }

        // iOS uygulama simgesi gibi yuvarlatılmış kare zemin
        tile.background = Ui.shape(
            if (kind == 2) Ui.errBg(c) else Ui.primaryBg(c),
            Ui.dp(c, 10).toFloat()
        )

        if (kind == 2) {
            iconView.visibility = View.GONE
            sym.visibility = View.VISIBLE
            sym.text = "✕"
            sym.setTextColor(Ui.err(c))
        } else {
            sym.visibility = View.GONE
            iconView.visibility = View.VISIBLE
            iconView.setImageResource(iconRes)
        }

        val label = when (kind) {
            1 -> DIGITS.find(status)?.value?.let { "$it dosya" } ?: if (status.contains("dosya")) status else "Tamam"
            2 -> if (status.startsWith("✗")) DownloadService.STATUS_FAILED else status
            else -> status
        }
        statusText.text = label
        statusText.setTextColor(if (kind == 2) Ui.err(c) else Ui.ok(c))
    }

    /** Seçim modunda soldaki daireyi gösterir; seçiliyse mavi dolu + onay işareti. */
    fun setSelection(visible: Boolean, selected: Boolean) {
        val c = context
        selBox.visibility = if (visible) View.VISIBLE else View.GONE
        selBox.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (selected) {
                setColor(Ui.primary(c))
            } else {
                setColor(Color.TRANSPARENT)
                setStroke(Ui.dp(c, 2), Ui.tertiaryClr(c))
            }
        }
        selCheck.visibility = if (selected) View.VISIBLE else View.INVISIBLE
    }
}
