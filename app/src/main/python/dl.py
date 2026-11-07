import ctypes
import html as _html
import re
import socket
import threading
import weakref
import contextlib
import importlib
import io
import json
import logging
import os
import shutil
import ssl
import subprocess
import sys
import tarfile
import time
import urllib.parse
import urllib.request
import zipfile

try:
    import certifi
    ca_bundle = certifi.where()
    os.environ["SSL_CERT_FILE"] = ca_bundle
    os.environ["REQUESTS_CA_BUNDLE"] = ca_bundle
    ssl._create_default_https_context = lambda: ssl.create_default_context(cafile=ca_bundle)
except Exception:
    try:
        ssl._create_default_https_context = ssl._create_unverified_context
    except Exception:
        pass

YT_FIRST = ("youtube.com", "youtu.be", "tiktok.com", "vimeo.com",
            "facebook.com", "fb.watch", "twitch.tv", "dailymotion.com")


class CancelledDownload(BaseException):
    pass


active_threads = {}  # task_id -> worker thread id
cancelled_ids = set()

_tl = threading.local()          # worker thread'in task_id'si
_socks = {}                      # task_id -> [weakref(socket), ...]
_socks_lock = threading.Lock()
_OrigSocket = socket.socket
_orig_wrap_socket = ssl.SSLContext.wrap_socket


def _register_sock(s):
    tid = getattr(_tl, "task_id", None)
    if not tid:
        return
    with _socks_lock:
        lst = _socks.setdefault(tid, [])
        if len(lst) > 64:
            lst[:] = [r for r in lst if r() is not None]
        lst.append(weakref.ref(s))


class _TrackedSocket(_OrigSocket):
    def __init__(self, *a, **kw):
        tid = getattr(_tl, "task_id", None)
        if tid and tid in cancelled_ids:
            raise CancelledDownload("Iptal edildi")
        _OrigSocket.__init__(self, *a, **kw)
        _register_sock(self)


def _tracked_wrap_socket(self, *a, **kw):
    tid = getattr(_tl, "task_id", None)
    if tid and tid in cancelled_ids:
        raise CancelledDownload("Iptal edildi")
    s = _orig_wrap_socket(self, *a, **kw)
    _register_sock(s)
    return s


socket.socket = _TrackedSocket
ssl.SSLContext.wrap_socket = _tracked_wrap_socket


def _kill_sockets(tid_str):
    """Bloklu recv() anında hata versin diye task'in soketlerini kapatır."""
    n = 0
    with _socks_lock:
        refs = list(_socks.get(tid_str, []))
    for r in refs:
        s = r()
        if s is None:
            continue
        try:
            if s.fileno() != -1:
                _OrigSocket.shutdown(s, socket.SHUT_RDWR)
                n += 1
        except Exception:
            pass
    return n


def _async_raise(tid):
    n = ctypes.pythonapi.PyThreadState_SetAsyncExc(
        ctypes.c_ulong(tid), ctypes.py_object(CancelledDownload))
    if n > 1:
        ctypes.pythonapi.PyThreadState_SetAsyncExc(ctypes.c_ulong(tid), None)
    return n


def cancel_task(task_id):
    tid_str = str(task_id)
    cancelled_ids.add(tid_str)
    killed = _kill_sockets(tid_str)
    tid = active_threads.get(tid_str)
    raised = _async_raise(tid) if tid else -1
    msg = "cancel_task id=%s sockets=%d async_exc=%s" % (tid_str, killed, raised)
    print(msg)
    return msg


class RateLimiter:
    def __init__(self, interval=0.5):
        self.interval = interval
        self.last_time = 0

    def check(self):
        now = time.time()
        if now - self.last_time >= self.interval:
            self.last_time = now
            return True
        return False


def _unload_module(mod_name):
    if mod_name in sys.modules:
        del sys.modules[mod_name]
    for k in list(sys.modules.keys()):
        if k.startswith(f"{mod_name}."):
            del sys.modules[k]


def setup_updates_path(updates_dir):
    if updates_dir and os.path.exists(updates_dir):
        if updates_dir in sys.path:
            sys.path.remove(updates_dir)
        sys.path.insert(0, updates_dir)


def get_yt_dlp_version(updates_dir=None):
    if updates_dir:
        setup_updates_path(updates_dir)
    try:
        import yt_dlp
        v = getattr(yt_dlp, "__version__", "bilinmiyor")
        if v == "bilinmiyor":
            try:
                from yt_dlp.version import __version__ as v2
                return v2
            except Exception:
                pass
        return v
    except Exception:
        return "bilinmiyor"


def get_gallery_dl_version(updates_dir=None):
    if updates_dir:
        setup_updates_path(updates_dir)
    try:
        import gallery_dl
        return getattr(gallery_dl, "__version__", "bilinmiyor")
    except Exception:
        return "bilinmiyor"


def get_versions(updates_dir=None):
    yt_ver = get_yt_dlp_version(updates_dir)
    gdl_ver = get_gallery_dl_version(updates_dir)
    return f"yt-dlp {yt_ver} • gallery-dl {gdl_ver}"


def get_curl_cffi_info():
    """curl_cffi yüklü mü, yt-dlp bunu (tarayıcı taklidi için) kullanabiliyor mu? Rapor satırı için."""
    try:
        import curl_cffi
        ver = getattr(curl_cffi, "__version__", "?")
    except Exception as e:
        return "curl_cffi yok (%s: %s)" % (type(e).__name__, str(e)[:120])
    try:
        from yt_dlp.dependencies import curl_cffi as _yt_cc
        used = "yt-dlp kullanıyor" if _yt_cc else "yt-dlp kullanamıyor"
    except Exception:
        used = "yt-dlp durumu bilinmiyor"
    return "curl_cffi %s (%s)" % (ver, used)


def get_versions_json(updates_dir=None):
    yt_ver = get_yt_dlp_version(updates_dir)
    gdl_ver = get_gallery_dl_version(updates_dir)
    return json.dumps({"yt_dlp": yt_ver, "gallery_dl": gdl_ver})


def _ffmpeg_usable(path, lib_dir=""):
    """ffmpeg gerçekten çalışıyor mu? (dosya var diye çalışır demek değil)"""
    if not path or not os.path.exists(path):
        return False, "dosya yok"
    try:
        os.chmod(path, 0o755)
    except Exception:
        pass
    try:
        # ffmpeg'in yanındaki .so kütüphanelerini (libavcodec vb.) bulabilsin
        dirs = [os.path.dirname(os.path.abspath(path))]
        if lib_dir and os.path.isdir(lib_dir):
            dirs.insert(0, lib_dir)
        old_ld = os.environ.get("LD_LIBRARY_PATH", "")
        cur = old_ld.split(":") if old_ld else []
        for d in reversed(dirs):
            if d not in cur:
                cur.insert(0, d)
        os.environ["LD_LIBRARY_PATH"] = ":".join(cur)
        r = subprocess.run([path, "-version"], capture_output=True, timeout=10,
                           env=os.environ.copy())
        if r.returncode == 0:
            return True, ""
        err = (r.stderr or b"").decode(errors="ignore")[:200]
        return False, "çıkış kodu %s: %s" % (r.returncode, err)
    except Exception as e:
        return False, "%s: %s" % (type(e).__name__, e)


def _create_ssl_context():
    ctx = ssl.create_default_context()
    try:
        import certifi
        ctx.load_verify_locations(cafile=certifi.where())
    except Exception:
        pass
    return ctx


def _download_file(url, target_path):
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"})
    ctx = _create_ssl_context()
    with urllib.request.urlopen(req, context=ctx, timeout=60) as resp, open(target_path, "wb") as out:
        shutil.copyfileobj(resp, out)


