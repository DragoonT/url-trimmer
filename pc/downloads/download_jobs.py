from pathlib import Path
import sys
import threading
import uuid
import tempfile
import subprocess
import re
from urllib.parse import urlparse
from pc.app.app_paths import app_dir, run_hidden, hidden_subprocess_kwargs

jobs = {}
lock = threading.Lock()

def user_downloads() -> Path:
    """The system Downloads folder, including a Windows folder moved to OneDrive."""
    if sys.platform == "win32":
        try:
            import ctypes
            from ctypes import wintypes
            class GUID(ctypes.Structure):
                _fields_ = [
                    ("Data1", wintypes.DWORD),
                    ("Data2", wintypes.WORD),
                    ("Data3", wintypes.WORD),
                    ("Data4", ctypes.c_ubyte * 8),
                ]
            # FOLDERID_Downloads
            folder_id = GUID(0x374DE290, 0x123F, 0x4565, (ctypes.c_ubyte * 8)(0x91, 0x64, 0x39, 0xC4, 0x92, 0x5E, 0x46, 0x7B))
            shell32 = ctypes.windll.shell32
            ole32 = ctypes.windll.ole32
            ole32.CoTaskMemFree.argtypes = [ctypes.c_void_p]
            shell32.SHGetKnownFolderPath.argtypes = [
                ctypes.POINTER(GUID), wintypes.DWORD, wintypes.HANDLE, ctypes.POINTER(ctypes.c_void_p),
            ]
            shell32.SHGetKnownFolderPath.restype = ctypes.HRESULT
            raw = ctypes.c_void_p()
            if shell32.SHGetKnownFolderPath(ctypes.byref(folder_id), 0, None, ctypes.byref(raw)) == 0 and raw.value:
                folder = Path(ctypes.wstring_at(raw))
                ole32.CoTaskMemFree(raw)
                return folder
        except Exception:
            pass
    return Path.home() / "Downloads"

AUDIO_TYPES = ("mp3", "m4a", "ogg", "opus", "flac", "wav", "aac")
VIDEO_TYPES = ("mp4", "webm", "mkv", "mov")
IMAGE_TYPES = ("jpg", "png", "webp", "bmp", "tiff")


def trim_save_dir(fmt: str) -> Path:
    kind = "music" if fmt in AUDIO_TYPES or fmt == "music" else "image" if fmt in ("image", "gif") else "video"
    folder = user_downloads() / "TrimPlaylist" / kind
    folder.mkdir(parents=True, exist_ok=True)
    return folder


def ready_cookie_file(path):
    """Rewrite Netscape lines yt-dlp rejects, without changing the saved cookie file."""
    if path is None:
        return None
    path = Path(path)
    try:
        text = path.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return path
    fixed = []
    changed = False
    for line in text.splitlines():
        prefix = ""
        body = line
        if line.startswith("#HttpOnly_"):
            prefix = "#HttpOnly_"
            body = line[len(prefix):]
        elif not line or line.startswith("#"):
            fixed.append(line)
            continue
        parts = body.split("\t")
        if len(parts) >= 7:
            domain = parts[0]
            flag = parts[1].upper()
            if flag == "TRUE" and domain and not domain.startswith("."):
                parts[0] = "." + domain
                parts[1] = "TRUE"
                changed = True
            elif flag == "FALSE" and domain.startswith("."):
                parts[0] = domain.lstrip(".")
                parts[1] = "FALSE"
                changed = True
            line = prefix + "\t".join(parts)
        fixed.append(line)
    if not changed:
        return path
    folder = app_dir() / "output" / "cookie-ready"
    folder.mkdir(parents=True, exist_ok=True)
    ready = folder / (path.stem + ".txt")
    ready.write_text("\n".join(fixed) + "\n", encoding="utf-8")
    return ready

