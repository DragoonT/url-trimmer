package com.dragoon.trimplaylist

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/** Saves YouTube (InnerTube), direct media files, or any yt-dlp site onto this phone. */
object PhoneDownload {
    private const val CHROME = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
    private const val TAG = "PhoneDownload"
    private val engineReady = AtomicBoolean(false)

    data class Item(
        val title: String,
        val url: String,
        val ext: String,
        val video: Boolean,
        val audioUrl: String? = null,
        val fallbackUrl: String? = null,
        val artist: String = "",
        val durationMs: Int = 0,
        val thumbUrl: String = "",
        /** When true, [url] is a page URL and [save] runs yt-dlp instead of a raw HTTP fetch. */
        val ytdlp: Boolean = false,
        val maxHeight: Int = 0,
        val cookiesFile: String? = null,
        val cookieHeader: String? = null,
    )

    fun initEngine(context: Context) {
        if (engineReady.get()) return
        synchronized(this) {
            if (engineReady.get()) return
            try {
                YoutubeDL.getInstance().init(context)
                FFmpeg.getInstance().init(context)
                engineReady.set(true)
            } catch (error: Exception) {
                Log.e(TAG, "yt-dlp init failed", error)
            }
        }
    }

    /**
     * The copy shipped inside youtubedl-android 0.18.1 is yt-dlp 2025.11.12.
     * YouTube rejects that build (403 / "page needs to be reloaded"). Replace it
     * with the current official stable release, at most once a week.
     */
    fun refreshEngine(context: Context) {
        initEngine(context)
        ensureEngine()
        val stamp = File(context.noBackupFilesDir, "ytdlp-stable-refreshed.txt")
        val week = 7L * 24 * 60 * 60 * 1000
        if (stamp.exists() && System.currentTimeMillis() - stamp.lastModified() < week) return
        val status = YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
        Log.i(TAG, "yt-dlp update: $status ${YoutubeDL.getInstance().versionName(context)}")
        stamp.writeText("${status ?: "ok"}\n${YoutubeDL.getInstance().versionName(context).orEmpty()}\n")
    }

    /** A pasted address from any site, including one that omitted https. */
    fun normalizePageUrl(raw: String): String {
        val text = raw.trim()
        val found = Regex("""https?://\S+""").find(text)?.value?.trimEnd(')', '.', ',', ';', ']')
        if (found != null) return found
        if (Regex("""(?:www\.)?[A-Za-z0-9.-]+\.[A-Za-z]{2,}(?:[/:?#]\S*)?""").matches(text)) return "https://$text"
        error("Enter a video or playlist URL")
    }

    fun items(
        pageUrl: String,
        audio: Boolean,
        maxHeight: Int,
        cookie: String?,
        cookiesFile: File? = null,
    ): List<Item> {
        val pageUrl = normalizePageUrl(pageUrl)
        val youtube = pageUrl.contains("youtube.com") || pageUrl.contains("youtu.be")
        if (!youtube) return listOf(genericItem(pageUrl, audio, maxHeight, cookie, cookiesFile))
        // Browser playback still works when this direct googlevideo link returns 403.
        // Save through yt-dlp, the same way the Windows app does.
        val list = Regex("[?&]list=([A-Za-z0-9_-]+)").find(pageUrl)?.groupValues?.get(1)
        val pages = if (list != null) {
            playlistIds(list, cookie).map { watchUrl(it) }
        } else {
            listOf(watchUrl(videoId(pageUrl) ?: error("That YouTube link has no video")))
        }
        return pages.map { ytdlpItem(it, audio, maxHeight, cookie, cookiesFile) }
    }

    private fun watchUrl(id: String) = "https://www.youtube.com/watch?v=$id"

    private fun genericItem(
        pageUrl: String,
        audio: Boolean,
        maxHeight: Int,
        cookie: String?,
        cookiesFile: File?,
    ): Item {
        runCatching { return directItem(pageUrl, cookie) }
        return ytdlpItem(pageUrl, audio, maxHeight, cookie, cookiesFile)
    }

    private fun ytdlpItem(
        pageUrl: String,
        audio: Boolean,
        maxHeight: Int,
        cookie: String?,
        cookiesFile: File?,
    ): Item {
        ensureEngine()
        val request = YoutubeDLRequest(pageUrl)
        applyAuth(request, cookie, cookiesFile)
        request.addOption("--no-update")
        request.addOption("--no-playlist")
        var usedCookies = cookiesFile
        val info = try {
            YoutubeDL.getInstance().getInfo(request)
        } catch (error: Exception) {
            val retry = if (cookiesFile == null && cookie.isNullOrBlank() && needsSignIn(error.message.orEmpty())) {
                hostCookieFile(pageUrl)
            } else null
            if (retry == null) {
                xFallbackItem(pageUrl)?.let { return it }
                error(shortYtdlpError(error, "Couldn't read that page"))
            }
            usedCookies = retry
            val again = YoutubeDLRequest(pageUrl)
            applyAuth(again, null, retry)
            again.addOption("--no-update")
            again.addOption("--no-playlist")
            try {
                YoutubeDL.getInstance().getInfo(again)
            } catch (second: Exception) {
                xFallbackItem(pageUrl)?.let { return it }
                error(shortYtdlpError(second, "Couldn't read that page"))
            }
        }
        val title = info.title?.takeIf { it.isNotBlank() }
            ?: pageUrl.substringBefore('?').substringAfterLast('/').ifBlank { "Download" }
        val artist = info.uploader?.takeIf { it.isNotBlank() }.orEmpty()
        val durationMs = info.duration.coerceAtLeast(0) * 1000
        val thumb = info.thumbnail?.takeIf { it.isNotBlank() }.orEmpty()
        return Item(
            title = title,
            url = pageUrl,
            ext = if (audio) "m4a" else "mp4",
            video = !audio,
            artist = artist,
            durationMs = durationMs,
            thumbUrl = thumb,
            ytdlp = true,
            maxHeight = maxHeight,
            cookiesFile = usedCookies?.absolutePath,
            cookieHeader = cookie,
        )
    }