def _get_pypi_url(pkg_name):
    url = f"https://pypi.org/pypi/{pkg_name}/json"
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"})
    ctx = _create_ssl_context()
    with urllib.request.urlopen(req, context=ctx, timeout=30) as resp:
        data = json.loads(resp.read().decode("utf-8"))
    urls = data.get("urls", [])
    for u in urls:
        fn = u.get("filename", "").lower()
        if fn.endswith(".whl"):
            return u["url"]
    for u in urls:
        fn = u.get("filename", "").lower()
        if fn.endswith(".zip") or fn.endswith(".tar.gz"):
            return u["url"]
    if urls:
        return urls[0]["url"]
    raise RuntimeError(f"{pkg_name} için PyPI indirme adresi bulunamadı")


def _download_and_extract_pkg(url, updates_dir, pkg_folder):
    os.makedirs(updates_dir, exist_ok=True)
    is_tar_url = ("tar.gz" in url.lower()) or ("tgz" in url.lower()) or ("tar" in url.lower())
    temp_file = os.path.join(updates_dir, f"_temp_{pkg_folder}." + ("tar.gz" if is_tar_url else "zip"))

    try:
        _download_file(url, temp_file)
        target_pkg_dir = os.path.join(updates_dir, pkg_folder)

        if os.path.exists(target_pkg_dir):
            shutil.rmtree(target_pkg_dir, ignore_errors=True)

        extracted_any = False

        if is_tar_url or tarfile.is_tarfile(temp_file):
            with tarfile.open(temp_file, "r:*") as tf:
                for member in tf.getmembers():
                    filename = member.name
                    parts = filename.replace("\\", "/").split("/")
                    if pkg_folder in parts:
                        idx = parts.index(pkg_folder)
                        rel_path = "/".join(parts[idx:])
                        if not rel_path:
                            continue
                        dest_file = os.path.join(updates_dir, rel_path)
                        if member.isdir():
                            os.makedirs(dest_file, exist_ok=True)
                        else:
                            os.makedirs(os.path.dirname(dest_file), exist_ok=True)
                            f = tf.extractfile(member)
                            if f:
                                with f, open(dest_file, "wb") as target:
                                    shutil.copyfileobj(f, target)
                                extracted_any = True
        else:
            with zipfile.ZipFile(temp_file, "r") as zf:
                for member in zf.infolist():
                    filename = member.filename
                    parts = filename.replace("\\", "/").split("/")
                    if pkg_folder in parts:
                        idx = parts.index(pkg_folder)
                        rel_path = "/".join(parts[idx:])
                        if not rel_path:
                            continue
                        dest_file = os.path.join(updates_dir, rel_path)
                        if member.is_dir():
                            os.makedirs(dest_file, exist_ok=True)
                        else:
                            os.makedirs(os.path.dirname(dest_file), exist_ok=True)
                            with zf.open(member) as source, open(dest_file, "wb") as target:
                                shutil.copyfileobj(source, target)
                                extracted_any = True

        if not extracted_any and not os.path.exists(target_pkg_dir):
            raise RuntimeError(f"{pkg_folder} paketi arşiv içerisinden çıkarılamadı!")
    finally:
        if os.path.exists(temp_file):
            try:
                os.remove(temp_file)
            except Exception:
                pass


BACKUP_DIR = "_backup"


def _read_pkg_version(pkg_dir):
    """Yedekteki paketin sürümünü version.py dosyasından okur (içe aktarmadan)."""
    try:
        with open(os.path.join(pkg_dir, "version.py"), "r", encoding="utf-8") as f:
            m = re.search(r"__version__\s*=\s*['\"]([^'\"]+)['\"]", f.read())
            return m.group(1) if m else "bilinmiyor"
    except Exception:
        return "bilinmiyor"


def _backup_pkg(updates_dir, pkg_folder):
    """Güncellemeden önce çalışan sürümü _backup klasörüne taşır (üzerine yazmaz, eskiyi siler)."""
    src = os.path.join(updates_dir, pkg_folder)
    if not os.path.isdir(src):
        return
    bdir = os.path.join(updates_dir, BACKUP_DIR)
    os.makedirs(bdir, exist_ok=True)
    dst = os.path.join(bdir, pkg_folder)
    shutil.rmtree(dst, ignore_errors=True)
    shutil.move(src, dst)


def _restore_pkg(updates_dir, pkg_folder):
    """Yedek varsa geri koyar; varsa True döner."""
    dst = os.path.join(updates_dir, BACKUP_DIR, pkg_folder)
    if not os.path.isdir(dst):
        return False
    target = os.path.join(updates_dir, pkg_folder)
    shutil.rmtree(target, ignore_errors=True)
    shutil.move(dst, target)
    return True


def _rollback_pkg(updates_dir, pkg_folder, label, getter):
    target = os.path.join(updates_dir, pkg_folder)
    _unload_module(pkg_folder)
    if _restore_pkg(updates_dir, pkg_folder):
        pass
    elif os.path.isdir(target):
        # Yedek yok: indirilmiş sürümü sil, uygulamayla gelen yerleşik sürüme dön
        shutil.rmtree(target, ignore_errors=True)
    else:
        raise RuntimeError(f"{label} için geri dönülecek önceki sürüm yok")
    setup_updates_path(updates_dir)
    _unload_module(pkg_folder)
    return getter(updates_dir)


def rollback_yt_dlp(updates_dir):
    return _rollback_pkg(updates_dir, "yt_dlp", "yt-dlp", get_yt_dlp_version)


def rollback_gallery_dl(updates_dir):
    return _rollback_pkg(updates_dir, "gallery_dl", "gallery-dl", get_gallery_dl_version)


def get_backup_versions_json(updates_dir):
    """Geri dönülebilecek yedek sürümler; yedek yoksa null (yerleşik sürüme dönülür)."""
    out = {}
    for key, folder in (("yt_dlp", "yt_dlp"), ("gallery_dl", "gallery_dl")):
        p = os.path.join(updates_dir, BACKUP_DIR, folder)
        out[key] = _read_pkg_version(p) if os.path.isdir(p) else None
    return json.dumps(out)


def update_yt_dlp(updates_dir, channel="Stable"):
    os.makedirs(updates_dir, exist_ok=True)
    target_pkg_dir = os.path.join(updates_dir, "yt_dlp")

    _backup_pkg(updates_dir, "yt_dlp")
    _unload_module("yt_dlp")

    try:
        if channel == "Nightly":
            yt_url = "https://github.com/yt-dlp/yt-dlp-nightly-builds/releases/latest/download/yt-dlp.tar.gz"
        else:
            yt_url = _get_pypi_url("yt-dlp")

        _download_and_extract_pkg(yt_url, updates_dir, "yt_dlp")

        setup_updates_path(updates_dir)
        _unload_module("yt_dlp")

        import yt_dlp
        importlib.reload(yt_dlp)

        v = get_yt_dlp_version(updates_dir)
        if v == "bilinmiyor":
            raise RuntimeError("yt-dlp sürümü doğrulanamadı")
        return v
    except Exception as e:
        # Güncelleme tutmadıysa önceki çalışan sürüm geri gelsin
        if os.path.exists(target_pkg_dir):
            shutil.rmtree(target_pkg_dir, ignore_errors=True)
        _restore_pkg(updates_dir, "yt_dlp")
        _unload_module("yt_dlp")
        raise e


def update_gallery_dl(updates_dir):
    os.makedirs(updates_dir, exist_ok=True)
    target_pkg_dir = os.path.join(updates_dir, "gallery_dl")

    _backup_pkg(updates_dir, "gallery_dl")
    _unload_module("gallery_dl")

    try:
        gdl_url = _get_pypi_url("gallery-dl")
        _download_and_extract_pkg(gdl_url, updates_dir, "gallery_dl")

        setup_updates_path(updates_dir)
        _unload_module("gallery_dl")

        import gallery_dl
        importlib.reload(gallery_dl)

        v = get_gallery_dl_version(updates_dir)
        if v == "bilinmiyor":
            raise RuntimeError("gallery-dl sürümü doğrulanamadı")
        return v
    except Exception as e:
        if os.path.exists(target_pkg_dir):
            shutil.rmtree(target_pkg_dir, ignore_errors=True)
        _restore_pkg(updates_dir, "gallery_dl")
        _unload_module("gallery_dl")
        raise e