def x_status_media(url):
    """X hides some posts from yt-dlp's logged-out lookup. Read the public video address."""
    host = (urlparse(url).hostname or '').lower()
    if not (host == 'x.com' or host.endswith('.x.com') or host == 'twitter.com' or host.endswith('.twitter.com')):
        return None
    match = re.search(r'/status/(\d+)', url)
    if not match:
        return None
    import json
    import urllib.request
    request = urllib.request.Request(
        'https://api.fxtwitter.com/i/status/' + match.group(1),
        headers={'User-Agent': 'Mozilla/5.0'},
    )
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            tweet = json.loads(response.read().decode()).get('tweet') or {}
    except Exception:
        return None
    videos = ((tweet.get('media') or {}).get('videos')) or []
    if not videos:
        return None
    video = videos[0]
    best = video.get('url') or ''
    best_rate = -1
    for variant in video.get('variants') or []:
        rate = int(variant.get('bitrate') or 0)
        if variant.get('content_type') == 'video/mp4' and variant.get('url') and rate >= best_rate:
            best = variant['url']
            best_rate = rate
    if urlparse(best).scheme not in ('http', 'https'):
        return None
    title = re.sub(r'\s+', ' ', str(tweet.get('text') or match.group(1))).strip()[:180]
    return {'title': title or match.group(1), 'url': best, 'duration': video.get('duration')}


def page_url(raw):
    """Accept a pasted site address, with or without https, from any host."""
    text = str(raw or '').strip()
    match = re.search(r'https?://[^\s<>"\']+', text)
    if match:
        return match.group(0).rstrip(').,;]')
    if re.fullmatch(r'(?:www\.)?[A-Za-z0-9.-]+\.[A-Za-z]{2,}(?:[/:?#]\S*)?', text):
        return 'https://' + text
    raise ValueError('Enter a valid video or playlist URL')


def cookie_file_for_host(host):
    """A saved cookies.txt whose domain matches this site, if one exists."""
    host = (host or '').lower().lstrip('.')
    if not host:
        return None
    folder = app_dir() / 'cookies'
    if not folder.is_dir():
        return None
    for path in sorted(folder.glob('*.txt')):
        if path.name.lower() == 'readme.txt':
            continue
        try:
            lines = path.read_text(encoding='utf-8', errors='replace').splitlines()
        except OSError:
            continue
        for line in lines:
            if line.startswith('#HttpOnly_'):
                line = line[len('#HttpOnly_'):]
            if not line or line.startswith('#'):
                continue
            domain = line.split('\t', 1)[0].lstrip('.').lower()
            if domain and (host == domain or host.endswith('.' + domain)):
                return ready_cookie_file(path)
    return None


def needs_sign_in(message):
    text = str(message).lower()
    return any(word in text for word in (
        'nsfw', 'authentication', 'sign in', 'log in', 'login required',
        'cookies', 'age-restricted', 'age restricted', 'confirm your age',
        'not authorized', 'private video', 'not a bot',
    ))


def retry_bot_check(action, can_retry=lambda: True):
    """YouTube's bot check is intermittent, so try again before asking for sign-in."""
    for attempt in range(3):
        try:
            return action()
        except Exception as exc:
            if attempt == 2 or 'not a bot' not in str(exc).lower() or not can_retry():
                raise


def platform_for_url(url):
    host = (urlparse(url).hostname or '').lower()
    if 'youtube.com' in host or host == 'youtu.be' or host.endswith('.youtu.be'):
        return 'youtube'
    if 'facebook.com' in host:
        return 'facebook'
    if 'instagram.com' in host:
        return 'instagram'
    if host == 'x.com' or host.endswith('.x.com') or 'twitter.com' in host:
        return 'x'
    if 'tiktok.com' in host:
        return 'tiktok'
    if 'twitch.tv' in host:
        return 'twitch'
    return ''


def friendly_error(message, url=''):
    text = str(message)
    platform = platform_for_url(url)
    if platform and needs_sign_in(text):
        name = {'youtube': 'YouTube', 'facebook': 'Facebook', 'instagram': 'Instagram', 'x': 'X', 'tiktok': 'TikTok', 'twitch': 'Twitch'}[platform]
        return name + ' asked to sign in. Sign in, then start the download again.'
    return text


def save_thumb(info, title, folder, ffmpeg):
    url = str((info or {}).get('thumbnail') or '')
    if not url.startswith('http'):
        return
    destination = Path(folder) / (title + ' cover.jpg')
    if destination.exists():
        return
    try:
        import urllib.request
        request = urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0'})
        with tempfile.TemporaryDirectory() as scratch:
            source = Path(scratch) / 'cover'
            with urllib.request.urlopen(request, timeout=30) as response:
                source.write_bytes(response.read(20 * 1024 * 1024))
            run_hidden([ffmpeg, '-y', '-hide_banner', '-loglevel', 'error', '-i', str(source), '-frames:v', '1', str(destination)],
                       capture_output=True, check=True)
    except Exception:
        destination.unlink(missing_ok=True)


