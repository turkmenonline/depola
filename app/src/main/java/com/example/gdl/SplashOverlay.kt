package com.example.gdl

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView

/**
 * Soğuk açılışta (uygulama simgesine dokunulunca) bir kez oynayan açılış animasyonu.
 *
 * Depo kendini kurar: çatı iner, kolonlar yükselir, kepenk aşağı iner, sprey ok çizilir,
 * boya damlaları akar, "Depola" yazısı belirir; sonra animasyon büyüyerek solar ve uygulama görünür.
 * Katmanlar `ic_splash_*.xml` (simgenin parçaları). Toplam ≈ 1,2 sn; solma başlayınca dokunuşlar alttaki ekrana geçer, dokununca hemen atlanır.
 * Sistem animasyonları kapalıysa hiç gösterilmez.
 */
object SplashOverlay {
    private var played = false
    private val BG = Color.parseColor("#228AF8") // values/colors.xml: splash_blue ile aynı
    private const val EXIT_AT = 1550L

    /** Tüm zamanlamaların ölçeği: tasarım 1,9 sn'lik değerlerle yazıldı, gerçek süre ≈ 1,2 sn. */
    private const val SPEED = 0.62f
    private fun ms(v: Long): Long = (v * SPEED).toLong()

    /** Yalnızca launcher'dan ilk açılışta; sekme geçişlerinde, bildirimden ve yeniden oluşturmada değil. */
    fun shouldPlay(a: Activity, saved: Bundle?): Boolean {
        if (played || saved != null) return false
        if (!Store.splashEnabled(a)) return false
        if (!ValueAnimator.areAnimatorsEnabled()) return false
        val i = a.intent ?: return false
        return i.action == Intent.ACTION_MAIN && i.hasCategory(Intent.CATEGORY_LAUNCHER)
    }