def update_engines(updates_dir, channel="Stable"):
    yt_v = update_yt_dlp(updates_dir, channel)
    gdl_v = get_gallery_dl_version(updates_dir)
    return f"yt-dlp {yt_v} • gallery-dl {gdl_v}"


COVER_DIR = "kapak"


def _has_files(dest):
    # Kapak fotoğrafı tek başına "indirme başarılı" sayılmaz (video inmemiş olabilir).
    for root, _dirs, files in os.walk(dest):
        if os.path.basename(root) == COVER_DIR:
            continue
        if files:
            return True
    return False


def _sanitize_filenames(dest):
    if not os.path.exists(dest):
        return
    for root, dirs, files in os.walk(dest):
        for filename in files:
            if "None" in filename:
                new_name = filename
                for pattern in ["None_", "_None_", "-None-", "_None", "-None", "None"]:
                    if pattern in new_name:
                        new_name = new_name.replace(pattern, "" if pattern != "None" else "")
                while "__" in new_name:
                    new_name = new_name.replace("__", "_")
                while "--" in new_name:
                    new_name = new_name.replace("--", "-")
                while "_-" in new_name:
                    new_name = new_name.replace("_-", "-")
                while "-_" in new_name:
                    new_name = new_name.replace("-_", "-")
                base, ext = os.path.splitext(new_name)
                base = base.strip("_.-")
                if not base:
                    base = "download"
                final_name = base + ext
                if final_name != filename:
                    old_path = os.path.join(root, filename)
                    new_path = os.path.join(root, final_name)
                    try:
                        os.rename(old_path, new_path)
                    except Exception:
                        pass


def _gallery(task_id, url, dest, cookies, template, sink=None, ffmpeg_path="", ffmpeg_lib_dir=""):
    import gallery_dl
    from gallery_dl import config
    ffmpeg_ok, _ffmpeg_why = _ffmpeg_usable(ffmpeg_path, ffmpeg_lib_dir)
    try:
        config.clear()
        config.load()
        config.set(('extractor',), 'timeout', 5)
        config.set(('downloader',), 'timeout', 5)
        config.set(('extractor', 'instagram'), 'ytdl', False)
        if ffmpeg_ok:
            config.set(('downloader', 'ytdl'), 'raw-options', {'ffmpeg_location': ffmpeg_path})
            config.set(('downloader', 'ytdl'), 'format', 'bestvideo+bestaudio/best')
            config.set(('downloader', 'ytdl'), 'merge-output-format', 'mp4')
        else:
            config.set(('downloader', 'ytdl'), 'format', 'b[acodec!=none][vcodec!=none]/b')
        config.set(('extractor', 'instagram'), 'videos', True)
    except Exception:
        pass
    for name in ("", "gallery-dl", "gallery_dl"):
        lg = logging.getLogger(name)
        for h in list(lg.handlers):
            lg.removeHandler(h)
    if "instagram.com/s/" in url and "?" in url:
        parts = url.split("?", 1)
        base = parts[0]
        query = parts[1]
        if "%3D" in query or "%26" in query or "%3d" in query or "%25" in query:
            url = base + "?" + urllib.parse.unquote(query)
    args = ["gallery-dl", "-D", dest, "-o", "instagram.ytdl=false", "-o", "ytdl=false"]
    if cookies:
        args += ["--cookies", cookies]
    if template:
        args += ["-f", template]
    args.append(url)
    buf = io.StringIO()
    old = sys.argv
    sys.argv = args
    code = 0

    tid_str = str(task_id)
    stop_event = threading.Event()

    def monitor_gallery():
        limiter = RateLimiter(0.5)
        while not stop_event.is_set():
            if tid_str in cancelled_ids or (sink and hasattr(sink, "isCancelled") and sink.isCancelled()):
                return  # not: bu ayrı thread; burada raise etmek indirmeyi durdurmaz
            try:
                total_bytes = 0
                if os.path.exists(dest):
                    for root, dirs, files in os.walk(dest):
                        for f in files:
                            try:
                                total_bytes += os.path.getsize(os.path.join(root, f))
                            except Exception:
                                pass
                if total_bytes > 0 and sink and limiter.check():
                    mb = total_bytes / (1024 * 1024)
                    detail = f"{mb:.1f} MB indirildi"
                    sink.updateProgress(-1, detail)
            except Exception:
                pass
            time.sleep(0.5)

    t = threading.Thread(target=monitor_gallery, daemon=True)
    if sink:
        t.start()

    try:
        with contextlib.redirect_stdout(buf), contextlib.redirect_stderr(buf):
            code = gallery_dl.main() or 0
    except SystemExit as e:
        code = e.code or 0
    except Exception as e:
        buf.write("\n[Hata]: %s: %s\n" % (type(e).__name__, e))
        code = 1
    finally:
        stop_event.set()
        sys.argv = old
    return buf.getvalue() + "(çıkış kodu: %s)" % code


def scan_media(url, cookie_path=""):
    return "[]"


class _Log:
    def __init__(self):
        self.lines = []

    def debug(self, msg):
        pass

    def info(self, msg):
        pass

    def warning(self, msg):
        self.lines.append("uyarı: %s" % msg)

    def error(self, msg):
        self.lines.append("hata: %s" % msg)


# ---------------------------------------------------------------------------
# Müzik modu: MP3/M4A + gömülü kapak (isteğe bağlı kare kırpma) + başlık/sanatçı
# ---------------------------------------------------------------------------
_MUSIC_NOISE_RE = re.compile(
    r"\s*[\(\[\{][^\)\]\}]*?\b(?:official|lyrics?|lyric\s*video|audio|video|visuali[sz]er|"
    r"hd|hq|4k|m/?v|klip|resmi|sözleri|sozleri|sözlü|sozlu)\b[^\)\]\}]*[\)\]\}]",
    re.I)
_MUSIC_SEP_RE = re.compile(r"\s+[-–—]\s+")
_MUSIC_UPLOADER_RE = re.compile(r"\s*(?:-\s*topic|vevo|official)\s*$", re.I)


_EMOJI_RE = re.compile(
    "[\U0001F000-\U0001FAFF\u2600-\u27BF\u2B00-\u2BFF\u2190-\u21FF\u2300-\u23FF"
    "\uFE0F\u200D\u20E3\U000E0020-\U000E007F]+")


def _music_strip_emoji(t):
    return re.sub(r"\s{2,}", " ", _EMOJI_RE.sub("", t or "")).strip()


def _music_clean_title(t):
    t = _MUSIC_NOISE_RE.sub("", t or "")
    return re.sub(r"\s{2,}", " ", t).strip(" -–—|")


def _music_split_title(title):
    """'Sanatçı - Şarkı' -> ('Sanatçı', 'Şarkı'); ayrılamazsa (None, temiz başlık)."""
    t = _music_clean_title(title)
    parts = _MUSIC_SEP_RE.split(t, maxsplit=1)
    if len(parts) == 2 and parts[0].strip() and parts[1].strip():
        return parts[0].strip(), parts[1].strip()
    return None, t


def _music_artist_from_info(info):
    a = info.get("artist")
    if not a and info.get("artists"):
        a = ", ".join(str(x) for x in info["artists"] if x)
    return (a or "").strip()


def _music_fallback_artist(info):
    up = info.get("channel") or info.get("uploader") or ""
    return _MUSIC_UPLOADER_RE.sub("", up).strip()