def download_cookie_path(data):
    if data.get('auth_source', 'cookie') not in ('cookie', 'platform', 'extension', 'none'):
        raise ValueError('Choose a valid authentication method')
    if data.get('auth_source', 'cookie') == 'none':
        return None
    if data.get('auth_source') in ('platform', 'extension'):
        import pc.accounts.account_connections as account_connections
        platform = data.get('platform')
        path = account_connections.cookie_path(platform)
        if not any(a['platform'] == platform and a['connected'] for a in account_connections.list_accounts()):
            return None
        return ready_cookie_file(path)
    cookie = str(data.get('cookies', '')).strip()
    if not cookie:
        return None
    if Path(cookie).name != cookie or '/' in cookie or '\\' in cookie or not cookie.lower().endswith('.txt') or cookie.lower() == 'readme.txt':
        raise ValueError('Choose a cookie filename from cookies/')
    path = app_dir() / 'cookies' / cookie
    if not path.is_file():
        raise ValueError('Cookies file not found in cookies/')
    return ready_cookie_file(path)


def preview_download(data):
    url = page_url(data.get('url', ''))
    cookie = download_cookie_path(data)
    allow_saved = data.get('auth_source', 'cookie') != 'none'
    job_id = uuid.uuid4().hex
    with lock:
        jobs[job_id] = {'status': 'running', 'message': 'Preparing URL', 'percent': 0, 'files': []}
    def read(cookie_path):
        import yt_dlp
        # Preview must expand a playlist so the user can choose one video or the
        # entire list.  This only reads metadata; it never downloads media.
        options = {'quiet': True, 'extract_flat': 'in_playlist', 'skip_download': True,
                   'noplaylist': False, 'js_runtimes': {'deno': {}, 'node': {}}, 'socket_timeout': 30}
        if cookie_path:
            options['cookiefile'] = str(cookie_path)
        with yt_dlp.YoutubeDL(options) as downloader:
            return downloader.extract_info(url, download=False)
    def worker():
        nonlocal cookie
        try:
            with lock:
                jobs[job_id].update(percent=20, message='Connecting to platform')
            with lock:
                jobs[job_id].update(percent=45, message='Reading video or playlist')
            try:
                info = retry_bot_check(lambda: read(cookie))
            except Exception as exc:
                saved = cookie_file_for_host(urlparse(url).hostname) if allow_saved and cookie is None else None
                if saved and needs_sign_in(exc):
                    cookie = saved
                    info = read(cookie)
                else:
                    media = x_status_media(url)
                    if not media:
                        raise
                    info = {'title': media['title'], 'webpage_url': url, 'duration': media['duration']}
            with lock:
                jobs[job_id].update(percent=80, message='Preparing available tracks')
            is_playlist = info.get('_type') in ('playlist', 'multi_video')
            items = []
            if is_playlist:
                for index, entry in enumerate(info.get('entries') or [], 1):
                    available = bool(entry and entry.get('url') and entry.get('title') not in ('[Private video]', '[Deleted video]'))
                    items.append({'index': index, 'title': (entry or {}).get('title') or 'Unavailable item',
                                  'available': available, 'duration': (entry or {}).get('duration'),
                                  'url': (entry or {}).get('webpage_url') or (entry or {}).get('url', '')})
            if not is_playlist:
                items = [{'index': 1, 'title': info.get('title') or 'Online track', 'available': True,
                          'url': info.get('webpage_url') or url, 'duration': info.get('duration')}]
            for item in items:
                if urlparse(item['url']).scheme not in ('http', 'https') and re.fullmatch(r'[\w-]{11}', item['url']):
                    item['url'] = 'https://www.youtube.com/watch?v=' + item['url']
                if urlparse(item['url']).scheme not in ('http', 'https'):
                    item['available'] = False
            with lock:
                jobs[job_id].update(status='complete', percent=100, is_playlist=is_playlist, items=items,
                                    cookies=cookie.name if cookie else '', 
                                    title=info.get('title') or 'Playlist', message='Choose items to download')
        except Exception as exc:
            with lock:
                jobs[job_id].update(status='error', message=friendly_error(exc, url), sign_in=platform_for_url(url) if needs_sign_in(exc) else '')
    threading.Thread(target=worker, daemon=True).start()
    return job_id


