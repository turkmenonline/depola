package com.example.gdl

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * iOS 26 tasarım dili (cam/blur ve renkli gradyan YOK).
 *
 * - Sistem renkleri: systemGroupedBackground, secondarySystemGroupedBackground, label,
 *   secondaryLabel, separator, tertiarySystemFill ve iOS 26'nın güncel mavi/yeşil/kırmızısı
 * - Büyük başlık (34pt) + kaydırınca küçülüp ortaya gelen satır içi başlık
 * - Inset grouped listeler (26 yarıçap, ince ayırıcı çizgi, bölüm başlığı/dipnotu)
 * - Kapsül (capsule) butonlar, kapsül metin alanı, kapsül segment kontrol
 * - Yüzen kapsül tab bar (ikon + etiket), düz dolgulu
 * - Alttan açılan sheet, ortada alert, bağlam menüsü (onay işaretli)
 * - SF Pro yazı tipi ve boyuta göre iz (tracking) değerleri
 */
object Ui {
    // ------------------------------------------------------------------
    // Renkler (iOS 26 sistem renkleri)
    // ------------------------------------------------------------------

    fun isDark(c: Context?): Boolean {
        if (c == null) return false
        return try {
            val nightMode = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            nightMode == Configuration.UI_MODE_NIGHT_YES
        } catch (_: Throwable) {
            false
        }
    }

    private fun pick(c: Context?, light: String, dark: String): Int {
        val d = isDark(c)
        return try {
            Color.parseColor(if (d) dark else light)
        } catch (_: Throwable) {
            if (d) Color.BLACK else Color.WHITE
        }
    }

    /** systemGroupedBackground */
    fun bg(c: Context?): Int = pick(c, "#F2F2F7", "#000000")
    /** secondarySystemGroupedBackground */
    fun cardBg(c: Context?): Int = pick(c, "#FFFFFF", "#1C1C1E")
    fun sheetBg(c: Context?): Int = pick(c, "#FFFFFF", "#1C1C1E")
    fun alertBg(c: Context?): Int = pick(c, "#FAFAFC", "#2C2C2E")
    /** Sheet içindeki gruplanmış kartların zemini. */
    fun sheetCardBg(c: Context?): Int = pick(c, "#F2F2F7", "#2C2C2E")
    /** separator */
    fun line(c: Context?): Int = pick(c, "#C6C6C8", "#38383A")
    fun fieldLine(c: Context?): Int = line(c)
    /** label */
    fun textClr(c: Context?): Int = pick(c, "#000000", "#FFFFFF")
    /** secondaryLabel */
    @Suppress("UNUSED_PARAMETER")
    fun mutedClr(c: Context?): Int = pick(c, "#8A8A8E", "#8D8D93")
    /** tertiaryLabel (chevron, ince ikonlar) */
    fun tertiaryClr(c: Context?): Int = pick(c, "#C4C4C7", "#48484A")
    /** placeholderText */
    fun hintClr(c: Context?): Int = pick(c, "#AEAEB2", "#636366")
    /** tertiarySystemFill / secondarySystemFill */
    fun fill(c: Context?): Int = pick(c, "#1F767680", "#3D767680")
    fun fillStrong(c: Context?): Int = pick(c, "#29787880", "#52787880")
    /** systemBlue (iOS 26) */
    fun primary(c: Context?): Int = pick(c, "#0088FF", "#0091FF")
    fun primaryBg(c: Context?): Int = pick(c, "#260088FF", "#330091FF")
    fun ok(c: Context?): Int = pick(c, "#248A3D", "#30D158")
    /** Dolgu olarak kullanılan yeşil (simge dairesi). */
    fun okFill(c: Context?): Int = pick(c, "#34C759", "#30D158")
    fun okBg(c: Context?): Int = pick(c, "#2634C759", "#3330D158")
    fun err(c: Context?): Int = pick(c, "#FF383C", "#FF4245")
    fun errBg(c: Context?): Int = pick(c, "#26FF383C", "#33FF4245")

    // Eski sabitler (geri uyumluluk). Saydam arka planlar iki temada da çalışır.
    val OK: Int = Color.parseColor("#34C759")
    val OK_BG: Int = Color.parseColor("#2634C759")
    val ERR: Int = Color.parseColor("#FF383C")
    val ERR_BG: Int = Color.parseColor("#26FF383C")

    /** Basılı tutunca satır/buton üzerine binen iOS tarzı vurgu (iki temada da çalışan gri). */
    private const val HIGHLIGHT = 0x2E808080

    enum class Kind { FILLED, TONAL, OUTLINE, DANGER }

    const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
    const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT

    // ------------------------------------------------------------------
    // Ölçüler / yardımcılar
    // ------------------------------------------------------------------

    fun dp(c: Context?, v: Int): Int {
        if (c == null) return v * 2
        return try {
            (v * c.resources.displayMetrics.density).toInt()
        } catch (_: Throwable) {
            v * 2
        }
    }

    fun dp(c: Context?, v: Float): Int {
        if (c == null) return (v * 2).toInt()
        return try {
            (v * c.resources.displayMetrics.density).toInt()
        } catch (_: Throwable) {
            (v * 2).toInt()
        }
    }

    /** Tam tarih ve saat: 25.10.2026 06:58:12 */
    fun fullDate(ts: Long): String =
        java.text.SimpleDateFormat("dd.MM.yyyy HH:mm:ss", java.util.Locale("tr", "TR")).format(java.util.Date(ts))

    /** İnce (yarım nokta) çizgi kalınlığı, piksel. */
    fun hairline(c: Context): Int = maxOf(1, (0.5f * c.resources.displayMetrics.density).toInt())