def _music_apply_tags(info, split, no_emoji=False, year_album=True):
    """info sözlüğüne başlık/sanatçı yazar; dosya adı için music_name üretir. (artist, title, ayrıldı_mı) döner."""
    if no_emoji:
        for k in ("title", "track", "artist", "uploader", "channel", "album"):
            if isinstance(info.get(k), str):
                info[k] = _music_strip_emoji(info[k])
    raw_title = info.get("title") or ""
    artist = _music_artist_from_info(info)
    separated = False
    if artist and info.get("track"):
        # YouTube Music gibi kaynaklar sanatçı ve şarkı adını zaten veriyor
        song = _music_clean_title(info["track"]) if split else info["track"]
        separated = True
    elif split:
        a, song = _music_split_title(raw_title)
        if a:
            artist, separated = a, True
        elif not artist:
            artist = _music_fallback_artist(info)
    else:
        song = raw_title
        if not artist:
            artist = _music_fallback_artist(info)
    song = song or raw_title or "Bilinmeyen"
    info["title"] = song
    info["track"] = song
    if artist:
        info["artist"] = artist
    info["music_name"] = ("%s - %s" % (artist, song)) if (artist and separated) else song
    if year_album:
        # yıl: yayın yılı varsa o (yt-dlp "date" etiketini upload_date'ten, yani YYYYMMDD ister;
        # bu yüzden yılı "meta_date" ile doğrudan etikete veriyoruz), yoksa yükleme tarihi kalır
        ry = str(info.get("release_year") or "")[:4] or str(info.get("release_date") or "")[:4]
        if ry.isdigit() and len(ry) == 4:
            info["meta_date"] = ry
    else:
        for k in ("upload_date", "album", "series", "release_year", "release_date"):
            info.pop(k, None)
    return artist, song, separated


_GOOGLE_ART_RE = re.compile(r"(googleusercontent\.com/[^=\s]+)=[wsh]\d+[^\s]*$")


def _music_hires_url(url):
    """YouTube Music albüm kapakları (lh3.googleusercontent.com/...=w544-h544-...) küçük gelir;
    boyut parametresi büyütülünce Google orijinaline yakın (en fazla ~1500 px) kareyi verir."""
    m = _GOOGLE_ART_RE.search(url or "")
    if not m:
        return None
    return url[:m.start(1)] + m.group(1) + "=w1500-h1500-l100-rj"


def _music_add_hires_thumbnails(info, log=None):
    """Albüm kapağı adayını listenin sonuna (en yüksek öncelik) ekler; indirilemezse yt-dlp bir öncekine düşer."""
    thumbs = info.get("thumbnails") or []
    added = []
    for t in list(thumbs):
        hi = _music_hires_url(t.get("url"))
        if hi and hi != t.get("url") and not any(x.get("url") == hi for x in thumbs):
            added.append({"url": hi, "id": "hires", "preference": 1000, "width": 1500, "height": 1500})
    if added:
        thumbs.extend(added[:1])
        info["thumbnails"] = thumbs
        if log is not None:
            log.lines.append("[müzik] yüksek çözünürlüklü albüm kapağı denenecek")


MUSIC_PLAYLIST_MAX = 100


def _is_music_collection_url(url):
    """Müzikte tüm liste/albüm olarak indirilecek link mi? Tek parça linkleri (watch?v=..&list=..) hayır."""
    try:
        p = urllib.parse.urlparse(url)
        host = (p.netloc or "").lower()
        path = p.path or ""
        q = urllib.parse.parse_qs(p.query)
        if "youtube.com" in host:
            lst = (q.get("list") or [""])[0]
            if path.startswith("/playlist") and lst and not lst.startswith("RD"):
                return True
            # YouTube Music albümleri: /browse/MPREb_...
            if path.startswith("/browse/MPRE") or path.startswith("/browse/OLAK"):
                return True
            return False
        if "soundcloud.com" in host and "/sets/" in path:
            return True
        if "bandcamp.com" in host and "/album/" in path:
            return True
    except Exception:
        pass
    return False


def _make_music_pps(ydl, mopts, square, log):
    """yt-dlp işlemcileri: başlık/sanatçı ayırma (pre_process) ve kapağı kareye kırpma (before_dl)."""
    from yt_dlp.postprocessor.common import PostProcessor
    from yt_dlp.postprocessor.ffmpeg import FFmpegPostProcessor
    from yt_dlp.utils import replace_extension
    split = bool(mopts.get("split", True))
    no_emoji = bool(mopts.get("no_emoji", False))
    year_album = bool(mopts.get("year_album", True))

    class MusicTagsPP(PostProcessor):
        def run(self, info):
            try:
                _music_add_hires_thumbnails(info, log)
            except Exception as e:
                log.lines.append("uyarı: yüksek çözünürlüklü kapak eklenemedi (%s)" % e)
            try:
                artist, song, sep = _music_apply_tags(info, split, no_emoji, year_album)
                log.lines.append("[müzik] sanatçı=%r şarkı=%r%s" % (artist, song, " (başlıktan ayrıldı)" if sep else ""))
                # Listeden geliyorsa parça numarası ve (yoksa) albüm adı
                idx = info.get("playlist_index")
                if isinstance(idx, int) and idx > 0 and not info.get("track_number"):
                    info["track_number"] = idx
                pl_title = info.get("playlist_title") or info.get("playlist")
                if year_album and isinstance(idx, int) and pl_title and not info.get("album"):
                    t = str(pl_title)
                    if t.lower().startswith("album - "):
                        t = t[8:]
                    info["album"] = _music_strip_emoji(t) if no_emoji else t
            except Exception as e:
                log.lines.append("uyarı: müzik bilgisi ayrılamadı (%s: %s)" % (type(e).__name__, e))
                info.setdefault("music_name", info.get("title") or "Bilinmeyen")
            return [], info

    class SquareCoverPP(FFmpegPostProcessor):
        def run(self, info):
            files_to_delete = []
            for t in (info.get("thumbnails") or []):
                src = t.get("filepath")
                if not src or not os.path.exists(src):
                    continue
                dst = replace_extension(src, "jpg")
                tmp = dst + ".sq.jpg"
                try:
                    self.real_run_ffmpeg(
                        [(src, [])],
                        [(tmp, ["-vf", "crop='min(iw,ih)':'min(iw,ih)'", "-frames:v", "1", "-q:v", "1"])])
                except Exception as e:
                    log.lines.append("uyarı: kapak kare kırpılamadı (%s)" % e)
                    if os.path.exists(tmp):
                        try:
                            os.remove(tmp)
                        except Exception:
                            pass
                    continue
                if dst != src:
                    files_to_delete.append(src)
                os.replace(tmp, dst)
                t["filepath"] = dst
                moves = info.get("__files_to_move")
                if moves is not None and dst != src and src in moves:
                    moves[dst] = replace_extension(moves.pop(src), "jpg")
            return files_to_delete, info

    ydl.add_post_processor(MusicTagsPP(ydl), when="pre_process")
    if square:
        ydl.add_post_processor(SquareCoverPP(ydl), when="before_dl")