def start_download(data):
    url = page_url(data.get('url', ''))
    mode = data.get('mode', 'full')
    fmt = data.get('format', 'video')
    quality = str(data.get('quality', 'best'))
    image_type = str(data.get('image_type', 'jpg')).lower()
    if image_type == 'jpeg':
        image_type = 'jpg'
    video_type = str(data.get('video_type', 'mp4')).lower()
    audio_type = str(data.get('audio_type', 'mp3')).lower()
    if fmt == 'mp4':
        fmt = 'video'
    elif fmt == 'mp3':
        fmt = 'music'
        audio_type = 'mp3'
    if mode not in ('full', 'trim') or fmt not in ('video', 'music', 'image', 'gif'):
        raise ValueError('Invalid mode or format')
    if fmt == 'video' and video_type not in VIDEO_TYPES:
        raise ValueError('Choose mp4, webm, mkv, or mov')
    if fmt == 'music' and audio_type not in AUDIO_TYPES:
        raise ValueError('Choose mp3, m4a, ogg, opus, flac, wav, or aac')
    allowed_quality = {
        'image': ('best', '1920', '1280', '720', '480'),
        'gif': ('best', '720', '480', '360', '240'),
    }.get(fmt, ('best', '1080', '720', '480', '360'))
    if fmt != 'music' and quality not in allowed_quality:
        raise ValueError('Invalid quality')
    if fmt == 'image' and image_type not in IMAGE_TYPES:
        raise ValueError('Choose jpg, png, webp, bmp, or tiff')
    saved_ext = image_type if fmt == 'image' else audio_type if fmt == 'music' else video_type if fmt == 'video' else fmt
    audio_quality = str(data.get('audio_quality', 'best'))
    if fmt == 'music' and audio_type in ('mp3', 'm4a', 'ogg', 'opus', 'aac') and audio_quality not in ('best', '320', '256', '192', '128', '96', '64'):
        raise ValueError('Invalid music quality')
    import math
    volume = float(data.get('volume', 1))
    if not math.isfinite(volume) or not 0 <= volume <= 10:
        raise ValueError('Volume must be between 0 and 10')
    def seconds(value):
        parts = str(value).split(':')
        if not 1 <= len(parts) <= 3:
            raise ValueError('Use seconds, MM:SS or HH:MM:SS')
        result = 0.0
        for part in parts:
            result = result * 60 + float(part)
        return result
    selection = data.get('selected_items')
    if selection is not None:
        if not isinstance(selection, list) or not selection or len(selection) > 1000 or any(type(i) is not int or i < 1 for i in selection):
            raise ValueError('Choose at least one valid playlist item')
        selection = sorted(set(selection))
        if mode == 'trim' and len(selection) != 1:
            raise ValueError('Choose exactly one item for Trim mode')
    start = end = None
    if mode == 'trim':
        start, end = seconds(data.get('start', '')), seconds(data.get('end', ''))
        if start < 0 or end <= start:
            raise ValueError('End must be after start')
        if data.get('playlist'):
            raise ValueError('Trim supports one video; use full mode for a playlist')
    cookie_path = download_cookie_path(data)
    job_id = uuid.uuid4().hex
    jobs[job_id] = {'status': 'running', 'percent': 0, 'message': 'Getting video information', 'files': [], 'paths': []}
    def update(**values):
        with lock:
            jobs[job_id].update(values)
    def item_position(info):
        current = len(jobs[job_id]['files']) + 1
        total = len(selection) if selection else ((info.get('playlist_count') or info.get('n_entries')) if data.get('playlist') else 1)
        return current, int(total) if total else None
    def report(stage, info, percent):
        current, total = item_position(info)
        update(stage=stage, item=current, total=total, percent=percent,
               message=f'{stage} {current}/{total or "?"} · {info.get("title", "")}')
    def worker():
        try:
            import yt_dlp
            import imageio_ffmpeg
            import re
            ffmpeg = imageio_ffmpeg.get_ffmpeg_exe()
            output = trim_save_dir(fmt)
            scratch = app_dir() / 'output'
            scratch.mkdir(exist_ok=True)
            def hook(d):
                total = d.get('total_bytes') or d.get('total_bytes_estimate') or 0
                pct = d.get('downloaded_bytes', 0) / total * 100 if total else 0
                report('Downloading', d.get('info_dict', {}), round(min(100, pct), 1))
            with tempfile.TemporaryDirectory(dir=scratch, prefix='.download-') as temporary:
                options = {'outtmpl': str(Path(temporary) / '%(id)s.%(ext)s'), 'noplaylist': not bool(data.get('playlist') or selection), 'progress_hooks': [hook], 'quiet': True, 'ffmpeg_location': ffmpeg, 'js_runtimes': {'deno': {}, 'node': {}}}
                # noplaylist alone does not limit a playlist-only URL.
                if selection:
                    options['playlist_items'] = ','.join(map(str, selection))
                elif not data.get('playlist'):
                    options['playlist_items'] = '1'
                cap = '' if quality == 'best' or fmt in ('image', 'gif', 'music') else '[height<=' + quality + ']'
                # A site that does not report a height still has to match, or the
                # download stops even though the page has a video.
                if fmt == 'music':
                    options['format'] = 'bestaudio/best'
                elif fmt in ('image', 'gif'):
                    options['format'] = 'bestvideo+bestaudio/best/best'
                else:
                    options['format'] = 'bestvideo' + cap + '+bestaudio/best' + cap + '/best' + cap + '/best'
                if cookie_path:
                    options['cookiefile'] = str(cookie_path)
                class Export(yt_dlp.postprocessor.PostProcessor):
                    def run(self, info):
                        source = info.get('filepath') or info.get('_filename')
                        single = not data.get('playlist') and (not selection or len(selection) == 1)
                        title = str(data.get('name', '')).strip() if single else ''
                        title = title or info.get('title') or info['id']
                        title = re.sub(r'[<>:"/\\|?*\x00-\x1f]', '-', title).strip().rstrip('.')[:180] or info['id']
                        destination = output / (title + '.' + saved_ext)
                        counter = 2
                        while destination.exists():
                            destination = output / (title + ' (' + str(counter) + ').' + saved_ext)
                            counter += 1
                        report('Exporting', info, 0)
                        cmd = [ffmpeg, '-y', '-hide_banner', '-loglevel', 'error']
                        if start is not None:
                            cmd += ['-ss', str(start)]
                        cmd += ['-i', source]
                        if end is not None:
                            cmd += ['-t', str(end-start)]
                        if fmt in ('image', 'gif'):
                            cmd += picture_export_args(fmt, image_type, quality)
                        else:
                            if volume != 1:
                                cmd += ['-af', f'volume={volume},alimiter=limit=0.95:level=false']
                            cmd += media_export_args(saved_ext, audio_quality)
                        duration = end - start if end is not None else info.get('duration')
                        if not duration:
                            probe = run_hidden([ffmpeg, '-hide_banner', '-i', source], capture_output=True, text=True, encoding='utf-8', errors='replace')
                            match = re.search(r'Duration: (\d+):(\d+):(\d+(?:\.\d+)?)', probe.stderr)
                            if match:
                                h, m, sec = map(float, match.groups())
                                duration = h * 3600 + m * 60 + sec
                        export_with_progress(cmd, destination, duration,
                                             lambda percent: report('Exporting', info, percent))
                        if data.get('thumb'):
                            save_thumb(info, destination.stem, output, ffmpeg)
                        with lock:
                            jobs[job_id]['files'].append(destination.name)
                            jobs[job_id]['paths'].append(str(destination))
                        return [], info
                def fetch(cookie_file):
                    if cookie_file:
                        options['cookiefile'] = str(cookie_file)
                    else:
                        options.pop('cookiefile', None)
                    with yt_dlp.YoutubeDL(options) as downloader:
                        downloader.add_post_processor(Export(downloader), when='after_move')
                        downloader.download([url])
                try:
                    retry_bot_check(lambda: fetch(cookie_path), lambda: not jobs[job_id]['files'])
                except Exception as exc:
                    saved = None
                    if data.get('auth_source', 'cookie') != 'none' and cookie_path is None and needs_sign_in(exc):
                        saved = cookie_file_for_host(urlparse(url).hostname)
                    if saved:
                        fetch(saved)
                    else:
                        media = x_status_media(url)
                        if not media:
                            raise
                        import urllib.request
                        source = Path(temporary) / 'x-status.mp4'
                        request = urllib.request.Request(media['url'], headers={'User-Agent': 'Mozilla/5.0'})
                        with urllib.request.urlopen(request, timeout=60) as response, open(source, 'wb') as output:
                            while True:
                                chunk = response.read(64 * 1024)
                                if not chunk:
                                    break
                                output.write(chunk)
                        with yt_dlp.YoutubeDL({'quiet': True}) as downloader:
                            Export(downloader).run({
                                'filepath': str(source),
                                'title': media['title'],
                                'id': 'x-status',
                                'duration': media['duration'],
                            })
            saved_kind = 'music' if fmt == 'music' else 'image' if fmt in ('image', 'gif') else 'video'
            update(status='complete', percent=100, message='Saved to Download/TrimPlaylist/' + saved_kind + '/')
        except Exception as exc:
            update(status='error', message=friendly_error(exc, url), sign_in=platform_for_url(url) if needs_sign_in(exc) else '')
    threading.Thread(target=worker, daemon=True).start()
    return job_id