    fun play(a: Activity) {
        played = true
        fun dp(v: Int) = Ui.dp(a, v)

        val size = minOf(dp(300), (a.resources.displayMetrics.widthPixels * 0.9f).toInt())
        val k = size / 108f
        // Simgedeki grup dönüşümü: ölçek 0.76 (54,55) etrafında, y -1
        fun gy(y: Float) = (55f + 0.76f * (y - 55f) - 1f) * k

        val root = FrameLayout(a).apply {
            setBackgroundColor(BG)
            isClickable = true // alttaki ekrana dokunuş geçmesin
        }
        // Zemin: düz maviden simge zemininin dikey geçişine yumuşakça açılır (sistem açılış ekranıyla renk atlaması olmasın)
        val glow = View(a).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#3AA8FF"), Color.parseColor("#0A6CF0"))
            )
            alpha = 0f
        }
        root.addView(glow, FrameLayout.LayoutParams(-1, -1))

        // Logo kabı (çıkışta büyüyüp solar); görsel merkez yazıya yer açmak için biraz yukarıda
        val logo = FrameLayout(a)
        fun layer(res: Int) = ImageView(a).apply {
            setImageResource(res)
            scaleType = ImageView.ScaleType.FIT_XY
        }.also { logo.addView(it, FrameLayout.LayoutParams(size, size)) }

        val roof = layer(R.drawable.ic_splash_roof)
        val columns = layer(R.drawable.ic_splash_columns)
        val shutter = layer(R.drawable.ic_splash_shutter)
        val arrow = layer(R.drawable.ic_splash_arrow)
        val drips = layer(R.drawable.ic_splash_drips)
        val word = TextView(a).apply {
            text = "Depola"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Ui.font(a, bold = true) // uygulamanın kendi yazı tipi (Inter)
            letterSpacing = 0.04f
            gravity = Gravity.CENTER
        }
        logo.addView(
            word,
            FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = (gy(86f)).toInt()
            }
        )
        root.addView(
            logo,
            FrameLayout.LayoutParams(size, size, Gravity.CENTER).apply { bottomMargin = dp(40) }
        )

        // Başlangıç durumları (hiçbir parça animasyondan önce görünmesin)
        roof.alpha = 0f
        columns.alpha = 0f
        arrow.alpha = 0f
        drips.alpha = 0f
        word.alpha = 0f
        val shutterTop = gy(34f).toInt()
        val shutterBottom = gy(84f).toInt() + 1
        shutter.clipBounds = Rect(0, 0, size, shutterTop)
        columns.pivotX = size / 2f
        columns.pivotY = gy(84f)
        columns.scaleY = 0f
        roof.pivotX = size / 2f
        roof.pivotY = gy(30f)
        arrow.pivotX = size / 2f
        arrow.pivotY = gy(62f)

        fun anim(v: View, prop: android.util.Property<View, Float>, from: Float, to: Float, delay: Long, dur: Long,
                 interp: android.animation.TimeInterpolator = DecelerateInterpolator()): ObjectAnimator =
            ObjectAnimator.ofFloat(v, prop, from, to).apply {
                startDelay = ms(delay); duration = ms(dur); interpolator = interp
            }

        val list = mutableListOf<Animator>()
        list += anim(glow, View.ALPHA, 0f, 1f, 0, 650)

        // 1) Çatı yukarıdan iner
        list += anim(roof, View.ALPHA, 0f, 1f, 100, 220)
        list += anim(roof, View.TRANSLATION_Y, -size * 0.16f, 0f, 100, 400, DecelerateInterpolator(2f))
        list += anim(roof, View.SCALE_X, 0.7f, 1f, 100, 400, DecelerateInterpolator(2f))

        // 2) Kolonlar aşağıdan yükselir
        list += anim(columns, View.ALPHA, 0f, 1f, 260, 120)
        list += anim(columns, View.SCALE_Y, 0f, 1f, 260, 360, DecelerateInterpolator(2f))

        // 3) Kepenk yukarıdan aşağı iner (kırpma sınırı büyür)
        list += ValueAnimator.ofFloat(0f, 1f).apply {
            startDelay = ms(560); duration = ms(460)
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                val p = it.animatedValue as Float
                shutter.clipBounds = Rect(0, 0, size, shutterTop + ((shutterBottom - shutterTop) * p).toInt())
            }
        }

        // 4) Sprey ok "sıkılır": küçükten büyüyüp yerine oturur
        list += anim(arrow, View.ALPHA, 0f, 1f, 930, 160)
        list += anim(arrow, View.SCALE_X, 0.3f, 1f, 930, 380, OvershootInterpolator(2.2f))
        list += anim(arrow, View.SCALE_Y, 0.3f, 1f, 930, 380, OvershootInterpolator(2.2f))
        list += anim(arrow, View.ROTATION, -14f, 0f, 930, 380, DecelerateInterpolator())

        // 5) Boya damlaları ve zerrecikler
        list += anim(drips, View.ALPHA, 0f, 1f, 1180, 260)
        list += anim(drips, View.TRANSLATION_Y, -dp(6).toFloat(), 0f, 1180, 320)

        // 6) Ad
        list += anim(word, View.ALPHA, 0f, 1f, 1120, 300)
        list += anim(word, View.TRANSLATION_Y, dp(10).toFloat(), 0f, 1120, 300)

        // 7) Çıkış: logo hafif büyüyerek, tüm kaplama solarak uygulamaya geçer
        list += anim(logo, View.SCALE_X, 1f, 1.12f, EXIT_AT, 350, AccelerateInterpolator())
        list += anim(logo, View.SCALE_Y, 1f, 1.12f, EXIT_AT, 350, AccelerateInterpolator())
        list += anim(root, View.ALPHA, 1f, 0f, EXIT_AT, 350, AccelerateInterpolator()).apply {
            // Solma başlar başlamaz katman dokunuşları tutmayı bırakır; uygulama hemen kullanılabilir
            addUpdateListener {
                if (root.isClickable) {
                    root.setOnClickListener(null)
                    root.isClickable = false
                }
            }
        }

        var finished = false
        fun finish() {
            if (finished) return
            finished = true
            (root.parent as? ViewGroup)?.removeView(root)
        }

        val set = AnimatorSet().apply {
            playTogether(list)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = finish()
            })
        }

        // Dokununca hemen geç
        root.setOnClickListener {
            if (finished) return@setOnClickListener
            set.removeAllListeners()
            set.cancel()
            root.setOnClickListener(null)
            root.isClickable = false
            root.animate().alpha(0f).setDuration(180).withEndAction { finish() }.start()
        }

        a.addContentView(root, ViewGroup.LayoutParams(-1, -1))
        set.start()
    }
}