def _ytdlp(task_id, url, dest, cookies, template, sink, quality="best", ffmpeg_path="", ffmpeg_lib_dir="",
           subtitle_lang="off", subtitle_embed=True, write_cover=False, music_opts=""):
    import yt_dlp
    limiter = RateLimiter(0.5)
    tid_str = str(task_id)

    def ytdlp_hook(d):
        if tid_str in cancelled_ids or (sink and hasattr(sink, "isCancelled") and sink.isCancelled()):
            raise CancelledDownload("İptal edildi")
        if d.get('status') == 'downloading':
            total = d.get('total_bytes') or d.get('total_bytes_estimate') or 0
            downloaded = d.get('downloaded_bytes', 0)
            if total > 0:
                pct = int(downloaded * 100 / total)
            else:
                frag_idx = d.get('fragment_index')
                frag_count = d.get('fragment_count')
                if frag_idx is not None and frag_count and frag_count > 0:
                    pct = int(frag_idx * 100 / frag_count)
                else:
                    pct = -1

            speed = d.get('speed') or 0
            eta = int(d.get('eta') or 0)

            speed_str = f"{speed / (1024 * 1024):.1f} MB/s" if speed > 0 else ""
            eta_str = f"{eta} sn" if eta > 0 else ""

            if pct >= 0:
                detail = f"%{pct} • {speed_str} ({eta_str})".replace(" ()", "").strip()
            else:
                detail = f"{speed_str} ({eta_str})".replace(" ()", "").strip()
                if not detail:
                    detail = "İndiriliyor..."
            try:
                _inf = d.get("info_dict") or {}
                _pi, _pn = _inf.get("playlist_index"), _inf.get("n_entries") or _inf.get("playlist_count")
                if isinstance(_pi, int) and isinstance(_pn, int) and _pn > 1:
                    detail = f"({_pi}/{min(_pn, MUSIC_PLAYLIST_MAX)}) " + detail
            except Exception:
                pass

            if sink and limiter.check():
                sink.updateProgress(pct, detail)

    log = _Log()
    music = str(quality).startswith("music")
    mopts = {}
    if music:
        try:
            mopts = json.loads(music_opts) if music_opts else {}
        except Exception:
            mopts = {}
    # "music_mp3" / "music_m4a": biçim İndir ekranındaki seçimden gelir
    music_fmt = "mp3" if str(quality) == "music_mp3" else "m4a"
    music_cover = bool(mopts.get("cover", True))
    music_square = bool(mopts.get("square", True))
    music_split = bool(mopts.get("split", True))
    if music:
        fmt = 'bestaudio/best' if music_fmt == "mp3" else 'bestaudio[ext=m4a]/bestaudio/best'
    elif quality == "audio_only":
        fmt = 'bestaudio[ext=m4a]/bestaudio/best'
    elif quality and quality != "best" and quality.rstrip("p").isdigit():
        # "2160p", "1440p", "1080p", "720p", "360p" gibi belirli bir
        # çözünürlük tavanı istenmiş. O tavanın altındaki en iyi video+ses
        # denenir; o çözünürlük hiç yoksa yt-dlp otomatik olarak var olan
        # en yakın altı seçer (best[height<=N] her zaman bir sonuç bulur).
        h = int(quality.rstrip("p"))
        fmt = f'bestvideo[height<={h}]+bestaudio/best[height<={h}]/best'
    else:
        fmt = 'bestvideo+bestaudio/best'

    outtmpl = os.path.join(dest, template) if template else os.path.join(dest, "%(title)s_%(id)s.%(ext)s")
    if music:
        # Müzikte dosya adı "Sanatçı - Şarkı" (Ayarlar'daki video şablonu kullanılmaz)
        outtmpl = os.path.join(dest, "%(music_name,title).150B.%(ext)s")

    music_collection = bool(music and mopts.get("playlist", True) and _is_music_collection_url(url))
    ydl_opts = {
        "outtmpl": outtmpl,
        "format": fmt,
        "merge_output_format": "mp4",
        "format_sort": ['res', 'fps', 'codec:h264'],
        "noplaylist": not music_collection,
        "quiet": True,
        "no_warnings": True,
        "socket_timeout": 5,
        "logger": log,
        "progress_hooks": [ytdlp_hook],
        # Video genelde küçük parçalar (fragment) halinde geliyor; bunları
        # tek tek sırayla değil, aynı anda birden fazla bağlantıyla çekmek
        # gerçek bir hız artışı sağlıyor (CLI'daki -N/--concurrent-fragments
        # ile aynı şey). Sunucunun izin verdiği gerçek üst sınırı aşamaz,
        # yalnızca mevcut bant genişliğini daha iyi kullanır.
        "concurrent_fragment_downloads": 8,
    }
    if music_collection:
        ydl_opts["playlistend"] = MUSIC_PLAYLIST_MAX
        # Bir parça kullanılamıyorsa tüm liste durmasın
        ydl_opts["ignoreerrors"] = "only_download"
        log.lines.append("bilgi: liste/albüm modu (en fazla %d parça)" % MUSIC_PLAYLIST_MAX)
    if cookies:
        ydl_opts["cookiefile"] = cookies
    ffmpeg_ok, ffmpeg_why = _ffmpeg_usable(ffmpeg_path, ffmpeg_lib_dir)
    single_fmt = 'best[vcodec!=none][acodec!=none]/best'
    if ffmpeg_ok:
        ydl_opts['ffmpeg_location'] = ffmpeg_path
        log.lines.append("bilgi: ffmpeg aktif")
    elif music:
        log.warning("ffmpeg kullanılamıyor (%s): müzik ham ses olarak iner, etiket ve kapak gömülemez" % (ffmpeg_why if ffmpeg_path else "yol boş"))
        ydl_opts.pop("merge_output_format", None)
    else:
        # ffmpeg yok ya da çalışmıyor: birleştirme gerektirmeyen tek parça formata düş
        log.warning("ffmpeg kullanılamıyor (%s), tek parça formata düşülüyor" % (ffmpeg_why if ffmpeg_path else "yol boş"))
        ydl_opts['format'] = single_fmt
        ydl_opts.pop("merge_output_format", None)

    if music and ffmpeg_ok:
        pps = ydl_opts.setdefault("postprocessors", [])
        if music_fmt == "mp3":
            br = str(mopts.get("bitrate", "0"))
            if br not in ("0", "128", "192", "256", "320"):
                br = "0"
            pps.append({"key": "FFmpegExtractAudio", "preferredcodec": "mp3", "preferredquality": br})
            sr = str(mopts.get("sample_rate", "auto"))
            if sr in ("44100", "48000"):
                ydl_opts.setdefault("postprocessor_args", {})["extractaudio"] = ["-ar", sr]
        else:
            pps.append({"key": "FFmpegExtractAudio", "preferredcodec": "m4a"})
        pps.append({"key": "FFmpegMetadata", "add_chapters": False, "add_metadata": True, "add_infojson": False})
        if music_cover:
            ydl_opts["writethumbnail"] = True
            # EmbedThumbnail gömdükten sonra dosyayı siler; ayrı kapak istenmişse (write_cover) silmesin
            pps.append({"key": "EmbedThumbnail", "already_have_thumbnail": bool(write_cover)})
        log.lines.append("bilgi: müzik modu (%s%s%s%s)" % (
            music_fmt, ", kapak" if music_cover else "", ", kare" if (music_cover and music_square) else "",
            ", ayır" if music_split else ""))

    if write_cover or (music and music_cover and ffmpeg_ok):
        # Kapak (küçük resim) videonun yanına değil "kapak" alt klasörüne yazılır;
        # Kotlin tarafı bunu videodan ayırt edip yalnızca video indiyse kaydeder.
        # (Müzikte kapak yalnızca gömülecekse bu klasöre gerek yok, işlemci sonunda siler.)
        ydl_opts["writethumbnail"] = True
        if write_cover:
            ydl_opts["outtmpl"] = {
                "default": outtmpl,
                "thumbnail": os.path.join(dest, COVER_DIR, "%(title).150B [%(id)s].%(ext)s"),
            }
        if ffmpeg_ok:
            # webp yerine her galeride açılan jpg
            ydl_opts.setdefault("postprocessors", []).append(
                {"key": "FFmpegThumbnailsConvertor", "format": "jpg", "when": "before_dl"}
            )
            # webp -> jpg çevirisinde FFmpeg'in varsayılan (kayıplı) kalitesi yerine
            # en yüksek jpg kalitesi (-q:v 1). Zaten jpg olan kapağa dokunulmaz.
            ydl_opts.setdefault("postprocessor_args", {})["thumbnailsconvertor"] = ["-q:v", "1"]

    if subtitle_lang and subtitle_lang != "off":
        langs = [x.strip() for x in subtitle_lang.split(",") if x.strip()]
        ydl_opts["writesubtitles"] = True
        # İstenen dilde elle hazırlanmış altyazı yoksa YouTube'un otomatik
        # (makine) altyazısına düşülür; hiç yoksa sessizce atlanır, indirme
        # bu yüzden başarısız olmaz.
        ydl_opts["writeautomaticsub"] = True
        ydl_opts["subtitleslangs"] = langs
        if subtitle_embed and ffmpeg_ok:
            ydl_opts["embedsubtitles"] = True
            ydl_opts.setdefault("postprocessors", []).append({"key": "FFmpegEmbedSubtitle"})
        else:
            if subtitle_embed and not ffmpeg_ok:
                log.lines.append("uyarı: ffmpeg yok, altyazı videoya gömülemiyor; ayrı dosya olarak inecek")
            ydl_opts["subtitlesformat"] = "srt/best"
            if ffmpeg_ok:
                ydl_opts.setdefault("postprocessors", []).append(
                    {"key": "FFmpegSubtitlesConvertor", "format": "srt"}
                )

    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            if music:
                _make_music_pps(ydl, mopts, music_cover and music_square and ffmpeg_ok, log)
            ydl.download([url])
    except Exception as e:
        err_msg = str(e)
        if "ffmpeg is not installed" in err_msg.lower() or "ffmpeg not found" in err_msg.lower():
            log.warning("ffmpeg hatası, tek parça formatla yeniden deneniyor...")
            if music:
                ydl_opts["postprocessors"] = []
                ydl_opts.pop("writethumbnail", None)
            else:
                ydl_opts["format"] = single_fmt
            ydl_opts.pop("merge_output_format", None)
            ydl_opts.pop("ffmpeg_location", None)
            with yt_dlp.YoutubeDL(ydl_opts) as ydl:
                if music:
                    _make_music_pps(ydl, mopts, False, log)
                ydl.download([url])
        elif "output template" in err_msg.lower() or "template" in err_msg.lower() or "invalid" in err_msg.lower() or "outtmpl" in err_msg.lower():
            log.warning(f"Şablon hatası ({err_msg}), varsayılan şablon ile yeniden deneniyor...")
            ydl_opts["outtmpl"] = os.path.join(dest, "%(title).80B [%(id)s].%(ext)s")
            with yt_dlp.YoutubeDL(ydl_opts) as ydl:
                if music:
                    _make_music_pps(ydl, mopts, music_cover and music_square and ffmpeg_ok, log)
                ydl.download([url])
        else:
            raise e
    return "\n".join(log.lines) or "tamam"