    fun lp(
        w: Int, h: Int, weight: Float = 0f,
        l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0
    ): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(l, t, r, b) }

    fun shape(color: Int, radius: Float, stroke: Int = 0, strokeW: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(color)
            if (strokeW > 0) setStroke(strokeW, stroke)
        }

    /**
     * iOS'ta dalga (ripple) yok: basılıyken üstüne hafif bir vurgu biner, bırakınca yumuşakça kaybolur.
     * Fonksiyon adı eski çağrılarla uyumlu kalsın diye aynı.
     */
    fun ripple(base: Drawable, radius: Float): Drawable {
        val baseCopy = base.constantState?.newDrawable()?.mutate() ?: base
        val pressed = LayerDrawable(arrayOf(baseCopy, shape(HIGHLIGHT, radius)))
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), base)
            setExitFadeDuration(220)
        }
    }

    // ------------------------------------------------------------------
    // Yazı tipi
    // ------------------------------------------------------------------

    // Yazı tipi dosyası her TextView için yeniden yüklenmesin (liste satırlarında yüzlerce kez çağrılıyor)
    private val fontCache = HashMap<Int, Typeface>(3)

    fun font(c: Context?, bold: Boolean = false, semi: Boolean = false): Typeface {
        if (c == null) return if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        val fontRes = when {
            bold -> R.font.inter_bold
            semi -> R.font.inter_semibold
            else -> R.font.inter_regular
        }
        fontCache[fontRes]?.let { return it }
        return try {
            val tf = ResourcesCompat.getFont(c, fontRes)
            if (tf != null) {
                fontCache[fontRes] = tf
                tf
            } else if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        } catch (_: Throwable) {
            if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    /** iOS ölçeğindeki boyutu, uygulamanın ilk tasarımındaki (daha küçük) boyuta çevirir. */
    fun fs(sp: Float): Float = when {
        sp >= 34f -> 28f
        sp >= 22f -> 20f
        sp >= 20f -> 18f
        sp >= 17f -> 15.5f
        sp >= 16f -> 15f
        sp >= 15f -> 13.5f
        sp >= 14f -> 13f
        sp >= 13f -> 12.5f
        else -> sp
    }

    /** SF Pro iz (tracking) tablosunun em karşılığı. */
    private fun tracking(sp: Float): Float = when {
        sp >= 34f -> 0.011f
        sp >= 28f -> 0.013f
        sp >= 20f -> 0.017f
        sp >= 17f -> -0.024f
        sp >= 16f -> -0.020f
        sp >= 15f -> -0.016f
        sp >= 13f -> -0.006f
        else -> 0f
    }

    fun text(c: Context, s: String, sp: Float, color: Int, bold: Boolean = false, semi: Boolean = false): TextView =
        TextView(c).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, fs(sp))
            setTextColor(color)
            typeface = font(c, bold, semi)
            letterSpacing = tracking(sp)
        }

    fun childText(c: Context, s: String, sp: Float = 17f, color: Int? = null, bold: Boolean = false): TextView =
        text(c, s, sp, color ?: textClr(c), bold)

    fun icon(c: Context, res: Int, sizeDp: Int, tint: Int): ImageView =
        ImageView(c).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(tint)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp))
        }

    // ------------------------------------------------------------------
    // Sistem çubukları / sayfa geçişi
    // ------------------------------------------------------------------

    fun animatePageIn(contentView: View, fromRight: Boolean) {
        val width = contentView.resources.displayMetrics.widthPixels.toFloat()
        contentView.translationX = if (fromRight) width * 0.35f else -width * 0.35f
        contentView.alpha = 0.6f
        contentView.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(220)
            .setInterpolator(DecelerateInterpolator(1.8f))
            .start()
    }

    fun setupEdgeToEdge(activity: AppCompatActivity, root: View) {
        try {
            val window = activity.window
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT

            val isDarkTheme = isDark(activity)
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = !isDarkTheme
            controller.isAppearanceLightNavigationBars = !isDarkTheme

            ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
                val statusTop = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
                val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
                root.setPadding(root.paddingLeft, statusTop, root.paddingRight, navBottom)
                insets
            }
        } catch (_: Throwable) {}
    }

    // ------------------------------------------------------------------
    // Butonlar (kapsül)
    // ------------------------------------------------------------------

    /**
     * FILLED = belirgin (mavi dolgu, beyaz yazı), TONAL = tintli (mavi %15, mavi yazı),
     * OUTLINE = gri dolgu (etiket rengi yazı), DANGER = kırmızı tintli.
     */
    fun button(c: Context, label: String, kind: Kind, heightDp: Int = 50, onClick: () -> Unit): Button {
        val bgClr: Int
        val fgClr: Int
        when (kind) {
            Kind.FILLED -> { bgClr = primary(c); fgClr = Color.WHITE }
            Kind.TONAL -> { bgClr = primaryBg(c); fgClr = primary(c) }
            Kind.OUTLINE -> { bgClr = fill(c); fgClr = textClr(c) }
            Kind.DANGER -> { bgClr = errBg(c); fgClr = err(c) }
        }
        val r = dp(c, 999).toFloat()
        return Button(c).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, fs(17f))
            setTextColor(fgClr)
            typeface = font(c, semi = true)
            letterSpacing = tracking(17f)
            stateListAnimator = null
            minHeight = dp(c, heightDp)
            minimumHeight = dp(c, heightDp)
            setPadding(dp(c, 20), 0, dp(c, 20), 0)
            background = ripple(shape(bgClr, r), r)
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }
    }

    fun iconButton(c: Context, res: Int, desc: String, onClick: () -> Unit): ImageButton =
        ImageButton(c).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(primary(c))
            contentDescription = desc
            scaleType = ImageView.ScaleType.CENTER
            background = ripple(shape(Color.TRANSPARENT, dp(c, 22).toFloat()), dp(c, 22).toFloat())
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }

    fun pill(c: Context, s: String, fg: Int, bg: Int): TextView =
        text(c, s, 13f, fg, semi = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4))
            background = shape(bg, dp(c, 999).toFloat())
        }

    // ------------------------------------------------------------------
    // Metin alanları
    // ------------------------------------------------------------------

    /** Kapsül (arama çubuğu gibi) metin alanı. */
    fun field(c: Context, hintText: String): EditText = EditText(c).apply {
        hint = hintText
        setTextSize(TypedValue.COMPLEX_UNIT_SP, fs(17f))
        setTextColor(textClr(c))
        setHintTextColor(hintClr(c))
        typeface = font(c)
        letterSpacing = tracking(17f)
        background = shape(fill(c), dp(c, 999).toFloat())
        setPadding(dp(c, 18), dp(c, 13), dp(c, 18), dp(c, 13))
    }

    /** Liste satırının içinde, çerçevesiz metin alanı (iOS Form içindeki TextField). */
    fun fieldPlain(c: Context, hintText: String): EditText = EditText(c).apply {
        hint = hintText
        setTextSize(TypedValue.COMPLEX_UNIT_SP, fs(17f))
        setTextColor(textClr(c))
        setHintTextColor(hintClr(c))
        typeface = font(c)
        letterSpacing = tracking(17f)
        background = null
        setPadding(0, dp(c, 4), 0, dp(c, 4))
    }

    // ------------------------------------------------------------------
    // Segment kontrol / kapsül seçenekler
    // ------------------------------------------------------------------

    fun segmentedControl(
        c: Context,
        items: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit
    ): View {
        val dark = isDark(c)
        val capsuleR = dp(c, 999).toFloat()
        val container = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = dp(c, 2)
            setPadding(pad, pad, pad, pad)
            background = shape(fill(c), capsuleR)
        }

        items.forEachIndexed { index, title ->
            val isSelected = (index == selectedIndex)
            val thumb = if (isSelected) {
                if (dark) Color.parseColor("#636366") else Color.WHITE
            } else {
                Color.TRANSPARENT
            }
            val tv = TextView(c).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fs(15f))
                setTextColor(textClr(c))
                typeface = font(c, semi = isSelected)
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8))
                background = ripple(shape(thumb, capsuleR), capsuleR)
                if (isSelected) elevation = dp(c, 1).toFloat()
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (selectedIndex != index) onSelect(index)
                }
            }
            container.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        return container
    }

    /** Yana kaydırılan kapsül seçenekler (çok sayıda seçenek için). */
    fun qualityChips(
        c: Context,
        items: List<Pair<String, String>>, // (etiket, değer)
        selectedValue: String,
        onSelect: (String) -> Unit
    ): View {
        val r = dp(c, 999).toFloat()
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        items.forEachIndexed { index, (label, value) ->
            val isSelected = (value == selectedValue)
            val chip = TextView(c).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, fs(15f))
                setTextColor(if (isSelected) Color.WHITE else textClr(c))
                typeface = font(c, semi = isSelected)
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8))
                background = ripple(shape(if (isSelected) primary(c) else fill(c), r), r)
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (value != selectedValue) onSelect(value)
                }
            }
            row.addView(
                chip,
                LinearLayout.LayoutParams(WRAP, WRAP).apply {
                    if (index > 0) marginStart = dp(c, 8)
                }
            )
        }

        return HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            addView(row, FrameLayout.LayoutParams(WRAP, WRAP))
            // Seçenekler kaydırılırken üstteki ebeveyn (sayfa geçişi) yakalamasın.
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
        }
    }

    // ------------------------------------------------------------------
    // Inset grouped liste bileşenleri
    // ------------------------------------------------------------------

    fun card(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(c, 16)
        setPadding(p, p, p, p)
        background = shape(cardBg(c), dp(c, 26).toFloat())
    }

    /** İnce ayırıcı çizgi; soldan [insetDp] kadar içeriden başlar. */
    fun separator(c: Context, insetDp: Int = 16): View = View(c).apply {
        setBackgroundColor(line(c))
        layoutParams = LinearLayout.LayoutParams(MATCH, hairline(c)).apply {
            setMargins(dp(c, insetDp), 0, 0, 0)
        }
    }

    /** Görünümleri alt alta dizer, aralarına ayırıcı koyar (arka plan/yuvarlak köşe vermez). */
    fun stack(c: Context, views: List<View>, insetDp: Int = 16): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            views.forEachIndexed { i, v ->
                if (i > 0) addView(separator(c, insetDp))
                addView(v, lp(MATCH, WRAP))
            }
        }

    fun iosGroupedCard(c: Context, views: List<View>, insetDp: Int = 16, bgColor: Int? = null): LinearLayout =
        stack(c, views, insetDp).apply {
            background = shape(bgColor ?: cardBg(c), dp(c, 26).toFloat())
            clipToOutline = true
        }

    /** Bölüm başlığı (grubun üstünde). */
    fun sectionHeader(c: Context, t: String): TextView =
        text(c, t, 13f, mutedClr(c), semi = true).apply {
            setPadding(dp(c, 16), 0, dp(c, 16), 0)
        }

    /** Bölüm dipnotu (grubun altında). */
    fun sectionFooter(c: Context, t: String): TextView =
        text(c, t, 13f, mutedClr(c)).apply {
            setPadding(dp(c, 16), 0, dp(c, 16), 0)
        }

    /** Dipnotta kullanılan mavi bağlantı. */
    fun footerLink(c: Context, t: String, onClick: () -> Unit): TextView =
        text(c, t, 13f, primary(c)).apply {
            setPadding(dp(c, 16), dp(c, 2), dp(c, 16), dp(c, 2))
            setOnClickListener { onClick() }
        }

    fun chevronIcon(c: Context): ImageView = icon(c, R.drawable.ic_chevron_right, 13, tertiaryClr(c))

    /**
     * Standart liste satırı: başlık (+ alt başlık), sağda değer / özel görünüm / ok.
     * [onClick] verilirse satır basılabilir olur.
     */
    fun listRow(
        c: Context,
        title: String,
        subtitle: String? = null,
        value: String? = null,
        trailing: View? = null,
        chevron: Boolean = false,
        titleColor: Int? = null,
        onClick: (() -> Unit)? = null
    ): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(c, 52)
        setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10))

        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(c, title, 17f, titleColor ?: textClr(c)))
        if (!subtitle.isNullOrEmpty()) {
            col.addView(text(c, subtitle, 13f, mutedClr(c)), lp(WRAP, WRAP, t = dp(c, 2)))
        }
        addView(col, lp(0, WRAP, 1f))

        if (value != null) {
            addView(text(c, value, 17f, mutedClr(c)), lp(WRAP, WRAP, l = dp(c, 8)))
        }
        if (trailing != null) {
            addView(trailing, lp(WRAP, WRAP, l = dp(c, 8)))
        }
        if (chevron) {
            addView(chevronIcon(c), lp(dp(c, 13), dp(c, 13), l = dp(c, 8)))
        }
        if (onClick != null) {
            background = ripple(shape(Color.TRANSPARENT, 0f), 0f)
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }
    }

    fun switchRow(c: Context, title: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout =
        listRow(c, title, trailing = iosSwitch(c, checked, onChange))

    /** Eski ad: başlık + alt başlık + ok. */
    @Suppress("UNUSED_PARAMETER")
    fun iosGroupedRow(c: Context, title: String, subtitle: String, showDivider: Boolean, onClick: () -> Unit): View =
        listRow(c, title, subtitle = subtitle, chevron = true, onClick = onClick)

    /** Seçili satırda mavi onay işareti gösteren seçim satırı. */
    fun checkRow(c: Context, title: String, selected: Boolean, onClick: () -> Unit): LinearLayout {
        val check = icon(c, R.drawable.ic_check, 18, primary(c)).apply {
            visibility = if (selected) View.VISIBLE else View.INVISIBLE
        }
        return listRow(c, title, trailing = check, onClick = onClick)
    }

    /** İçerik yokken gösterilen boş durum (SF sembolü + başlık + açıklama). */
    fun emptyState(c: Context, iconRes: Int, title: String, message: String): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(c, 32), dp(c, 72), dp(c, 32), dp(c, 32))
            addView(icon(c, iconRes, 56, tertiaryClr(c)))
            addView(
                text(c, title, 22f, textClr(c), bold = true).apply { gravity = Gravity.CENTER },
                lp(WRAP, WRAP, t = dp(c, 16))
            )
            addView(
                text(c, message, 15f, mutedClr(c)).apply { gravity = Gravity.CENTER },
                lp(WRAP, WRAP, t = dp(c, 6))
            )
        }

    fun iosLargeTitle(c: Context, title: String): TextView =
        text(c, title, 34f, textClr(c), bold = true)

    /** Eski üst başlık (artık kullanılmıyor; geri uyumluluk için duruyor). */
    fun header(c: Context, title: String, leading: View?, trailing: View?): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(c, 44)
            val size = dp(c, 40)
            if (leading != null) addView(leading, lp(size, size))
            else if (trailing != null) addView(View(c), lp(size, size))
            val titleView = text(c, title, 17f, textClr(c), semi = true).apply { gravity = Gravity.CENTER }
            addView(titleView, lp(0, WRAP, 1f))
            if (trailing != null) addView(trailing, lp(size, size))
            else if (leading != null) addView(View(c), lp(size, size))
        }

    // ------------------------------------------------------------------
    // Sayfa iskeleti: büyük başlık + kaydırınca küçülen başlık + tab bar
    // ------------------------------------------------------------------

    data class NavItem(val title: String, val iconRes: Int)

    class Screen(
        /** setContentView'e verilecek kök. */
        val root: FrameLayout,
        /** Tab bar hariç sayfa (geçiş animasyonu bunun üzerinde). */
        val page: FrameLayout,
        /** Büyük başlıktan sonra görünümlerin eklendiği kaydırılan içerik. */
        val content: LinearLayout,
        val scroll: ScrollView,
        val navBar: View
    )

    /** [titleIcon] verilirse büyük başlığın solunda (mavi tonlu) o simge gösterilir. */
    fun screen(activity: AppCompatActivity, title: String, tabIndex: Int, titleIcon: Int? = null, onTab: (Int) -> Unit): Screen {
        val c: Context = activity
        val navH = dp(c, 44)

        val content = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 16), dp(c, 4), dp(c, 16), dp(c, 128))
        }
        val largeTitle = iosLargeTitle(c, title)
        val titleBlock: View = if (titleIcon != null) {
            LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(icon(c, titleIcon, 32, primary(c)), lp(dp(c, 32), dp(c, 32), r = dp(c, 10)))
                addView(largeTitle, lp(WRAP, WRAP))
            }
        } else largeTitle
        content.addView(titleBlock, lp(MATCH, WRAP, l = dp(c, 4), t = 0, b = dp(c, 12)))

        val scroll = ScrollView(c).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(content, FrameLayout.LayoutParams(MATCH, WRAP))
        }

        // Kaydırınca beliren satır içi başlık çubuğu
        val barBg = View(c).apply {
            setBackgroundColor(bg(c))
            alpha = 0f
        }
        val inlineTitle = text(c, title, 17f, textClr(c), semi = true).apply { alpha = 0f }
        val barLine = View(c).apply {
            setBackgroundColor(line(c))
            alpha = 0f
        }
        val bar = FrameLayout(c).apply {
            addView(barBg, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(inlineTitle, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            addView(barLine, FrameLayout.LayoutParams(MATCH, hairline(c), Gravity.BOTTOM))
        }

        val page = FrameLayout(c).apply {
            setBackgroundColor(bg(c))
            addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(bar, FrameLayout.LayoutParams(MATCH, navH))
        }

        val navItems = listOf(
            NavItem("İndir", R.drawable.ic_nav_download),
            NavItem("Geçmiş", R.drawable.ic_nav_history),
            NavItem("Ayarlar", R.drawable.ic_nav_settings)
        )
        val navBar = floatingNavBar(c, navItems, tabIndex, onTab, activity)
        val navParams = FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply {
            setMargins(dp(c, 20), 0, dp(c, 20), dp(c, 22))
        }

        val handler = Handler(Looper.getMainLooper())
        val showBar = Runnable {
            navBar.animate().translationY(0f).alpha(1f).setDuration(250).start()
        }
        scroll.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            val p = ((scrollY - dp(c, 14)).toFloat() / dp(c, 20)).coerceIn(0f, 1f)
            barBg.alpha = p
            barLine.alpha = p
            inlineTitle.alpha = p

            handler.removeCallbacks(showBar)
            handler.postDelayed(showBar, 400)
            if (scrollY > oldScrollY + 8) {
                navBar.animate()
                    .translationY(navBar.height.toFloat() + dp(c, 40))
                    .alpha(0f)
                    .setDuration(250)
                    .start()
            } else if (scrollY < oldScrollY - 8) {
                navBar.animate().translationY(0f).alpha(1f).setDuration(200).start()
            }
        }

        val root = FrameLayout(c).apply {
            setBackgroundColor(bg(c))
            addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(navBar, navParams)
        }
        return Screen(root, page, content, scroll, navBar)
    }

    /** Son görünen sekme: sayfalar arası geçişte seçili kapsülün nereden kayacağını bilmek için. */
    private var lastNavIndex = -1

    /**
     * Yüzen kapsül tab bar (iOS 26 / Apple Music gibi): ikon + etiket, seçili sekmenin arkasında gri kapsül.
     * Sekmeler ayrı Activity olduğundan kapsül, yeni sayfa açılınca önceki sekmenin yerinden başlayıp
     * yeni sekmeye kayar. Bunun için [owner] (Activity) verilmeli; her ON_RESUME'da konum eşitlenir.
     */
    fun floatingNavBar(
        c: Context,
        items: List<NavItem>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit,
        owner: androidx.lifecycle.LifecycleOwner? = null
    ): FrameLayout {
        val active = primary(c)
        // Apple Music gibi: seçili olmayan sekmeler soluk gri değil, normal metin rengine yakın
        val inactive = pick(c, "#2C2C2E", "#F2F2F7")
        val capsuleR = dp(c, 999).toFloat()
        val n = items.size
        val pad = dp(c, 4)
        val cellH = dp(c, 56)

        val bar = FrameLayout(c).apply {
            setPadding(pad, pad, pad, pad)
            background = shape(cardBg(c), capsuleR, line(c), hairline(c))
            elevation = dp(c, 10).toFloat()
        }
        // Seçili sekmenin arkasındaki kayan kapsül (hücrelerin altında durur)
        val indicator = View(c).apply { background = shape(fillStrong(c), capsuleR) }
        bar.addView(indicator, FrameLayout.LayoutParams(0, cellH, Gravity.START or Gravity.CENTER_VERTICAL))

        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(row, FrameLayout.LayoutParams(MATCH, WRAP))

        val icons = ArrayList<ImageView>()
        val labels = ArrayList<TextView>()
        items.forEachIndexed { index, item ->
            val color = if (index == selectedIndex) active else inactive
            val cell = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = ripple(shape(Color.TRANSPARENT, capsuleR), capsuleR)
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (index != selectedIndex) onSelect(index)
                }
            }
            val ic = icon(c, item.iconRes, 26, color)
            val tv = text(c, item.title, 11f, color, bold = true).apply { maxLines = 1 }
            icons.add(ic)
            labels.add(tv)
            cell.addView(ic)
            cell.addView(tv, lp(WRAP, WRAP, t = dp(c, 2)))
            row.addView(cell, LinearLayout.LayoutParams(0, cellH, 1f))
        }

        fun setColor(i: Int, color: Int) {
            icons[i].imageTintList = ColorStateList.valueOf(color)
            labels[i].setTextColor(color)
        }

        var pending = true
        var lastW = 0
        fun sync() {
            if (bar.width == 0) { pending = true; return }
            pending = false
            val w = (bar.width - 2 * pad).toFloat() / n
            val lpI = indicator.layoutParams
            if (lpI.width != w.toInt()) {
                lpI.width = w.toInt()
                indicator.layoutParams = lpI
            }
            val to = selectedIndex * w
            val from = lastNavIndex
            lastNavIndex = selectedIndex
            indicator.animate().cancel()
            if (from in 0 until n && from != selectedIndex) {
                // Önceki sekmeden yenisine: kapsül yaylanarak kayar, renkler yumuşakça geçer
                indicator.translationX = from * w
                setColor(from, active)
                setColor(selectedIndex, inactive)
                indicator.animate()
                    .translationX(to)
                    .setDuration(420)
                    .setInterpolator(android.view.animation.OvershootInterpolator(0.9f))
                    .start()
                val eval = ArgbEvaluator()
                ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 260
                    interpolator = DecelerateInterpolator()
                    addUpdateListener {
                        val f = it.animatedValue as Float
                        setColor(from, eval.evaluate(f, active, inactive) as Int)
                        setColor(selectedIndex, eval.evaluate(f, inactive, active) as Int)
                    }
                    start()
                }
            } else {
                indicator.translationX = to
            }
        }

        bar.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val w = r - l
            if (pending || w != lastW) {
                lastW = w
                sync()
            }
        }
        owner?.lifecycle?.addObserver(androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) sync()
        })
        return bar
    }

    // ------------------------------------------------------------------
    // Sheet / Alert / Menü
    // ------------------------------------------------------------------

    /**
     * Ortada açılan iOS kartı: başlık, sağda kapat (✕) düğmesi. Dışına dokununca da kapanır.
     * [build] içinde gövdeye görünüm eklenir; sheet'i çağıran taraf `show()` der.
     */
    fun sheet(
        c: Context,
        title: String,
        trailing: View? = null,
        build: (body: LinearLayout, dismiss: () -> Unit) -> Unit
    ): Dialog {
        val dialog = Dialog(c)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val body = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 20), dp(c, 18), dp(c, 20), dp(c, 20))
            background = shape(sheetBg(c), dp(c, 34).toFloat())
        }

        val close = FrameLayout(c).apply {
            background = ripple(shape(fillStrong(c), dp(c, 999).toFloat()), dp(c, 999).toFloat())
            isClickable = true
            contentDescription = "Kapat"
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                dialog.dismiss()
            }
            addView(
                icon(c, R.drawable.ic_xmark, 13, mutedClr(c)),
                FrameLayout.LayoutParams(dp(c, 13), dp(c, 13), Gravity.CENTER)
            )
        }
        val header = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text(c, title, 20f, textClr(c), bold = true), lp(0, WRAP, 1f))
            if (trailing != null) addView(trailing, lp(WRAP, WRAP, r = dp(c, 10)))
            addView(close, lp(dp(c, 32), dp(c, 32)))
        }
        val top = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(header, lp(MATCH, WRAP, b = dp(c, 14)))
        }
        body.addView(top, lp(MATCH, WRAP))

        build(body) { dialog.dismiss() }

        val outer = FrameLayout(c).apply {
            addView(body, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        dialog.setContentView(outer)
        val cardW = minOf(c.resources.displayMetrics.widthPixels - dp(c, 32), dp(c, 420))
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(cardW, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
            setWindowAnimations(R.style.AlertAnimation)
            setDimAmount(0.4f)
        }
        return dialog
    }

    /**
     * Ortada iOS uyarısı (alert): başlık, ileti, yan yana iki kapsül buton.
     * [content] ile iletinin altına ek görünüm eklenebilir.
     */
    fun alert(
        c: Context,
        title: String,
        message: String?,
        confirmText: String,
        destructive: Boolean = false,
        cancelText: String = "Vazgeç",
        content: ((LinearLayout) -> Unit)? = null,
        onConfirm: () -> Unit
    ): Dialog {
        val dialog = Dialog(c)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val body = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 20), dp(c, 22), dp(c, 20), dp(c, 16))
            background = shape(alertBg(c), dp(c, 34).toFloat())
        }
        body.addView(
            text(c, title, 17f, textClr(c), semi = true).apply { gravity = Gravity.CENTER },
            lp(MATCH, WRAP)
        )
        if (!message.isNullOrEmpty()) {
            body.addView(
                text(c, message, 13f, textClr(c)).apply { gravity = Gravity.CENTER },
                lp(MATCH, WRAP, t = dp(c, 4))
            )
        }
        content?.invoke(body)

        val cancelBtn = button(c, cancelText, Kind.TONAL, 44) { dialog.dismiss() }
        val confirmBtn = button(c, confirmText, Kind.FILLED, 44) {
            dialog.dismiss()
            onConfirm()
        }
        if (destructive) {
            val r = dp(c, 999).toFloat()
            confirmBtn.background = ripple(shape(err(c), r), r)
        }
        val row = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(cancelBtn, lp(0, WRAP, 1f, r = dp(c, 4)))
            addView(confirmBtn, lp(0, WRAP, 1f, l = dp(c, 4)))
        }
        body.addView(row, lp(MATCH, WRAP, t = dp(c, 18)))

        dialog.setContentView(body)
        val w = minOf(c.resources.displayMetrics.widthPixels - dp(c, 48), dp(c, 320))
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
            setWindowAnimations(R.style.AlertAnimation)
            setDimAmount(0.4f)
        }
        return dialog
    }

    /** iOS bağlam menüsü: yuvarlak, seçili satırda onay işareti, satırlar arası ince çizgi. */
    fun showMenu(
        c: Context,
        anchor: View,
        options: List<Pair<String, String>>, // (etiket, değer)
        selected: String,
        onSelect: (String) -> Unit
    ) {
        val menuWidth = dp(c, 210)
        // Gölgenin kırpılmaması için menünün etrafında boşluk
        val padH = dp(c, 18)
        val padTop = dp(c, 8)
        val padBottom = dp(c, 36)

        val menu = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(pick(c, "#FFFFFF", "#2C2C2E"), dp(c, 26).toFloat(), line(c), hairline(c))
            setPadding(0, dp(c, 6), 0, dp(c, 6))
            elevation = dp(c, 12).toFloat()
            clipToOutline = true
        }
        val holder = FrameLayout(c).apply {
            setPadding(padH, padTop, padH, padBottom)
            clipToPadding = false
            clipChildren = false
            addView(menu, FrameLayout.LayoutParams(menuWidth, WRAP))
        }
        val popup = PopupWindow(holder, menuWidth + padH * 2, WRAP, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            animationStyle = android.R.style.Animation_Dialog
        }

        options.forEachIndexed { i, (label, value) ->
            if (i > 0) {
                menu.addView(
                    View(c).apply { setBackgroundColor(line(c)) },
                    lp(MATCH, hairline(c), l = dp(c, 48), r = dp(c, 16))
                )
            }
            val isSel = (value == selected)
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(c, 46)
                setPadding(dp(c, 16), 0, dp(c, 20), 0)
                background = ripple(shape(Color.TRANSPARENT, 0f), 0f)
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    popup.dismiss()
                    onSelect(value)
                }
            }
            val check = icon(c, R.drawable.ic_check, 16, textClr(c)).apply {
                visibility = if (isSel) View.VISIBLE else View.INVISIBLE
            }
            row.addView(check, lp(dp(c, 16), dp(c, 16), r = dp(c, 14)))
            row.addView(text(c, label, 17f, textClr(c)), lp(0, WRAP, 1f))
            menu.addView(row, lp(MATCH, WRAP))
        }
        // Menünün sağ kenarı bağlantı noktasının sağ kenarıyla hizalı kalsın
        popup.showAsDropDown(anchor, anchor.width - (menuWidth + padH * 2) + padH, -dp(c, 2))
    }

    // ------------------------------------------------------------------
    // Bildirim şeridi (Toast yerine): üstten süzülen kapsül
    // ------------------------------------------------------------------

    private val toastHandler = Handler(Looper.getMainLooper())
    private var toastWm: WindowManager? = null
    private var toastView: View? = null

    private fun removeToastNow() {
        toastHandler.removeCallbacksAndMessages(null)
        val v = toastView
        val wm = toastWm
        toastView = null
        toastWm = null
        if (v != null && wm != null) {
            try { wm.removeView(v) } catch (_: Throwable) {}
        }
    }

    private enum class ToastKind { SUCCESS, ERROR, INFO, UPDATE }

    /** Mesajın içeriğinden simge türünü tahmin eder (çağıran yerleri değiştirmeden tik/ünlem göstermek için). */
    private fun inferToastKind(m: String): ToastKind {
        val s = m.lowercase(java.util.Locale("tr", "TR"))
        val err = listOf("hata", "açılamadı", "kaydedilemedi", "paylaşılamadı", "bulunamadı", "okunamadı",
            "bağlanın", "zaten", "yok", "geçerli link", "başlatılamadı", "silinmiş")
        val ok = listOf("kaydedil", "silindi", "silin", "kopyaland", "sıraya", "temizlen", "başladı",
            "güncellen", "gömülecek", "inecek", "indirilecek")
        return when {
            s.contains("güncellemesi başlatıldı") -> ToastKind.UPDATE
            err.any { s.contains(it) } -> ToastKind.ERROR
            ok.any { s.contains(it) } -> ToastKind.SUCCESS
            else -> ToastKind.INFO
        }
    }

    private fun hideToast(holder: View, act: android.app.Activity) {
        holder.animate().cancel()
        holder.animate().alpha(0f).translationY(-dp(act, 40).toFloat()).setDuration(220)
            .withEndAction {
                if (toastView === holder) removeToastNow()
            }.start()
    }

    /**
     * iOS tarzı bildirim şeridi: üstten yaylanarak iner, solda simge (yeşil tik / kırmızı ünlem / mavi bilgi),
     * kalın başlık + gri alt metin. Dokununca ya da yukarı kaydırınca kapanır; yoksa kendiliğinden kaybolur.
     * Mesaj tek satırdır; `subtitle` verilirse altında gri ikinci satır çıkar.
     * Activity'nin ayrı penceresi olarak eklendiği için açık kartların (dialog) üzerinde de görünür.
     * Activity olmayan bir bağlamda (servis) sistem Toast'ına döner.
     */
    fun toast(c: Context, message: String, long: Boolean = false, subtitle: String? = null) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { toast(c, message, long, subtitle) }
            return
        }
        val act = c as? android.app.Activity
        if (act == null || act.isFinishing || act.isDestroyed) {
            android.widget.Toast.makeText(
                c, message,
                if (long) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }
        try {
            removeToastNow()
            val wm = act.windowManager
            val kind = inferToastKind(message)

            // Mesaj tek satır kalır; ikinci satır yalnızca `subtitle` açıkça verilirse gösterilir.
            val title = message
            val sub = subtitle

            val titleText = title
            val subText: String? = sub
            val maxTextW = act.resources.displayMetrics.widthPixels - dp(act, 140)
            val titleTv = text(act, titleText, 16f, textClr(act), semi = true).apply {
                maxLines = 2
                maxWidth = maxTextW
            }
            val col = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(titleTv, lp(WRAP, WRAP))
                if (!subText.isNullOrEmpty()) {
                    addView(
                        text(act, subText, 13f, mutedClr(act)).apply {
                            maxLines = 2
                            maxWidth = maxTextW
                        },
                        lp(WRAP, WRAP, t = dp(act, 1))
                    )
                }
            }

            val iconColor = when (kind) {
                ToastKind.SUCCESS -> okFill(act)
                ToastKind.ERROR -> err(act)
                ToastKind.INFO, ToastKind.UPDATE -> primary(act)
            }
            val iconRes = when (kind) {
                ToastKind.SUCCESS -> R.drawable.ic_check
                ToastKind.ERROR -> R.drawable.ic_exclaim
                ToastKind.INFO -> R.drawable.ic_info
                ToastKind.UPDATE -> R.drawable.ic_update
            }
            val iconSize = dp(act, 28)
            val iconCircle = FrameLayout(act).apply {
                background = GradientDrawable().apply {
                    this.shape = GradientDrawable.OVAL
                    setColor(iconColor)
                }
                addView(
                    icon(act, iconRes, 15, Color.WHITE),
                    FrameLayout.LayoutParams(dp(act, 15), dp(act, 15), Gravity.CENTER)
                )
            }

            val bubble = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(act, 14), dp(act, 12), dp(act, 22), dp(act, 12))
                background = shape(cardBg(act), dp(act, 28).toFloat(), line(act), hairline(act))
                elevation = dp(act, 8).toFloat()
                addView(iconCircle, lp(iconSize, iconSize, r = dp(act, 12)))
                addView(col, lp(WRAP, WRAP))
            }
            val holder = FrameLayout(act).apply {
                setPadding(dp(act, 12), dp(act, 4), dp(act, 12), dp(act, 18))
                clipToPadding = false
                clipChildren = false
                alpha = 0f
                addView(bubble, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_HORIZONTAL))
            }
            val top = ViewCompat.getRootWindowInsets(act.window.decorView)
                ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top
                ?: run {
                    // Pencere henüz yerleşmemişse (ör. şeffaf paylaşım ekranı) sistem değerini oku
                    val resId = act.resources.getIdentifier("status_bar_height", "dimen", "android")
                    if (resId > 0) act.resources.getDimensionPixelSize(resId) else dp(act, 28)
                }
            val params = WindowManager.LayoutParams(
                WRAP, WRAP,
                WindowManager.LayoutParams.TYPE_APPLICATION,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = top
                windowAnimations = 0
            }
            wm.addView(holder, params)
            toastWm = wm
            toastView = holder

            val autoHide = Runnable { hideToast(holder, act) }
            val showMs = if (long) 3600L else 2300L

            // Yaylanarak iniş
            holder.translationY = -dp(act, 56).toFloat()
            holder.animate().alpha(1f).translationY(0f).setDuration(420)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.15f)).start()
            toastHandler.postDelayed(autoHide, showMs)

            // Dokun: kapat. Yukarı kaydır: kapat. Aşağı çekme hafif direnç gösterir.
            var startY = 0f
            holder.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startY = ev.rawY
                        toastHandler.removeCallbacks(autoHide)
                        v.animate().cancel()
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dy = ev.rawY - startY
                        v.translationY = if (dy < 0f) dy else dy * 0.2f
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val dy = ev.rawY - startY
                        if (dy < -dp(act, 18) || Math.abs(dy) < dp(act, 4)) {
                            hideToast(v, act)
                        } else {
                            v.animate().translationY(0f).setDuration(260)
                                .setInterpolator(android.view.animation.OvershootInterpolator(1.1f)).start()
                            toastHandler.postDelayed(autoHide, 1200L)
                        }
                        true
                    }
                    else -> false
                }
            }
        } catch (_: Throwable) {
            android.widget.Toast.makeText(
                c, message,
                if (long) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }

    /** İndirme başlamadan önce engel var mı? (Wi-Fi kısıtı, zaten süren indirme.) Yoksa null. */
    fun downloadBlockReason(c: Context, url: String): String? {
        if (Store.wifiOnly(c) && Store.isMetered(c)) {
            return "Yalnızca Wi-Fi'da indir açık: Wi-Fi'a bağlanın"
        }
        val n = DownloadService.normalizeUrl(url)
        if (DownloadService.activeDownloads.values.any { DownloadService.normalizeUrl(it.url) == n }) {
            return "Bu indirme zaten devam ediyor"
        }
        return null
    }

    // ------------------------------------------------------------------
    // Anahtar (switch) ve ilerleme çubuğu kurucuları
    // ------------------------------------------------------------------

    /** iOS 26 açma/kapama düğmesi. Dinleyici yalnızca kullanıcı dokunuşunda çağrılır. */
    fun iosSwitch(c: Context, checked: Boolean, onChange: (Boolean) -> Unit): IosSwitch =
        IosSwitch(c).apply {
            isChecked = checked
            setOnCheckedChangeListener(onChange)
        }
}