def get_job(job_id):
    with lock:
        result = dict(jobs.get(job_id, {'status': 'error', 'message': 'Download not found'}))
        if 'files' in result:
            result['files'] = list(result['files'])
        if 'paths' in result:
            result['paths'] = list(result['paths'])
        return result


def media_export_args(saved_ext, audio_quality):
    """ffmpeg arguments for the chosen video or music file type."""
    if saved_ext in AUDIO_TYPES:
        args = ['-vn']
        if saved_ext == 'mp3':
            args += ['-c:a', 'libmp3lame']
        elif saved_ext in ('m4a', 'aac'):
            args += ['-c:a', 'aac']
        elif saved_ext == 'ogg':
            args += ['-c:a', 'libvorbis']
        elif saved_ext == 'opus':
            args += ['-c:a', 'libopus']
        elif saved_ext == 'flac':
            args += ['-c:a', 'flac']
        else:
            args += ['-c:a', 'pcm_s16le']
        if saved_ext in ('mp3', 'm4a', 'ogg', 'opus', 'aac'):
            args += ['-q:a', '0'] if audio_quality == 'best' and saved_ext == 'mp3' else ['-b:a', ('192' if audio_quality == 'best' else audio_quality) + 'k']
        return args
    if saved_ext == 'webm':
        return ['-c:v', 'libvpx-vp9', '-b:v', '0', '-crf', '32', '-c:a', 'libopus']
    args = ['-c:v', 'libx264', '-preset', 'fast', '-pix_fmt', 'yuv420p', '-c:a', 'aac']
    if saved_ext in ('mp4', 'mov'):
        args += ['-movflags', '+faststart']
    return args