_IG_UA = ("Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 "
          "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36")
_IG_CODE_RE = re.compile(r"instagram\.com/(?:[A-Za-z0-9_.]+/)?(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)")


def _ig_unescape(s):
    s = s.replace("\\u0026", "&").replace("\\/", "/")
    s = s.replace("\\", "")
    return _html.unescape(s)


_IG_BOT_UA = "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"


def _ig_fetch(page_url, referer="https://www.instagram.com/", ua=None):
    req = urllib.request.Request(page_url, headers={
        "User-Agent": ua or _IG_UA,
        "Accept": "text/html,application/xhtml+xml,*/*;q=0.8",
        "Accept-Language": "en-US,en;q=0.9",
        "Referer": referer,
    })
    with urllib.request.urlopen(req, context=_create_ssl_context(), timeout=20) as resp:
        final = resp.geturl()
        body = resp.read().decode("utf-8", errors="ignore")
    return final, body


def _ig_image_urls(page):
    """Sayfadan fotoğraf adreslerini çıkarır (tam boy öncelikli)."""
    found = []

    def add(u):
        u = _ig_unescape(u).strip()
        if not u.startswith("http"):
            return
        host = urllib.parse.urlparse(u).netloc
        if "cdninstagram" not in host and "fbcdn" not in host:
            return
        key = urllib.parse.urlparse(u).path
        if all(urllib.parse.urlparse(x).path != key for x in found):
            found.append(u)

    # 1) JSON içindeki tam boy adresler
    for m in re.finditer(r'display_url\\*"\s*:\s*\\*"(.+?)\\*"', page):
        add(m.group(1))
    # 2) embed sayfasındaki <img class="EmbeddedMediaImage">
    #    (JSON'dan tam boy geldiyse küçük sürümü ikinci dosya olarak ekleme)
    if not found:
        for tag in re.findall(r"<img\b[^>]*>", page):
            if "EmbeddedMediaImage" in tag:
                m = re.search(r'\bsrc="([^"]+)"', tag)
                if m:
                    add(m.group(1))
    # 3) son çare: og:image
    if not found:
        for m in re.finditer(r'<meta[^>]+property="og:image"[^>]+content="([^"]+)"', page):
            add(m.group(1))
    return found


def _ig_og_image(page):
    """<meta property="og:image" content="..."> adresini döndürür (öznitelik sırası fark etmez)."""
    for tag in re.findall(r"<meta\b[^>]*>", page):
        if re.search(r'property\s*=\s*["\']og:image["\']', tag):
            m = re.search(r'content\s*=\s*["\']([^"\']+)["\']', tag)
            if m:
                u = _ig_unescape(m.group(1)).strip()
                host = urllib.parse.urlparse(u).netloc
                if u.startswith("http") and ("cdninstagram" in host or "fbcdn" in host):
                    return u
    return None


def _ig_scan_cdn(page, log=None):
    """Sayfadaki TÜM cdninstagram/fbcdn görsel adreslerini tarar.
    Profil resimlerini eler, aynı fotoğrafın en büyük sürümünü seçer."""
    txt = _ig_unescape(page)
    cands = []
    for m in re.finditer(r"https?://[^\s\"'<>()]+", txt):
        u = m.group(0).rstrip(",;")
        host = urllib.parse.urlparse(u).netloc
        if "cdninstagram" not in host and "fbcdn" not in host:
            continue
        path = urllib.parse.urlparse(u).path
        low = path.lower()
        if not (low.endswith((".jpg", ".jpeg", ".webp", ".png")) or ".jpg" in low):
            continue
        if "2885-19" in path or "/t51.2885-19/" in path:  # profil resmi
            continue
        if "static" in host or "/rsrc.php" in path:
            continue
        cands.append(u)

    def dim(u):
        mm = re.search(r"[sp](\d{2,4})x\d{2,4}", u)
        return int(mm.group(1)) if mm else 99999  # boyut belirtilmemiş = orijinal

    best = {}
    order = []
    for u in cands:
        key = os.path.basename(urllib.parse.urlparse(u).path)
        if key not in best:
            best[key] = u
            order.append(key)
        elif dim(u) > dim(best[key]):
            best[key] = u
    res = [best[k] for k in order]
    if log is not None:
        log.append("  CDN adayı: %d, benzersiz: %d" % (len(cands), len(res)))
        for u in res[:4]:
            log.append("  aday: %s (boyut %s)" % (u[:110], dim(u)))
        if not res:
            log.append("  sayfa ipuçları: img=%d cdninstagram=%d display_url=%d video=%d Embedded=%d" % (
                page.count("<img"), page.count("cdninstagram"), page.count("display_url"),
                page.count("video"), page.count("Embedded")))
            log.append("  anahtarlar: og:image=%d scontent=%d image_versions=%d shortcode=%d graphql=%d data-sjs=%d" % (
                page.count("og:image"), page.count("scontent"), page.count("image_versions"),
                page.count("shortcode"), page.count("graphql"), page.count("data-sjs")))
            t = re.search(r"<title>(.{0,80})", page)
            if t:
                log.append("  başlık: %s" % t.group(1).replace("\n", " "))
            k = page.find("og:image")
            if k >= 0:
                log.append("  og:image çevresi: %s" % page[max(0, k - 20):k + 220].replace("\n", " "))
            k = page.find("scontent")
            if k >= 0:
                log.append("  ilk scontent: %s" % page[max(0, k - 60):k + 200].replace("\n", " "))
    return res


def _ig_bracket_segment(txt, start, limit=1500000):
    """txt[start] == '[' olmak üzere, eşleşen ']' ile biten parçayı döndürür (metin içindeki [ ] sayılmaz)."""
    depth = 0
    in_str = False
    esc = False
    stop = min(len(txt), start + limit)
    for i in range(start, stop):
        ch = txt[i]
        if in_str:
            if esc:
                esc = False
            elif ch == "\\":
                esc = True
            elif ch == '"':
                in_str = False
            continue
        if ch == '"':
            in_str = True
        elif ch == "[":
            depth += 1
        elif ch == "]":
            depth -= 1
            if depth == 0:
                return txt[start:i + 1]
    return txt[start:stop]