/**
 * iOS tarzı ince ilerleme çubuğu (yuvarlak uçlu). Belirsiz modda soldan sağa kayan parça gösterir.
 * `progress` (0-100) ve `isIndeterminate` özellikleri ProgressBar ile aynı adı taşır.
 */
class IosProgressBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val rect = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.fillStrong(context) }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.primary(context) }
    private var phase = 0f
    private var anim: ValueAnimator? = null

    var progress: Int = 0
        set(value) {
            field = value.coerceIn(0, 100)
            invalidate()
        }

    var isIndeterminate: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (value) startAnim() else stopAnim()
            invalidate()
        }

    private fun startAnim() {
        if (!isAttachedToWindow || anim != null) return
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1300
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopAnim() {
        anim?.cancel()
        anim = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (isIndeterminate) startAnim()
    }

    override fun onDetachedFromWindow() {
        stopAnim()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize((100f * density).toInt(), widthMeasureSpec),
            resolveSize((4f * density).toInt(), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, trackPaint)

        if (isIndeterminate) {
            val segW = w * 0.35f
            val left = (w + segW) * phase - segW
            rect.set(maxOf(0f, left), 0f, minOf(w, left + segW), h)
        } else {
            rect.set(0f, 0f, w * progress / 100f, h)
        }
        if (rect.width() > 0f) canvas.drawRoundRect(rect, r, r, fillPaint)
    }
}

