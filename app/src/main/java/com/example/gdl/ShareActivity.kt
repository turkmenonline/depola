package com.example.gdl

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * Başka bir uygulamadan (Instagram, TikTok vb.) "Paylaş" ile gelen linki alır ve indirmeyi başlatıp
 * hemen kapanır; ekranda hiçbir şey göstermez. Geri bildirim, iOS'taki gibi sistemin kendi
 * bildirimidir (indirme ilerleme bildirimi). Sadece hata durumunda kısa bir sistem uyarısı çıkar.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raw = intent?.dataString ?: intent?.getStringExtra(Intent.EXTRA_TEXT)
        val url = raw?.let { Regex("https?://\\S+").find(it)?.value }

        if (url == null) {
            Toast.makeText(applicationContext, "Geçerli bağlantı bulunamadı", Toast.LENGTH_SHORT).show()
        } else {
            val blocked = Ui.downloadBlockReason(this, url)
            if (blocked != null) {
                Toast.makeText(applicationContext, blocked, Toast.LENGTH_LONG).show()
            } else {
                val i = Intent(this, DownloadService::class.java).apply {
                    putExtra(DownloadService.EXTRA_URL, url)
                    // Müzik linki (YouTube Music vb.) Ayarlar > Müzik'teki biçimle müzik olarak iner
                    if (Store.musicAutoLinks(this@ShareActivity) && Store.isMusicLink(url)) {
                        putExtra("custom_quality", Store.autoMusicQuality(this@ShareActivity))
                    }
                }
                startForegroundService(i)
            }
        }
        finish()
    }
}