def _ig_cdn_image_keys(seg):
    """Parçadaki cdninstagram/fbcdn görsellerinin dosya adlarını ilk görülme sırasıyla döndürür."""
    keys = []
    for m in re.finditer(r"https?://[^\s\"'<>()\\]+", seg):
        u = m.group(0)
        parsed = urllib.parse.urlparse(u)
        if "cdninstagram" not in parsed.netloc and "fbcdn" not in parsed.netloc:
            continue
        low = parsed.path.lower()
        if not (low.endswith((".jpg", ".jpeg", ".webp", ".png")) or ".jpg" in low):
            continue
        key = os.path.basename(parsed.path)
        if key not in keys:
            keys.append(key)
    return keys


def _ig_carousel_order(page, cands, log=None, prefer=None):
    """Gönderinin görsellerini GÖNDERİ SIRASIYLA döndürür.
    Sayfadaki "ilk görülme" sırası gönderi sırası olmayabilir. Önce `carousel_media` dizilerine bakılır
    (gönderinin görselleriyle en çok örtüşen dizi seçilir); yoksa `image_versions2` ardışıklığına
    (`carousel_media_count` kadarı). Bulunamazsa boş döner: çağıran taraf eski davranışa düşer."""
    def note(msg):
        if log is not None:
            log.append(msg)

    try:
        txt = _ig_unescape(page).replace('\\"', '"')
        mcount = re.search(r'"carousel_media_count"\s*:\s*(\d+)', txt)
        n_expected = int(mcount.group(1)) if mcount else 0
        note("  yapı: carousel_media=%d edge_sidecar=%d image_versions2=%d display_url=%d carousel_media_count=%s" % (
            len(re.findall(r'"carousel_media"\s*:\s*\[', txt)),
            txt.count("edge_sidecar_to_children"),
            txt.count("image_versions2"),
            txt.count("display_url"),
            n_expected or "-"))

        bykey = {}
        for u in cands:
            bykey[os.path.basename(urllib.parse.urlparse(u).path)] = u
        want = set(os.path.basename(urllib.parse.urlparse(u).path) for u in (prefer or []))

        # 1) carousel_media dizileri
        best_keys = []
        best_score = -1
        for m in re.finditer(r'"carousel_media"\s*:\s*\[', txt):
            seg = _ig_bracket_segment(txt, m.end() - 1)
            ks = [k for k in _ig_cdn_image_keys(seg) if k in bykey]
            score = len([k for k in ks if k in want]) if want else len(ks)
            if len(ks) >= 2 and score > best_score:
                best_keys, best_score = ks, score
        source = "carousel_media"

        # 2) image_versions2 ardışıklığı
        if len(best_keys) < 2:
            seq = []
            for m in re.finditer(r'"image_versions2"', txt):
                ks = _ig_cdn_image_keys(txt[m.end():m.end() + 4000])
                if ks and ks[0] in bykey and ks[0] not in seq:
                    seq.append(ks[0])
                if n_expected and len(seq) >= n_expected:
                    break
            if len(seq) >= 2:
                best_keys = seq
                source = "image_versions2"

        if len(best_keys) < 2:
            note("  gönderi sırası bulunamadı, sayfadaki görülme sırası kullanılıyor")
            return []
        ordered = [bykey[k] for k in best_keys]
        note("  gönderi sırası (%s): %d görsel" % (source, len(ordered)))
        return ordered
    except Exception as e:
        note("  gönderi sırası okunamadı: %s: %s" % (type(e).__name__, e))
        return []


_IG_VIDEO_PATTERNS = (
    r'"video_versions"\s*:\s*\[\s*\{[^{}]*?"url"\s*:\s*"(https?:[^"]+)"',
    r'"video_url"\s*:\s*"(https?:[^"]+)"',
    r'"(?:browser_native_hd_url|playable_url_quality_hd|browser_native_sd_url|playable_url)"\s*:\s*"(https?:[^"]+)"',
    r'<meta[^>]+property="og:video(?::secure_url)?"[^>]+content="([^"]+)"',
)
_IG_REEL_RE = re.compile(r"instagram\.com/(?:[A-Za-z0-9_.]+/)?(?:reel|reels|tv)/")


def _ig_scan_video(page, log=None):
    found = []
    for pat in _IG_VIDEO_PATTERNS:
        for m in re.finditer(pat, page):
            u = _ig_unescape(m.group(1))
            host = urllib.parse.urlparse(u).netloc
            if ("cdninstagram" in host or "fbcdn" in host) and u not in found:
                found.append(u)
    if log is not None:
        log.append("  video adayı: %d" % len(found))
    return found


def _ig_text(page):
    return page if isinstance(page, str) else page.decode("utf-8", "ignore")


def _ig_owner(page):
    """Embed/önizleme sayfasından gönderi sahibinin kullanıcı adını en iyi çabayla bulur; bulunamazsa ''.
    Yalnızca "owner" bloğuna, embed üst bilgisine ve og:description/og:title kalıplarına bakar;
    başka yerdeki isimler (yorum yapanlar vb.) alınmaz."""
    try:
        text = _ig_text(page)
        name = r"([A-Za-z0-9_.]{1,30})"
        pats = [
            # embed JSON: "owner":{... "username":"x" ...} (kaçışlı ya da kaçışsız)
            r"owner\W{1,8}[^{}]{0,600}?username\W{1,8}" + name + r"\b",
            # embed üst bilgisi
            r'class="UsernameText"[^>]*>\s*' + name + r"\s*<",
            r'class="Username"[^>]*>\s*' + name + r"\s*<",
        ]
        for t in (text, text.replace('\\"', '"')):
            for pat in pats:
                m = re.search(pat, t)
                if m:
                    return m.group(1)
            # og:description: "12 likes, 3 comments - kullanici on Ekim 31, 2026: ..."
            for tag in re.findall(r"<meta[^>]+og:(?:description|title)[^>]*>", t):
                m = re.search(r'content="[^"]*?\s-\s' + name + r"\s+(?:on|tarihinde)\s", tag)
                if m:
                    return m.group(1)
                m = re.search(r'content="[^"]*?\(@' + name + r"\)", tag)
                if m:
                    return m.group(1)
    except Exception:
        pass
    return ""


def _ig_owner_hint(page):
    """Kullanıcı adı bulunamayınca Ayrıntılar'a yazılacak kısa ipucu (sorunu görebilmek için)."""
    try:
        text = _ig_text(page)
        parts = []
        k = text.find("username")
        if k >= 0:
            parts.append("username çevresi: " + text[max(0, k - 50):k + 70].replace("\n", " "))
        tags = re.findall(r"<meta[^>]+og:description[^>]*>", text)
        if tags:
            parts.append("og:description: " + tags[0][:160].replace("\n", " "))
        return " | ".join(parts) if parts else "sayfada kullanıcı adı izi yok"
    except Exception:
        return ""