    /** X can hide a post from yt-dlp while the video is still public. */
    private fun xFallbackItem(pageUrl: String): Item? {
        val host = runCatching { URL(pageUrl).host.orEmpty().lowercase() }.getOrDefault("")
        if (!(host == "x.com" || host.endsWith(".x.com") || host == "twitter.com" || host.endsWith(".twitter.com"))) return null
        val id = Regex("""/status/(\d+)""").find(pageUrl)?.groupValues?.get(1) ?: return null
        val body = runCatching {
            get("https://api.fxtwitter.com/i/status/$id", null, mapOf("User-Agent" to CHROME))
        }.getOrNull() ?: return null
        val tweet = JSONObject(body).optJSONObject("tweet") ?: return null
        val videos = tweet.optJSONObject("media")?.optJSONArray("videos") ?: return null
        if (videos.length() == 0) return null
        val video = videos.getJSONObject(0)
        var best = video.optString("url")
        var bestRate = -1
        val variants = video.optJSONArray("variants") ?: JSONArray()
        for (index in 0 until variants.length()) {
            val variant = variants.getJSONObject(index)
            if (variant.optString("content_type") != "video/mp4") continue
            val address = variant.optString("url")
            val rate = variant.optInt("bitrate")
            if (address.isNotBlank() && rate >= bestRate) {
                best = address
                bestRate = rate
            }
        }
        if (!best.startsWith("http")) return null
        val title = tweet.optString("text").replace('\n', ' ').trim().ifBlank { id }.take(80)
        val author = tweet.optJSONObject("author")?.optString("name").orEmpty()
        val durationMs = (video.optDouble("duration") * 1000).toInt().coerceAtLeast(0)
        return Item(title, best, "mp4", true, artist = author, durationMs = durationMs, thumbUrl = video.optString("thumbnail_url"))
    }

    private fun needsSignIn(message: String): Boolean {
        val text = message.lowercase()
        return listOf(
            "nsfw", "authentication", "sign in", "log in", "login required",
            "cookies", "age-restricted", "age restricted", "confirm your age", "not authorized",
        ).any { text.contains(it) }
    }

    /** Cookies already stored for this site, used only when the page asks for a sign-in. */
    private fun hostCookieFile(pageUrl: String): File? {
        val host = runCatching { URL(pageUrl).host.orEmpty().lowercase() }.getOrDefault("")
        if (host.isBlank()) return null
        val manager = android.webkit.CookieManager.getInstance()
        val domains = linkedSetOf(host, host.removePrefix("www.").removePrefix("m.").removePrefix("mobile."))
        val lines = ArrayList<String>()
        lines += "# Netscape HTTP Cookie File"
        domains.forEach { domain ->
            val raw = manager.getCookie("https://$domain") ?: return@forEach
            raw.split(';').map { it.trim() }.filter { it.contains('=') }.forEach { pair ->
                val name = pair.substringBefore('=').trim()
                val value = pair.substringAfter('=').trim()
                if (name.isBlank() || name.contains('\t') || value.contains('\t') || value.contains('\n')) return@forEach
                // Netscape cookies.txt requires FALSE when the domain has no leading dot.
                val cookieDomain = if (domain.startsWith(".")) domain else ".$domain"
                lines += "$cookieDomain\tTRUE\t/\tFALSE\t0\t$name\t$value"
            }
        }
        if (lines.size <= 1) return null
        val temp = File.createTempFile("ytdlp-site", ".txt")
        temp.writeText(lines.joinToString("\n") + "\n")
        return temp
    }

    private fun ensureEngine() {
        if (!engineReady.get()) error("Download engine is not ready. Restart the app and try again.")
    }

    private fun applyAuth(request: YoutubeDLRequest, cookie: String?, cookiesFile: File?) {
        val file = cookiesFile?.takeIf { it.exists() && it.length() > 0 }?.let { readyCookieFile(it) }
        if (file != null) {
            request.addOption("--cookies", file.absolutePath)
        } else if (!cookie.isNullOrBlank()) {
            request.addOption("--add-header", "Cookie:$cookie")
        }
        request.addOption("--add-header", "User-Agent:$CHROME")
    }

    /** yt-dlp rejects a Netscape line whose domain flag is TRUE without a leading dot. */
    private fun readyCookieFile(file: File): File {
        val lines = file.readLines()
        var changed = false
        val fixed = lines.map { line ->
            val prefix = if (line.startsWith("#HttpOnly_")) "#HttpOnly_" else ""
            val body = if (prefix.isEmpty()) line else line.removePrefix(prefix)
            if (body.isBlank() || (prefix.isEmpty() && body.startsWith("#"))) return@map line
            val parts = body.split('\t').toMutableList()
            if (parts.size < 7) return@map line
            val flag = parts[1].uppercase()
            if (flag == "TRUE" && parts[0].isNotBlank() && !parts[0].startsWith(".")) {
                parts[0] = "." + parts[0]
                parts[1] = "TRUE"
                changed = true
            } else if (flag == "FALSE" && parts[0].startsWith(".")) {
                parts[0] = parts[0].trimStart('.')
                parts[1] = "FALSE"
                changed = true
            }
            prefix + parts.joinToString("\t")
        }
        if (!changed) return file
        val ready = File(file.parentFile, file.nameWithoutExtension + "-ready.txt")
        ready.writeText(fixed.joinToString("\n") + "\n")
        return ready
    }