/**
 * iOS 26 tarzı açma/kapama düğmesi (kendi çizen View).
 *
 * Animasyon (iOS 26 "liquid glass" davranışı, iPhone kayıtlarına göre ayarlı):
 *  1) Basınca kulp büyür, izden taşar ve saydam cama dönüşür (altındaki iz rengi görünür)
 *  2) Bırakınca kulp diğer uca kayar; öndeki kenar hızlı, arkadaki kenar geriden gelir (sıvı gibi uzar)
 *  3) Varınca cam kulp tekrar opak beyaza döner ve normal boyuna iner
 * İz rengi (gri -> #34C759) öndeki kenarı izler.
 *
 *   val sw = Ui.iosSwitch(context, checked = true) { checked -> ... }
 *   sw.isChecked = false   // koddan ayarlama animasyonsuzdur ve dinleyiciyi TETİKLEMEZ
 */
class IosSwitch @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private fun px(v: Float): Float = v * density

    // ---- Ölçüler (dp) ----
    private val trackW = px(66f)
    private val trackH = px(30f)
    private val viewH = px(44f)            // basılı kulp izden taşar; görünüm izden yüksektir
    private val margin = px(2.5f)
    private val thumbW = px(40f)
    private val thumbWPressed = px(58f)   // iPhone'da cam kulp izin ~%90'ı kadar
    private val thumbH = trackH - 2f * margin
    private val thumbHPressed = px(37f)

    // ---- Süreler (ms) ve eğriler: hissi buradan ayarla ----
    private val moveMs = 400L              // kayma süresi
    private val pressMs = 140L             // basınca büyüme / camlaşma
    private val sizeBackDelayMs = 80L      // bırakınca boyun küçülmeye başlaması
    private val sizeBackMs = 280L
    private val glassBackDelayMs = 150L    // camın opak beyaza dönmeye başlaması
    private val glassBackMs = 230L
    private val easeOut = PathInterpolator(0.2f, 0.9f, 0.25f, 1f)
    private val leadEase = PathInterpolator(0.2f, 0.8f, 0.3f, 1f)     // öndeki kenar
    private val trailEase = PathInterpolator(0.3f, 0.15f, 0.2f, 1f)   // arkadaki kenar

    private val onColor = Color.parseColor("#34C759")
    private val offColorDark = Color.parseColor("#39393D")
    private val offColorLight = Color.parseColor("#E9E9EA")

    private val evaluator = ArgbEvaluator()
    private val rect = RectF()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        setShadowLayer(px(2f), 0f, px(1f), Color.argb(60, 0, 0, 0))
    }
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = px(0.8f)
        color = Color.argb(46, 0, 0, 0)
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = px(1.4f)
        color = Color.WHITE
    }

    private var checkedState = false
    private var tL = 0f        // kulbun SOL kenarının ilerlemesi (0 = kapalı uç, 1 = açık uç)
    private var tR = 0f        // kulbun SAĞ kenarının ilerlemesi
    private var colorP = 0f    // iz rengi: 0 = kapalı, 1 = açık
    private var press = 0f     // kulp boyutu: 0 = normal, 1 = büyük
    private var glass = 0f     // kulp saydamlığı: 0 = opak beyaz, 1 = cam

    private var moveAnim: ValueAnimator? = null
    private var sizeAnim: ValueAnimator? = null
    private var glassAnim: ValueAnimator? = null
    private var listener: ((Boolean) -> Unit)? = null

    init {
        isClickable = true
        isFocusable = true
        // setShadowLayer yazılım katmanı ister
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    /** Koddan ayarlama: animasyonsuz, dinleyiciyi çağırmaz. */
    var isChecked: Boolean
        get() = checkedState
        set(value) {
            checkedState = value
            moveAnim?.cancel()
            val p = if (value) 1f else 0f
            tL = p
            tR = p
            colorP = p
            invalidate()
        }

    /** Dinleyici yalnızca kullanıcı dokunuşunda çağrılır. */
    fun setOnCheckedChangeListener(l: ((Boolean) -> Unit)?) {
        listener = l
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.4f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(trackW.toInt(), viewH.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()

        // İz (dikeyde ortalı)
        val off = if (Ui.isDark(context)) offColorDark else offColorLight
        trackPaint.color = evaluator.evaluate(colorP, off, onColor) as Int
        val trackTop = (h - trackH) / 2f
        rect.set(0f, trackTop, w, trackTop + trackH)
        canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, trackPaint)

        // Kulp: sol ve sağ kenar ayrı ilerler (sıvı uzama etkisi)
        val extra = (thumbWPressed - thumbW) * press
        val minL = margin
        val maxL = w - margin - thumbW
        val left = minL + (maxL - minL) * tL - extra * tL
        val right = minL + thumbW + (maxL - minL) * tR + extra * (1f - tR)
        val th = thumbH + (thumbHPressed - thumbH) * press
        val top = h / 2f - th / 2f
        val bottom = top + th
        val r = th / 2f
        rect.set(left, top, right, bottom)

        // Dolgu: cam iken neredeyse tamamen saydamlaşır, alttaki iz rengi görünür.
        // Gölge de camken kaybolur; yoksa saydam dolgunun altından koyu leke gibi görünür.
        thumbPaint.setShadowLayer(px(2f), 0f, px(1f), Color.argb((60f * (1f - glass)).toInt(), 0, 0, 0))
        thumbPaint.alpha = (255f - 215f * glass).toInt()
        canvas.drawRoundRect(rect, r, r, thumbPaint)

        // Cam parlaması (üstte parlak, altta hafif)
        if (glass > 0.01f) {
            glassPaint.shader = LinearGradient(
                0f, top, 0f, bottom,
                intArrayOf(
                    Color.argb((110f * glass).toInt(), 255, 255, 255),
                    Color.argb(0, 255, 255, 255),
                    Color.argb(0, 255, 255, 255),
                    Color.argb((190f * glass).toInt(), 255, 255, 255)
                ),
                floatArrayOf(0f, 0.35f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, r, r, glassPaint)
        }

        // İnce dış çizgi + camken parlak iç kenar
        strokePaint.color = Color.argb((46f + 50f * glass).toInt(), 0, 0, 0)
        canvas.drawRoundRect(rect, r, r, strokePaint)
        if (glass > 0.01f) {
            rimPaint.alpha = (200f * glass).toInt()
            val inset = px(0.7f)
            rect.inset(inset, inset)
            canvas.drawRoundRect(rect, r - inset, r - inset, rimPaint)
        }
    }

    private fun animateSize(target: Float, delay: Long, duration: Long) {
        sizeAnim?.cancel()
        sizeAnim = ValueAnimator.ofFloat(press, target).apply {
            this.duration = duration
            startDelay = delay
            interpolator = easeOut
            addUpdateListener {
                press = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun animateGlass(target: Float, delay: Long, duration: Long) {
        glassAnim?.cancel()
        glassAnim = ValueAnimator.ofFloat(glass, target).apply {
            this.duration = duration
            startDelay = delay
            interpolator = easeOut
            addUpdateListener {
                glass = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun animateMove(forward: Boolean) {
        moveAnim?.cancel()
        val startL = tL
        val startR = tR
        val target = if (forward) 1f else 0f
        moveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = moveMs
            interpolator = LinearInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                val lead = leadEase.getInterpolation(t)
                val trail = trailEase.getInterpolation(t)
                if (forward) {
                    tR = startR + (target - startR) * lead
                    tL = startL + (target - startL) * trail
                    colorP = tR
                } else {
                    tL = startL + (target - startL) * lead
                    tR = startR + (target - startR) * trail
                    colorP = tL
                }
                invalidate()
            }
            start()
        }
    }

    /** Parmak kalkınca: değiştiyse cam, kayma bitene doğru opak beyaza döner; değişmediyse hemen geri döner. */
    private fun release(toggled: Boolean) {
        if (toggled) {
            animateSize(0f, sizeBackDelayMs, sizeBackMs)
            animateGlass(0f, glassBackDelayMs, glassBackMs)
        } else {
            animateSize(0f, 0L, 160L)
            animateGlass(0f, 0L, 160L)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // ScrollView içinde dikey kaydırma bizi iptal etmesin
                parent?.requestDisallowInterceptTouchEvent(true)
                animateSize(1f, 0L, pressMs)
                animateGlass(1f, 0L, pressMs)
            }
            MotionEvent.ACTION_UP -> {
                val inside = event.x >= 0f && event.x <= width && event.y >= 0f && event.y <= height
                release(inside)
                if (inside) performClick()
            }
            MotionEvent.ACTION_CANCEL -> release(false)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        checkedState = !checkedState
        animateMove(checkedState)
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        listener?.invoke(checkedState)
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.Switch"
        info.isCheckable = true
        info.isChecked = checkedState
    }

    override fun onDetachedFromWindow() {
        moveAnim?.cancel()
        sizeAnim?.cancel()
        glassAnim?.cancel()
        super.onDetachedFromWindow()
    }
}