def _ig_embed(task_id, url, dest, sink=None):
    """Giriş/çerez olmadan, herkese açık Instagram gönderisinin fotoğrafını embed sayfasından alır."""
    m = _IG_CODE_RE.search(url)
    if not m:
        return "gönderi kodu bulunamadı"
    code = m.group(1)
    log = ["gönderi kodu: %s" % code]
    images = []
    owner = ""
    attempts = [("embed/captioned/", None), ("embed/", None), ("", _IG_BOT_UA)]
    for suffix, ua in attempts:
        page_url = "https://www.instagram.com/p/%s/%s" % (code, suffix)
        suffix = (suffix or "ana sayfa (önizleme botu)")
        try:
            final, page = _ig_fetch(page_url, ua=ua)
        except Exception as e:
            log.append("%s -> %s: %s" % (suffix, type(e).__name__, e))
            continue
        log.append("%s -> %d bayt, son adres: %s" % (suffix, len(page), final[:80]))
        if "accounts/login" in final:
            log.append("  giriş sayfasına yönlendirildi")
            continue
        owner = owner or _ig_owner(page)
        if owner:
            log.append("  kullanıcı adı: %s" % owner)
        else:
            log.append("  kullanıcı adı bulunamadı; ipucu: %s" % _ig_owner_hint(page))
        if _IG_REEL_RE.search(url):
            vids = _ig_scan_video(page, log)
            for vurl in vids[:3]:
                os.makedirs(dest, exist_ok=True)
                vname = "%s [%s].mp4" % (owner or "instagram", code)
                target = os.path.join(dest, vname)
                try:
                    if sink:
                        sink.updateProgress(-1, "Video indiriliyor")
                    vreq = urllib.request.Request(vurl, headers={"User-Agent": _IG_UA, "Referer": "https://www.instagram.com/"})
                    with urllib.request.urlopen(vreq, context=_create_ssl_context(), timeout=60) as resp, open(target, "wb") as out:
                        shutil.copyfileobj(resp, out)
                    if os.path.getsize(target) > 20480:
                        log.append("%s kaydedildi (%.1f MB)" % (vname, os.path.getsize(target) / 1048576.0))
                        return "\n".join(log)
                    os.remove(target)
                except Exception as e:
                    log.append("video indirilemedi: %s: %s" % (type(e).__name__, e))
                    try:
                        if os.path.exists(target):
                            os.remove(target)
                    except Exception:
                        pass
            log.append("  reel: video bulunamadı, kapak görselleri kaydedilmiyor")
            continue
        if ua:
            # Önizleme botu sayfası: gönderinin kendi görseli og:image'dır.
            # Sayfadaki diğer görseller "benzer gönderiler" küçük resimleridir, alınmaz.
            # Öncelik: boyut parametresi olmayan (orijinal çözünürlüklü) ilk adres.
            # og:image yalnızca 640x640 kırpılmış önizlemedir, en son çare.
            cands = _ig_scan_cdn(page, log)
            full = [u for u in cands if not re.search(r"[sp]\d{2,4}x\d{2,4}", u)]
            log.append("  orijinal boyutlu aday: %d / %d" % (len(full), len(cands)))
            ordered = _ig_carousel_order(page, cands, log, prefer=full)
            if ordered:
                images = ordered[:20]  # gönderi sırasıyla (carousel_media)
            elif full:
                images = full[:20]  # carousel: sayfadaki tüm orijinal boyutlu görseller (Instagram üst sınırı 20)
            else:
                og = _ig_og_image(page)
                images = [og] if og else cands[:1]
                if images:
                    log.append("  uyarı: orijinal bulunamadı, düşük çözünürlüklü önizleme alınacak")
        else:
            images = _ig_scan_cdn(page, log) or _ig_image_urls(page)
        log.append("  bulunan görsel: %d" % len(images))
        if images:
            break
    if not images:
        return "\n".join(log) + "\nfotoğraf adresi bulunamadı"

    os.makedirs(dest, exist_ok=True)
    saved = 0
    for i, img in enumerate(images, 1):
        if str(task_id) in cancelled_ids:
            raise CancelledDownload("İptal edildi")
        path = urllib.parse.urlparse(img).path
        ext = os.path.splitext(path)[1].lower()
        if ext not in (".jpg", ".jpeg", ".png", ".webp"):
            ext = ".jpg"
        name = "%s [%s]%s%s" % (owner or "instagram", code, ("_%d" % i) if len(images) > 1 else "", ext)
        target = os.path.join(dest, name)
        try:
            if sink:
                sink.updateProgress(-1, "Fotoğraf indiriliyor (%d/%d)" % (i, len(images)))
            req = urllib.request.Request(img, headers={"User-Agent": _IG_UA, "Referer": "https://www.instagram.com/"})
            with urllib.request.urlopen(req, context=_create_ssl_context(), timeout=30) as resp, open(target, "wb") as out:
                shutil.copyfileobj(resp, out)
            size = os.path.getsize(target)
            if size < 2048:  # hata sayfası / boş cevap
                os.remove(target)
                log.append("%s çok küçük (%d bayt), atlandı" % (name, size))
            else:
                saved += 1
                log.append("%s kaydedildi (%.0f KB)" % (name, size / 1024.0))
        except Exception as e:
            log.append("%s indirilemedi: %s: %s" % (name, type(e).__name__, e))
            try:
                if os.path.exists(target):
                    os.remove(target)
            except Exception:
                pass
    log.append("toplam %d/%d fotoğraf" % (saved, len(images)))
    return "\n".join(log)


def _run_tools(task_id, url, out_dir, cookies, gallery_template, ytdlp_template, sink, quality, ffmpeg_path="", ffmpeg_lib_dir="",
               subtitle_lang="off", subtitle_embed=True, write_cover=False, music_opts=""):
    tid_str = str(task_id)
    _tl.task_id = tid_str
    is_ig_video = "instagram.com" in url and any(p in url for p in ["/reel/", "/reels/", "/p/", "/tv/"])
    if str(quality).startswith("music") or any(d in url for d in YT_FIRST) or is_ig_video:
        order = ["ytdlp", "gallery"]
    else:
        order = ["gallery", "ytdlp"]
    parts = []
    for tool in order:
        if tid_str in cancelled_ids:
            raise CancelledDownload("İptal edildi")
        try:
            if tool == "gallery":
                out = _gallery(task_id, url, out_dir, cookies, gallery_template, sink, ffmpeg_path, ffmpeg_lib_dir)
            else:
                out = _ytdlp(task_id, url, out_dir, cookies, ytdlp_template, sink, quality, ffmpeg_path, ffmpeg_lib_dir,
                             subtitle_lang, subtitle_embed, write_cover, music_opts)
        except Exception as e:
            out = "%s: %s" % (type(e).__name__, e)
        parts.append("[%s]\n%s" % (tool, out.strip()))
        if _has_files(out_dir):
            break
    # Yedek: Instagram gönderisi iki araçla da inmediyse (genelde giriş isteyen fotoğraf),
    # çerezsiz embed sayfasından fotoğrafı almayı dene.
    if (not _has_files(out_dir) and "instagram.com" in url and _IG_CODE_RE.search(url)
            and tid_str not in cancelled_ids):
        try:
            out = _ig_embed(task_id, url, out_dir, sink)
        except CancelledDownload:
            raise
        except Exception as e:
            out = "%s: %s" % (type(e).__name__, e)
        parts.append("[embed]\n%s" % out.strip())
    _sanitize_filenames(out_dir)
    return "\n\n".join(parts)


def _hard_stop(tid_str, w):
    for _ in range(16):  # en fazla ~4 sn
        _kill_sockets(tid_str)
        if w.ident:
            _async_raise(w.ident)
        w.join(0.25)
        if not w.is_alive():
            return True
    print("UYARI: iptal edilen worker thread hala calisiyor id=%s" % tid_str)
    return False


CANCEL_RESULT = "[iptal]\nKullanıcı tarafından iptal edildi"


def run(task_id, url, out_dir, cookies, gallery_template, ytdlp_template, sink, updates_dir=None, quality="best", ffmpeg_path="", ffmpeg_lib_dir="",
        subtitle_lang="off", subtitle_embed=True, write_cover=False, music_opts=""):
    tid_str = str(task_id)
    if updates_dir:
        setup_updates_path(updates_dir)
    result = {}

    def work():
        try:
            result["out"] = _run_tools(task_id, url, out_dir, cookies, gallery_template, ytdlp_template, sink, quality, ffmpeg_path, ffmpeg_lib_dir,
                                        subtitle_lang, subtitle_embed, write_cover, music_opts)
        except BaseException as e:
            result["err"] = e

    w = threading.Thread(target=work, name="dl-" + tid_str, daemon=True)
    w.start()
    active_threads[tid_str] = w.ident
    try:
        while w.is_alive():
            w.join(0.25)
            if tid_str in cancelled_ids:
                _hard_stop(tid_str, w)
                return CANCEL_RESULT
        if tid_str in cancelled_ids:
            return CANCEL_RESULT
        err = result.get("err")
        if err is not None and not isinstance(err, CancelledDownload):
            raise err
        out = result.get("out", "")
        try:
            vline = "[sürümler] %s • %s • python %s" % (get_versions(), get_curl_cffi_info(), sys.version.split()[0])
        except Exception:
            vline = ""
        return (vline + "\n" + out) if vline else out
    finally:
        active_threads.pop(tid_str, None)
        if not w.is_alive():
            cancelled_ids.discard(tid_str)
            with _socks_lock:
                _socks.pop(tid_str, None)