    private fun shortYtdlpError(error: Exception, fallback: String): String {
        val text = error.message.orEmpty()
        val line = text.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("ERROR:") }
            ?: text.lineSequence().map { it.trim() }.lastOrNull { it.isNotBlank() && !it.startsWith("WARNING:") }
        return line?.removePrefix("ERROR:")?.trim()?.take(220)?.ifBlank { null } ?: fallback
    }

    fun catalog(pageUrl: String, cookie: String?): List<Pair<String, String>> {
        val pageUrl = normalizePageUrl(pageUrl)
        val youtube = pageUrl.contains("youtube.com") || pageUrl.contains("youtu.be")
        if (!youtube) {
            val name = pageUrl.substringBefore('?').substringAfterLast('/').ifBlank { "Online" }
            return listOf(name to pageUrl)
        }
        val list = Regex("[?&]list=([A-Za-z0-9_-]+)").find(pageUrl)?.groupValues?.get(1)
        if (list != null) {
            return playlistEntries(list, cookie).map { (id, title) -> title to "https://www.youtube.com/watch?v=$id" }
        }
        val id = videoId(pageUrl) ?: error("That YouTube link has no video")
        val title = runCatching { stream(id, false, 0, cookie).title.substringBefore(" · ") }.getOrDefault(id)
        return listOf(title to "https://www.youtube.com/watch?v=$id")
    }

    data class Stream(val url: String, val headers: Map<String, String>, val label: String = "")

    private data class CachedStream(val stream: Stream, val at: Long)
    private val streamCache = HashMap<String, CachedStream>()

    private fun streamKey(pageUrl: String, audio: Boolean, maxHeight: Int) = "$pageUrl|$audio|$maxHeight"

    fun cachedStream(pageUrl: String, audio: Boolean, maxHeight: Int): Stream? {
        val hit = streamCache[streamKey(pageUrl, audio, maxHeight)] ?: return null
        if (System.currentTimeMillis() - hit.at > 3L * 60 * 60 * 1000) return null
        return hit.stream
    }

    /** One file the phone player can open. 4K and split streams stay blank or silent. */
    fun playback(
        context: Context,
        pageUrl: String,
        audio: Boolean,
        maxHeight: Int,
        cookie: String?,
        cookiesFile: File?,
    ): Stream {
        val youtube = pageUrl.contains("youtube.com") || pageUrl.contains("youtu.be")
        if (!youtube) return Stream(pageUrl, emptyMap())
        cachedStream(pageUrl, audio, maxHeight)?.let { return it }
        initEngine(context)
        val id = videoId(pageUrl) ?: error("That YouTube link has no video")
        val request = YoutubeDLRequest(watchUrl(id))
        applyAuth(request, cookie, cookiesFile)
        request.addOption("--no-update")
        request.addOption("--no-playlist")
        if (audio) {
            request.addOption("-f", "ba[ext=m4a]/ba[acodec^=mp4a]/b[ext=mp4]/b")
        } else {
            val height = if (maxHeight > 0) maxHeight else 1080
            request.addOption(
                "-f",
                "b[vcodec^=avc1][height<=$height]/b[ext=mp4][height<=$height]/b[height<=$height]/b",
            )
        }
        val info = try {
            YoutubeDL.getInstance().getInfo(request)
        } catch (error: Exception) {
            error(shortYtdlpError(error, "Couldn't open that stream"))
        }
        val url = info.url?.takeIf { it.isNotBlank() } ?: error("Couldn't open a stream this phone can play")
        val headers = linkedMapOf(
            "User-Agent" to CHROME,
            "Referer" to "https://www.youtube.com/",
        )
        info.httpHeaders?.forEach { (key, value) ->
            if (!value.isNullOrBlank()) headers[key] = value
        }
        val label = when {
            info.height > 0 -> "${info.height}p"
            !info.resolution.isNullOrBlank() -> info.resolution.orEmpty()
            audio -> "Audio"
            else -> "Source"
        }
        val stream = Stream(url, headers, label)
        streamCache[streamKey(pageUrl, audio, maxHeight)] = CachedStream(stream, System.currentTimeMillis())
        return stream
    }

    data class Info(val title: String, val artist: String, val durationMs: Int, val thumbUrl: String)

    /** Title, channel, duration, and thumbnail for Online rows (YouTube page URLs). */
    fun info(pageUrl: String, cookie: String?): Info {
        val youtube = pageUrl.contains("youtube.com") || pageUrl.contains("youtu.be")
        if (!youtube) {
            val name = pageUrl.substringBefore('?').substringAfterLast('/').ifBlank { "Online" }
            return Info(name, "Online", 0, "")
        }
        val id = videoId(pageUrl) ?: error("That YouTube link has no video")
        val body = """{"videoId":"$id","context":{"client":{"clientName":"ANDROID","clientVersion":"20.10.38","androidSdkVersion":30,"hl":"en","gl":"US"}}}"""
        val headers = mapOf("User-Agent" to "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip")
        val player = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        var text = post(player, body, null, headers)
        var root = JSONObject(text)
        var status = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
        if (status == "LOGIN_REQUIRED" && !cookie.isNullOrBlank()) {
            text = post(player, body, cookie, headers)
            root = JSONObject(text)
            status = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
        }
        val details = root.optJSONObject("videoDetails")
        val title = details?.optString("title").orEmpty().ifBlank { id }
        val artist = details?.optString("author").orEmpty().ifBlank { "YouTube" }
        val durationMs = (details?.optString("lengthSeconds")?.toIntOrNull() ?: 0).coerceAtLeast(0) * 1000
        val thumbUrl = thumbnailUrl(details, id)
        return Info(title, artist, durationMs, thumbUrl)
    }

    private fun thumbnailUrl(details: JSONObject?, id: String): String {
        val rows = details?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        var best = ""
        var bestArea = 0
        if (rows != null) {
            for (i in 0 until rows.length()) {
                val item = rows.optJSONObject(i) ?: continue
                val url = item.optString("url")
                if (url.isBlank()) continue
                val area = item.optInt("width") * item.optInt("height")
                if (area >= bestArea) {
                    bestArea = area
                    best = url
                }
            }
        }
        return best.ifBlank { "https://i.ytimg.com/vi/$id/hqdefault.jpg" }
    }

    private fun videoId(url: String) = Regex("(?:v=|youtu\\.be/|shorts/|embed/)([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1)

    private fun playlistIds(id: String, cookie: String?): List<String> {
        val entries = playlistEntries(id, cookie)
        if (entries.isEmpty()) error("No videos were found in that playlist")
        return entries.map { it.first }
    }

    private fun playlistEntries(id: String, cookie: String?): List<Pair<String, String>> {
        val fromApi = runCatching {
            val body = """{"browseId":"VL$id","context":{"client":{"clientName":"WEB","clientVersion":"2.20250301.01.00","hl":"en"}}}"""
            entriesIn(post("https://www.youtube.com/youtubei/v1/browse?prettyPrint=false", body, cookie, mapOf("User-Agent" to CHROME)))
        }.getOrDefault(emptyList())
        if (fromApi.isNotEmpty()) return fromApi
        val page = get(
            "https://www.youtube.com/playlist?list=$id",
            cookie,
            mapOf("User-Agent" to CHROME, "Accept-Language" to "en"),
        )
        val fromPage = entriesIn(page)
        if (fromPage.isEmpty()) error("No videos were found in that playlist")
        return fromPage
    }

    /** Prefer playlist renderers so Online/Download picks match the same videos the user selected. */
    private fun entriesIn(text: String): List<Pair<String, String>> {
        val titles = linkedMapOf<String, String>()
        Regex(""""playlistVideoRenderer"\s*:\s*\{\s*"videoId"\s*:\s*"([A-Za-z0-9_-]{11})"""").findAll(text).forEach { hit ->
            val video = hit.groupValues[1]
            val window = text.substring(hit.range.first, minOf(text.length, hit.range.last + 1200))
            val name = Regex(""""title"\s*:\s*\{\s*"runs"\s*:\s*\[\s*\{\s*"text"\s*:\s*"((?:\\.|[^"\\])*)"""").find(window)?.groupValues?.get(1)
            if (video !in titles) titles[video] = if (!name.isNullOrBlank()) jsonText(name) else video
        }
        if (titles.isNotEmpty()) return titles.map { it.key to it.value }
        val marker = Regex(""""videoId":"([A-Za-z0-9_-]{11})"""")
        var from = 0
        while (from < text.length) {
            val hit = marker.find(text, from) ?: break
            val video = hit.groupValues[1]
            val window = text.substring(hit.range.last, minOf(text.length, hit.range.last + 900))
            val name = Regex(""""title":\{"runs":\[\{"text":"((?:\\.|[^"\\])*)"""").find(window)?.groupValues?.get(1)
            if (!name.isNullOrBlank() && video !in titles) titles[video] = jsonText(name)
            from = hit.range.last
        }
        return titles.map { it.key to it.value }
    }

    private fun jsonText(raw: String) = raw.replace("\\\"", "\"").replace("\\u0026", "&").replace("\\/", "/").replace("\\\\", "\\")

    private fun stream(id: String, audio: Boolean, maxHeight: Int, cookie: String?, split: Boolean = true): Item {
        val body = """{"videoId":"$id","context":{"client":{"clientName":"ANDROID","clientVersion":"20.10.38","androidSdkVersion":30,"hl":"en","gl":"US"}}}"""
        val headers = mapOf("User-Agent" to "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip")
        val player = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        var text = post(player, body, null, headers)
        var root = JSONObject(text)
        var status = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
        if (status == "LOGIN_REQUIRED" && !cookie.isNullOrBlank()) {
            text = post(player, body, cookie, headers)
            root = JSONObject(text)
            status = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
        }
        if (status == "LOGIN_REQUIRED") {
            error(if (cookie.isNullOrBlank()) "Sign in to YouTube, then start the download again" else "YouTube did not accept the saved login for this video")
        }
        val playability = root.optJSONObject("playabilityStatus")
        if (playability != null && status != "OK") error(playability.optString("reason").ifBlank { "YouTube did not allow this video" })
        val details = root.optJSONObject("videoDetails")
        val title = details?.optString("title").orEmpty().ifBlank { id }
        val artist = details?.optString("author").orEmpty()
        val durationMs = (details?.optString("lengthSeconds")?.toIntOrNull() ?: 0).coerceAtLeast(0) * 1000
        val thumb = thumbnailUrl(details, id)
        val streaming = root.optJSONObject("streamingData") ?: error("YouTube did not give a file for $title")
        val combined = runCatching { pickVideo(streaming, maxHeight).optString("url") }.getOrNull()?.takeIf { it.isNotBlank() }
        if (!audio && split) {
            val picture = pickHighVideo(streaming, maxHeight)
            val sound = runCatching { pickAudio(streaming) }.getOrNull()
            if (picture != null && sound != null) {
                val height = picture.optInt("height")
                return Item("$title · ${height}p", picture.optString("url"), "mp4", true, sound.optString("url"), combined, artist, durationMs, thumb)
            }
        }
        val chosen = if (audio) {
            // Prefer a progressive A+V file when available — more stable for Online play.
            runCatching { pickVideo(streaming, maxHeight) }.getOrNull()?.takeIf {
                it.optString("mimeType").contains("mp4") && it.optString("url").isNotBlank()
            } ?: pickAudio(streaming)
        } else pickVideo(streaming, maxHeight)
        val ext = when {
            chosen.optString("mimeType").contains("webm") && audio -> "webm"
            chosen.optString("mimeType").contains("audio") -> "m4a"
            else -> "mp4"
        }
        val address = chosen.optString("url")
        return Item(title, address, ext, !audio, fallbackUrl = combined?.takeIf { it != address }, artist = artist, durationMs = durationMs, thumbUrl = thumb)
    }

    /** Saves a remote thumbnail next to downloads so Offline/Online art still shows without streaming the page again. */
    fun saveThumb(dir: File, title: String, thumbUrl: String): String {
        if (thumbUrl.isBlank()) return ""
        return try {
            dir.mkdirs()
            val file = unique(dir, "$title cover", "jpg")
            fetchTo(file, thumbUrl, null) { }
            file.toURI().toString()
        } catch (_: Exception) {
            thumbUrl
        }
    }

    private fun pickHighVideo(streaming: JSONObject, maxHeight: Int): JSONObject? {
        val rows = streaming.optJSONArray("adaptiveFormats") ?: return null
        var best: JSONObject? = null
        for (i in 0 until rows.length()) {
            val item = rows.getJSONObject(i)
            val mime = item.optString("mimeType")
            if (!mime.startsWith("video/mp4") || !mime.contains("avc1") || item.optString("url").isBlank()) continue
            val height = item.optInt("height")
            if (height <= 0 || (maxHeight > 0 && height > maxHeight)) continue
            if (best == null || height > best.optInt("height")) best = item
        }
        return best
    }

    private fun pickAudio(streaming: JSONObject): JSONObject {
        val rows = streaming.optJSONArray("adaptiveFormats") ?: JSONArray()
        var best: JSONObject? = null
        for (i in 0 until rows.length()) {
            val item = rows.getJSONObject(i)
            if (!item.optString("mimeType").startsWith("audio/") || item.optString("url").isBlank()) continue
            val current = best
            if (current == null) {
                best = item
                continue
            }
            val itemMp4 = item.optString("mimeType").contains("mp4")
            val currentMp4 = current.optString("mimeType").contains("mp4")
            if ((itemMp4 && !currentMp4) || (itemMp4 == currentMp4 && item.optInt("bitrate") > current.optInt("bitrate"))) best = item
        }
        return best ?: error("YouTube locked this file. Sign-in covers private videos. The Windows app unlocks signed files and can cut or convert them.")
    }

    private fun pickVideo(streaming: JSONObject, maxHeight: Int): JSONObject {
        val rows = streaming.optJSONArray("formats") ?: JSONArray()
        var best: JSONObject? = null
        for (i in 0 until rows.length()) {
            val item = rows.getJSONObject(i)
            if (item.optString("url").isBlank()) continue
            val height = item.optInt("height")
            if (maxHeight > 0 && height > maxHeight) continue
            if (best == null || height > best.optInt("height")) best = item
        }
        if (best == null) {
            for (i in 0 until rows.length()) {
                val item = rows.getJSONObject(i)
                if (item.optString("url").isNotBlank()) best = item
            }
        }
        return best ?: error("YouTube locked this file. Sign-in covers private videos. The Windows app unlocks signed files and can cut or convert them.")
    }

    private fun directItem(pageUrl: String, cookie: String?): Item {
        val connection = open(pageUrl, cookie, null, CHROME)
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = true
        val code = connection.responseCode
        val type = connection.contentType.orEmpty().lowercase()
        connection.disconnect()
        if (code >= 400) error("The link returned $code")
        val path = pageUrl.substringBefore('?').substringAfterLast('/')
        val ext = path.substringAfterLast('.', "").lowercase()
        val mediaExt = ext in setOf("mp4", "m4v", "mov", "mkv", "webm", "m4a", "mp3", "aac", "opus", "wav", "flac", "ogg", "jpg", "jpeg", "png", "webp", "bmp", "tiff", "gif")
        val mediaType = type.startsWith("video/") || type.startsWith("audio/") || type.startsWith("image/") || type.contains("mpegurl")
        // A site page is often HTML, or a block page with no media type. yt-dlp reads the page.
        if (!mediaType && !mediaExt) error("That page is not a media file this phone can save")
        val video = type.startsWith("video") || type.startsWith("image") || ext in setOf("mp4", "m4v", "mov", "mkv", "webm", "jpg", "jpeg", "png", "webp", "bmp", "tiff", "gif")
        val savedExt = if (ext.length in 2..4) ext else if (video) "mp4" else "m4a"
        return Item(path.ifBlank { "Download" }, pageUrl, savedExt, video)
    }

    fun save(dir: File, item: Item, cookie: String?, onProgress: (Float) -> Unit): File {
        dir.mkdirs()
        if (item.ytdlp) return ytdlpSave(dir, item, onProgress)
        try {
            return saveParts(dir, item, cookie, onProgress)
        } catch (error: Exception) {
            val fallback = item.fallbackUrl
            if (fallback.isNullOrBlank() || error.message?.contains("403") != true) throw error
            return fetch(dir, item.title, "mp4", fallback, null, onProgress)
        }
    }

    private fun ytdlpSave(dir: File, item: Item, onProgress: (Float) -> Unit): File {
        ensureEngine()
        val token = "trim_${System.currentTimeMillis()}"
        val template = File(dir, "$token.%(ext)s").absolutePath
        val request = YoutubeDLRequest(item.url)
        applyAuth(request, item.cookieHeader, item.cookiesFile?.let { File(it) })
        request.addOption("--no-update")
        request.addOption("--no-mtime")
        request.addOption("--no-playlist")
        request.addOption("-o", template)
        if (!item.video) {
            request.addOption("-f", "bestaudio/best")
            request.addOption("-x")
            request.addOption("--audio-format", "m4a")
            request.addOption("--audio-quality", "0")
        } else {
            val height = if (item.maxHeight > 0) item.maxHeight else 1080
            // H.264 in an MP4. 4K VP9/AV1 plays as a blank picture in Android's player.
            val format = "bv*[vcodec^=avc1][height<=$height]+ba[acodec^=mp4a]/" +
                "bv*[vcodec^=avc1][height<=$height]+ba/" +
                "b[vcodec^=avc1][height<=$height]/" +
                "bv*[height<=$height]+ba/b[height<=$height]/b/best"
            request.addOption("-f", format)
            request.addOption("--merge-output-format", "mp4")
            request.addOption("-S", "res:$height,codec:h264")
        }
        onProgress(0.02f)
        try {
            YoutubeDL.getInstance().execute(request, token) { progress, _, _ ->
                val fraction = (progress / 100f).coerceIn(0f, 0.99f)
                if (fraction > 0f) onProgress(fraction)
            }
        } catch (error: Exception) {
            val retry = if (item.cookiesFile.isNullOrBlank() && item.cookieHeader.isNullOrBlank() && needsSignIn(error.message.orEmpty())) {
                hostCookieFile(item.url)
            } else null
            if (retry == null) error(shortYtdlpError(error, "yt-dlp could not download that link"))
            val again = YoutubeDLRequest(item.url)
            applyAuth(again, null, retry)
            again.addOption("--no-update")
            again.addOption("--no-mtime")
            again.addOption("--no-playlist")
            again.addOption("-o", template)
            if (!item.video) {
                again.addOption("-f", "bestaudio/best")
                again.addOption("-x")
                again.addOption("--audio-format", "m4a")
                again.addOption("--audio-quality", "0")
            } else {
                val height = if (item.maxHeight > 0) item.maxHeight else 1080
                val format = "bv*[vcodec^=avc1][height<=$height]+ba[acodec^=mp4a]/" +
                    "bv*[vcodec^=avc1][height<=$height]+ba/" +
                    "b[vcodec^=avc1][height<=$height]/" +
                    "bv*[height<=$height]+ba/b[height<=$height]/b/best"
                again.addOption("-f", format)
                again.addOption("--merge-output-format", "mp4")
                again.addOption("-S", "res:$height,codec:h264")
            }
            try {
                YoutubeDL.getInstance().execute(again, token) { progress, _, _ ->
                    val fraction = (progress / 100f).coerceIn(0f, 0.99f)
                    if (fraction > 0f) onProgress(fraction)
                }
            } catch (second: Exception) {
                error(shortYtdlpError(second, "yt-dlp could not download that link"))
            }
        }
        val produced = dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(token) }
            ?.maxByOrNull { it.lastModified() }
            ?: error("Download finished but no file was saved")
        val ext = produced.extension.ifBlank { if (item.video) "mp4" else "m4a" }
        val target = unique(dir, item.title, ext)
        if (produced.absolutePath != target.absolutePath) {
            if (target.exists()) target.delete()
            if (!produced.renameTo(target)) {
                produced.copyTo(target, overwrite = true)
                produced.delete()
            }
        }
        onProgress(1f)
        return target
    }

    private fun saveParts(dir: File, item: Item, cookie: String?, onProgress: (Float) -> Unit): File {
        val audioUrl = item.audioUrl
        if (audioUrl.isNullOrBlank()) return fetch(dir, item.title, item.ext, item.url, cookie, onProgress)
        val videoPart = unique(dir, "${item.title} picture", "mp4")
        val audioPart = unique(dir, "${item.title} sound", "m4a")
        val combined = unique(dir, item.title, "mp4")
        try {
            fetchTo(videoPart, item.url, cookie) { onProgress(it * 0.8f) }
            fetchTo(audioPart, audioUrl, cookie) { onProgress(0.8f + it * 0.15f) }
            onProgress(0.96f)
            join(videoPart, audioPart, combined)
            onProgress(1f)
        } finally {
            videoPart.delete()
            audioPart.delete()
        }
        return combined
    }

    private fun fetch(dir: File, title: String, ext: String, url: String, cookie: String?, onProgress: (Float) -> Unit): File {
        val file = unique(dir, title, ext)
        fetchTo(file, url, cookie, onProgress)
        return file
    }

    private fun fetchTo(file: File, url: String, cookie: String?, onProgress: (Float) -> Unit) {
        val host = runCatching { URL(url).host.orEmpty() }.getOrDefault("")
        val mediaCookie = if (host.endsWith("youtube.com") || host.endsWith("youtu.be")) cookie else null
        val agent = if (host.endsWith("youtube.com") || host.endsWith("youtu.be") || host.endsWith("googlevideo.com")) {
            "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"
        } else CHROME
        val connection = open(url, mediaCookie, mapOf("User-Agent" to agent))
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 20000
        connection.readTimeout = 0
        val code = connection.responseCode
        if (code >= 400) {
            connection.disconnect()
            error("Download stopped ($code)")
        }
        val total = connection.contentLengthLong
        if (total <= 0) onProgress(-1f)
        connection.inputStream.use { input ->
            FileOutputStream(file).use { output ->
                val buffer = ByteArray(64 * 1024)
                var got = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    got += count
                    if (total > 0) onProgress(got.toFloat() / total)
                }
            }
        }
        connection.disconnect()
        onProgress(1f)
    }

    private fun join(video: File, audio: File, out: File) {
        val videoSource = MediaExtractor()
        val audioSource = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            videoSource.setDataSource(video.absolutePath)
            audioSource.setDataSource(audio.absolutePath)
            val videoTrack = track(videoSource, "video/")
            val audioTrack = track(audioSource, "audio/")
            videoSource.selectTrack(videoTrack)
            audioSource.selectTrack(audioTrack)
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val videoOut = muxer.addTrack(videoSource.getTrackFormat(videoTrack))
            val audioOut = muxer.addTrack(audioSource.getTrackFormat(audioTrack))
            muxer.start()
            writeTrack(videoSource, muxer, videoOut)
            writeTrack(audioSource, muxer, audioOut)
            muxer.stop()
        } catch (error: Exception) {
            out.delete()
            throw error
        } finally {
            muxer?.release()
            videoSource.release()
            audioSource.release()
        }
    }

    private fun track(source: MediaExtractor, prefix: String): Int {
        for (index in 0 until source.trackCount) {
            val format = source.getTrackFormat(index)
            val mime = if (format.containsKey(MediaFormat.KEY_MIME)) format.getString(MediaFormat.KEY_MIME).orEmpty() else ""
            if (mime.startsWith(prefix)) return index
        }
        error("Could not join the high quality video and its audio")
    }

    private fun writeTrack(source: MediaExtractor, muxer: MediaMuxer, track: Int) {
        val buffer = ByteBuffer.allocate(4 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        while (true) {
            val size = source.readSampleData(buffer, 0)
            if (size < 0) break
            val flags = if (source.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            info.set(0, size, source.sampleTime, flags)
            muxer.writeSampleData(track, buffer, info)
            source.advance()
        }
    }

    private fun post(url: String, body: String, cookie: String?, extra: Map<String, String> = emptyMap()): String {
        val connection = open(url, cookie, extra + mapOf("Content-Type" to "application/json"))
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.outputStream.use { it.write(body.toByteArray()) }
        return read(connection)
    }

    private fun get(url: String, cookie: String?, extra: Map<String, String>): String {
        val connection = open(url, cookie, extra)
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = true
        return read(connection)
    }

    private fun read(connection: HttpURLConnection): String {
        val code = connection.responseCode
        val stream = if (code >= 400) connection.errorStream else connection.inputStream
        val text = stream?.bufferedReader()?.readText().orEmpty()
        connection.disconnect()
        if (code >= 400) error("YouTube returned $code")
        return text
    }

    private fun open(url: String, cookie: String?, extra: Map<String, String>?, agent: String = "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip"): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 20000
        connection.readTimeout = 30000
        connection.setRequestProperty("User-Agent", agent)
        if (!cookie.isNullOrBlank()) connection.setRequestProperty("Cookie", cookie)
        extra?.forEach { (key, value) -> connection.setRequestProperty(key, value) }
        return connection
    }

    fun cut(source: File, startSec: Double, endSec: Double, title: String): File {
        val ext = source.extension.ifBlank { "mp4" }
        val dest = File(source.parentFile, "${source.name}.cut.$ext")
        val probe = MediaExtractor()
        probe.setDataSource(source.absolutePath)
        val chosen = mutableListOf<Int>()
        var videoTrack = -1
        for (index in 0 until probe.trackCount) {
            val mime = probe.getTrackFormat(index).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("video/") && videoTrack < 0) videoTrack = index
            if (mime.startsWith("video/") || mime.startsWith("audio/")) chosen += index
        }
        probe.release()
        if (chosen.isEmpty()) error("Could not trim that file")
        val startUs = (startSec * 1_000_000).toLong()
        val endUs = (endSec * 1_000_000).toLong()
        var origin = startUs
        if (videoTrack >= 0) {
            val finder = MediaExtractor()
            finder.setDataSource(source.absolutePath)
            finder.selectTrack(videoTrack)
            finder.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            if (finder.sampleTime >= 0) origin = finder.sampleTime
            finder.release()
        }
        val muxer = MediaMuxer(dest.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var wrote = false
        try {
            val outputs = chosen.map { index ->
                val format = MediaExtractor().also {
                    it.setDataSource(source.absolutePath)
                }.let { extractor ->
                    val format = extractor.getTrackFormat(index)
                    extractor.release()
                    format
                }
                muxer.addTrack(format)
            }
            muxer.start()
            chosen.forEachIndexed { index, track ->
                val extractor = MediaExtractor()
                extractor.setDataSource(source.absolutePath)
                extractor.selectTrack(track)
                extractor.seekTo(origin, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val buffer = ByteBuffer.allocate(1024 * 1024)
                val info = MediaCodec.BufferInfo()
                while (true) {
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val time = extractor.sampleTime
                    if (time < 0 || time >= endUs) break
                    if (time >= origin) {
                        val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        info.set(0, size, time - origin, flags)
                        muxer.writeSampleData(outputs[index], buffer, info)
                        wrote = true
                    }
                    extractor.advance()
                }
                extractor.release()
            }
            if (!wrote) error("That range is outside the file")
            muxer.stop()
        } catch (error: Exception) {
            dest.delete()
            runCatching { muxer.release() }
            throw error
        }
        muxer.release()
        val named = unique(source.parentFile ?: dest.parentFile, title.ifBlank { source.nameWithoutExtension }, ext)
        if (!dest.renameTo(named)) dest.copyTo(named, overwrite = true).also { dest.delete() }
        source.delete()
        return named
    }

    private fun ffmpegProcess(context: Context, cmd: List<String>): Process {
        initEngine(context)
        val libDirs = LinkedHashSet<String>()
        val baseDir = File(context.noBackupFilesDir, "youtubedl-android")
        listOf(
            File(baseDir, "packages/ffmpeg/usr/lib"),
            File(baseDir, "packages/python/usr/lib"),
        ).filter { it.isDirectory }.forEach { libDirs += it.absolutePath }
        if (baseDir.isDirectory) {
            baseDir.walkTopDown().maxDepth(6)
                .filter { it.isDirectory && it.name == "lib" }
                .forEach { libDirs += it.absolutePath }
        }
        val nativeDir = context.applicationInfo.nativeLibraryDir
        if (!nativeDir.isNullOrBlank()) libDirs += nativeDir
        val pb = ProcessBuilder(cmd).redirectErrorStream(true)
        val env = pb.environment()
        val existing = env["LD_LIBRARY_PATH"].orEmpty()
        val joined = libDirs.joinToString(":")
        env["LD_LIBRARY_PATH"] = if (existing.isBlank()) joined else "$joined:$existing"
        return pb.start()
    }

    private fun findFfmpeg(context: Context): File? {
        initEngine(context)
        val unpacked = File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg")
        if (unpacked.exists() && unpacked.canExecute()) return unpacked
        val native = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        return if (native.exists()) native else null
    }

    fun namedCopy(source: File, title: String): File {
        val dir = source.parentFile ?: return source
        val ext = source.extension.ifBlank { "bin" }
        val target = unique(dir, title, ext)
        val wanted = target.nameWithoutExtension
        if (source.nameWithoutExtension == wanted) return source
        val dest = target
        if (!source.renameTo(dest)) {
            source.copyTo(dest, overwrite = true)
            source.delete()
        }
        return dest
    }

    fun exportMedia(context: Context, source: File, savedExt: String, audioQuality: String): File {
        val ffmpeg = findFfmpeg(context) ?: error("This phone cannot convert that download")
        val target = unique(source.parentFile ?: source, source.nameWithoutExtension, savedExt)
        val cmd = mutableListOf(ffmpeg.absolutePath, "-y", "-hide_banner", "-loglevel", "error", "-i", source.absolutePath)
        if (savedExt in setOf("mp3", "m4a", "ogg", "opus", "flac", "wav", "aac")) {
            cmd += "-vn"
            cmd += when (savedExt) {
                "mp3" -> listOf("-c:a", "libmp3lame")
                "m4a", "aac" -> listOf("-c:a", "aac")
                "ogg" -> listOf("-c:a", "libvorbis")
                "opus" -> listOf("-c:a", "libopus")
                "flac" -> listOf("-c:a", "flac")
                else -> listOf("-c:a", "pcm_s16le")
            }
            if (savedExt in setOf("mp3", "m4a", "ogg", "opus", "aac")) {
                if (savedExt == "mp3" && audioQuality == "best") cmd += listOf("-q:a", "0")
                else cmd += listOf("-b:a", (if (audioQuality == "best") "192" else audioQuality) + "k")
            }
        } else if (savedExt == "webm") {
            cmd += listOf("-c:v", "libvpx", "-b:v", "1M", "-c:a", "libopus")
        } else {
            cmd += listOf("-c:v", "libx264", "-preset", "fast", "-pix_fmt", "yuv420p", "-c:a", "aac")
            if (savedExt == "mp4" || savedExt == "mov") cmd += listOf("-movflags", "+faststart")
        }
        cmd += target.absolutePath
        val process = ffmpegProcess(context, cmd)
        val log = process.inputStream.bufferedReader().readText()
        if (process.waitFor() != 0 || !target.exists() || target.length() < 32L) {
            target.delete()
            error(log.lineSequence().lastOrNull { it.isNotBlank() } ?: "Could not save that file")
        }
        source.delete()
        return target
    }

    fun exportPicture(
        context: Context,
        source: File,
        imageType: String,
        quality: String,
        start: Double?,
        end: Double?,
    ): File {
        val ffmpeg = findFfmpeg(context) ?: error("This phone cannot convert that download to an image")
        val gif = imageType == "gif"
        val ext = if (gif) "gif" else imageType
        val target = unique(source.parentFile ?: source, source.nameWithoutExtension, ext)
        val cmd = mutableListOf(ffmpeg.absolutePath, "-y", "-hide_banner", "-loglevel", "error")
        if (start != null) {
            cmd += listOf("-ss", start.toString())
        }
        cmd += listOf("-i", source.absolutePath)
        if (end != null && start != null) cmd += listOf("-t", (end - start).toString())
        if (gif) {
            val width = if (quality == "best") "720" else quality
            val fps = when (quality) {
                "480" -> "10"
                "360", "240" -> "8"
                else -> "12"
            }
            cmd += listOf(
                "-an",
                "-filter_complex",
                "fps=$fps,scale=$width:-1:flags=lanczos,split[s0][s1];[s0]palettegen=stats_mode=diff[p];[s1][p]paletteuse=dither=bayer",
                "-loop", "0",
            )
        } else {
            cmd += listOf("-frames:v", "1", "-an")
            if (quality != "best") cmd += listOf("-vf", "scale=$quality:$quality:force_original_aspect_ratio=decrease")
            if (imageType == "jpg") cmd += listOf("-q:v", "2")
            if (imageType == "webp") cmd += listOf("-quality", "80")
        }
        cmd += target.absolutePath
        val process = ffmpegProcess(context, cmd)
        val log = process.inputStream.bufferedReader().readText()
        if (process.waitFor() != 0 || !target.exists() || target.length() < 32L) {
            target.delete()
            error(log.lineSequence().lastOrNull { it.isNotBlank() } ?: "Could not save that image")
        }
        source.delete()
        return target
    }

    private fun unique(dir: File, title: String, ext: String): File {
        val stripped = title.replace(Regex("""[\\/:*?"<>|]"""), " ").trim()
        val known = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav", "webm", "mp4", "m4v", "mkv", "mov", "jpg", "jpeg", "png", "webp", "bmp", "tif", "tiff", "gif")
        val dot = stripped.lastIndexOf('.')
        val withoutExt = if (dot > 0 && stripped.substring(dot + 1).lowercase() in known) stripped.substring(0, dot) else stripped
        val clean = withoutExt.trim().take(80).ifBlank { "track" }
        var file = File(dir, "$clean.$ext")
        var n = 2
        while (file.exists()) {
            file = File(dir, "$clean $n.$ext")
            n += 1
        }
        return file
    }
}