def picture_export_args(fmt, image_type, quality):
    """ffmpeg arguments that turn the downloaded file into a still image or a GIF."""
    if fmt == 'gif':
        width = '720' if quality == 'best' else quality
        fps = {'best': '12', '720': '12', '480': '10', '360': '8', '240': '8'}[quality]
        return ['-an', '-filter_complex', f'fps={fps},scale={width}:-1:flags=lanczos,split[s0][s1];[s0]palettegen=stats_mode=diff[p];[s1][p]paletteuse=dither=bayer', '-loop', '0']
    args = ['-frames:v', '1', '-an']
    if quality != 'best':
        args += ['-vf', f'scale={quality}:{quality}:force_original_aspect_ratio=decrease']
    if image_type == 'jpg':
        args += ['-q:v', '2']
    elif image_type == 'webp':
        args += ['-quality', '80']
    return args


def export_with_progress(cmd, destination, duration, on_progress):
    """Stream FFmpeg progress; reserve 100% for a successful process exit."""
    on_progress(0 if duration else None)
    with tempfile.TemporaryFile() as errors:
        process = subprocess.Popen(
            cmd + ['-nostats', '-stats_period', '0.2', '-progress', 'pipe:1', str(destination)],
            stdout=subprocess.PIPE, stderr=errors, text=True, encoding='utf-8',
            errors='replace', **hidden_subprocess_kwargs())
        try:
            for line in process.stdout:
                key, _, value = line.strip().partition('=')
                if key == 'out_time_us' and duration:
                    try:
                        percent = max(0, min(99.9, int(value) / (float(duration) * 1_000_000) * 100))
                    except ValueError:
                        continue
                    on_progress(round(percent, 1))
            return_code = process.wait()
        finally:
            process.stdout.close()
            if process.poll() is None:
                process.kill()
                process.wait()
        if return_code:
            errors.seek(0)
            detail = errors.read().decode('utf-8', errors='replace').strip()
            raise RuntimeError(detail or f'FFmpeg export failed ({return_code})')
    on_progress(100)
