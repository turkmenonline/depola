# Depola

Paylaştığın ya da yapıştırdığın linkten (Instagram, TikTok, YouTube, X, Reddit, Pinterest vb.) video, fotoğraf ve müzik indirip galeriye kaydeden Android uygulaması. İndirme işini [yt-dlp](https://github.com/yt-dlp/yt-dlp) ve [gallery-dl](https://github.com/mikf/gallery-dl) yapar (Chaquopy ile uygulamanın içinde çalışır). Arayüz iOS 26 görünümündedir.

- Android 10+ (minSdk 29), yalnızca `arm64-v8a`
- Kotlin + Python 3.13 (Chaquopy)

## Derleme
1. Android Studio ve bilgisayarda **Python 3.13** kurulu olmalı (Chaquopy aynı sürümü arar). Gerekirse `local.properties` içine `python.path=<python yolu>` yaz.
2. `./gradlew assembleDebug`
3. APK: `app/build/outputs/apk/debug/`

GitHub Actions her push'ta debug APK üretir (Actions → Artifacts).

## Sorumluluk reddi
Bu uygulama yalnızca **kişisel kullanım** içindir. Başkasının içeriğini indirmek telif hakkına ve ilgili sitelerin kullanım şartlarına aykırı olabilir; hangi içeriği indirdiğinden ve nasıl kullandığından sen sorumlusun. Proje; Instagram, TikTok, YouTube, X, Reddit, Pinterest ya da Apple ile bağlantılı veya onlar tarafından onaylanmış değildir. Marka adları ve simgeleri ilgili sahiplerine aittir.

## Üçüncü taraf bileşenler
Ayrıntı için [THIRD_PARTY.md](THIRD_PARTY.md).

## Lisans
[GNU GPL v3](LICENSE). Kullanılan bileşenlerin lisansları için [THIRD_PARTY.md](THIRD_PARTY.md).
