package com.dragoon.trimplaylist

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.net.URL
import kotlin.concurrent.thread
import org.json.JSONObject


internal fun MainActivity.platformKey() = "connected-$downloadPlatform"

internal fun MainActivity.cookiesDir() = File(filesDir, "cookies").apply { mkdirs() }

/** Public Downloads/TrimPlaylist, with a private fallback if the public folder is blocked. */
internal fun MainActivity.trimDownloadDir(): File {
        val publicDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "TrimPlaylist")
        if (publicDir.exists() || publicDir.mkdirs()) return publicDir
        return File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir, "TrimPlaylist").also { it.mkdirs() }
    }

internal fun MainActivity.legacyDownloadDir() = File(getExternalFilesDir(null) ?: filesDir, "Downloads")

internal fun MainActivity.stagingDownloadDir() = File(cacheDir, "trim-dl").also { it.mkdirs() }

internal fun MainActivity.friendlyDownloadPath(file: File): String {
        val publicRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
        val prefix = "$publicRoot${File.separator}TrimPlaylist"
        return if (file.absolutePath.startsWith(prefix)) "Download/TrimPlaylist/${file.name}" else file.absolutePath
    }

internal fun MainActivity.friendlyDownloadPath(uri: Uri, name: String): String {
        if (uri.scheme == "file") {
            val path = uri.path ?: return "Download/TrimPlaylist/$name"
            return friendlyDownloadPath(File(path))
        }
        return "Download/TrimPlaylist/$name"
    }

internal fun MainActivity.needsLegacyWritePermission(): Boolean =
        Build.VERSION.SDK_INT < 29 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

internal fun MainActivity.publishToTrimPlaylist(source: File): Pair<Uri, String> {
        val name = source.name
        val mime = when (source.extension.lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "ogg", "oga" -> "audio/ogg"
            "opus" -> "audio/opus"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "tif", "tiff" -> "image/tiff"
            "gif" -> "image/gif"
            "webm" -> if (Library.looksLikeVideo(name)) "video/webm" else "audio/webm"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "mp4", "m4v" -> "video/mp4"
            else -> "application/octet-stream"
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/TrimPlaylist")
                put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Couldn't create Download/TrimPlaylist/$name")
            contentResolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out) } }
                ?: error("Couldn't write Download/TrimPlaylist/$name")
            values.clear()
            values.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            // A mismatched type makes MediaStore append its own ending, so song.ogg becomes song.ogg.m4a.
            val stored = contentResolver.query(uri, arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
            if (!stored.isNullOrBlank() && stored != name) {
                contentResolver.update(uri, android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                }, null, null)
            }
            source.delete()
            return uri to "Download/TrimPlaylist/$name"
        }
        val dir = trimDownloadDir()
        var dest = File(dir, name)
        var n = 2
        while (dest.exists()) {
            dest = File(dir, "${source.nameWithoutExtension} $n.${source.extension}")
            n += 1
        }
        source.copyTo(dest, overwrite = true)
        source.delete()
        sendBroadcast(Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(dest)))
        return Uri.fromFile(dest) to friendlyDownloadPath(dest)
    }

internal fun MainActivity.isMediaDownloadName(name: String): Boolean {
        val lower = name.lowercase()
        if (lower.endsWith(".video.mp4") || lower.endsWith(".audio.m4a")) return false
        if (lower.contains(" cover.") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".gif")
        ) return false
        return listOf(
            ".mp4", ".m4a", ".mp3", ".aac", ".webm", ".mkv", ".mov", ".m4v",
            ".wav", ".ogg", ".oga", ".opus", ".flac", ".3gp",
        ).any { lower.endsWith(it) }
    }

internal fun MainActivity.appDownloadFolders(): List<File> = listOf(
        trimDownloadDir(),
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "TrimPlaylist"),
        File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir, "TrimPlaylist"),
        legacyDownloadDir(),
        File(getExternalFilesDir(null) ?: filesDir, "Downloads/TrimPlaylist"),
        stagingDownloadDir(),
    ).distinctBy { it.absolutePath }

/** Collect TrimPlaylist media from MediaStore + app folders (scoped storage safe). */
internal fun MainActivity.listTrimDownloads(): List<Pair<String, Uri>> {
        val found = linkedMapOf<String, Uri>()
        fun put(name: String, uri: Uri) {
            if (!isMediaDownloadName(name)) return
            found.putIfAbsent(name, uri)
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val projection = arrayOf(
                android.provider.MediaStore.MediaColumns._ID,
                android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
                android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
            )
            val collections = buildList {
                add(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI)
                add(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
                add(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                if (Build.VERSION.SDK_INT >= 30) {
                    add(android.provider.MediaStore.Files.getContentUri("external"))
                }
            }
            data class Query(val where: String, val args: Array<String>, val ownedOnly: Boolean)
            val queries = listOf(
                Query(
                    "${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf("%TrimPlaylist%"),
                    false,
                ),
                Query(
                    "${android.provider.MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=?",
                    arrayOf(packageName),
                    true,
                ),
            )
            for (collection in collections) {
                for (query in queries) {
                    try {
                        contentResolver.query(
                            collection,
                            projection,
                            query.where,
                            query.args,
                            "${android.provider.MediaStore.MediaColumns.DATE_ADDED} DESC",
                        )?.use { cursor ->
                            val idCol = cursor.getColumnIndex(android.provider.MediaStore.MediaColumns._ID)
                            val nameCol = cursor.getColumnIndex(android.provider.MediaStore.MediaColumns.DISPLAY_NAME)
                            val pathCol = cursor.getColumnIndex(android.provider.MediaStore.MediaColumns.RELATIVE_PATH)
                            if (idCol < 0 || nameCol < 0) return@use
                            while (cursor.moveToNext()) {
                                val name = cursor.getString(nameCol) ?: continue
                                val path = if (pathCol >= 0) cursor.getString(pathCol).orEmpty() else ""
                                if (!query.ownedOnly && !path.contains("TrimPlaylist", ignoreCase = true)) continue
                                if (query.ownedOnly && path.isNotBlank() &&
                                    !path.contains("TrimPlaylist", ignoreCase = true) &&
                                    !path.contains("Download", ignoreCase = true)
                                ) continue
                                val id = cursor.getLong(idCol)
                                put(name, android.content.ContentUris.withAppendedId(collection, id))
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        }
        appDownloadFolders().forEach { folder ->
            val files = runCatching { folder.listFiles() }.getOrNull() ?: return@forEach
            files.filter { it.isFile }.sortedByDescending { it.lastModified() }.forEach { file ->
                put(file.name, Uri.fromFile(file))
            }
        }
        return found.map { (name, uri) -> name to uri }
    }

internal fun MainActivity.needsMediaReadPermission(): Boolean {
        return when {
            Build.VERSION.SDK_INT >= 33 -> {
                checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED &&
                    checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED
            }
            Build.VERSION.SDK_INT >= 29 -> {
                checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
            }
            else -> false
        }
    }

internal fun MainActivity.requestMediaReadPermission() {
        val perms = when {
            Build.VERSION.SDK_INT >= 33 -> arrayOf(
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VIDEO,
            )
            Build.VERSION.SDK_INT >= 29 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            else -> return
        }
        requestPermissions(perms, 45)
    }

internal fun MainActivity.normalizeTrackTitle(title: String): String =
        title.substringBefore(" · ").substringBeforeLast('.').trim().lowercase()

internal fun MainActivity.titlesMatch(a: String, b: String): Boolean {
        val left = normalizeTrackTitle(a)
        val right = normalizeTrackTitle(b)
        if (left.isEmpty() || right.isEmpty()) return false
        if (left == right) return true
        // Require long titles for substring match — short names caused false Online→file replaces.
        if (left.length < 12 || right.length < 12) return false
        return left.contains(right) || right.contains(left)
    }

internal fun MainActivity.isTrimPlaylistUri(raw: String): Boolean {
        if (raw.isBlank() || raw.startsWith("embedded:") || raw.startsWith("video:")) return false
        if (raw.contains("Download/TrimPlaylist", ignoreCase = true) || raw.contains("/TrimPlaylist/")) return true
        return try {
            val uri = Uri.parse(raw)
            when (uri.scheme) {
                "content" -> {
                    contentResolver.query(
                        uri,
                        arrayOf(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.provider.MediaStore.MediaColumns.DISPLAY_NAME),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (!cursor.moveToFirst()) return false
                        val path = cursor.getString(0).orEmpty()
                        path.contains("TrimPlaylist")
                    } ?: false
                }
                "file" -> {
                    val path = uri.path.orEmpty()
                    path.contains("TrimPlaylist") ||
                        path.contains("/files/Downloads/") ||
                        path.contains("/trim-dl/")
                }
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

internal fun MainActivity.deleteTrimPlaylistUri(raw: String) {
        if (!isTrimPlaylistUri(raw)) return
        try {
            val uri = Uri.parse(raw)
            when (uri.scheme) {
                "content" -> contentResolver.delete(uri, null, null)
                "file" -> File(uri.path ?: return).takeIf { it.exists() }?.delete()
                null -> File(raw).takeIf { it.isAbsolute && it.exists() }?.delete()
            }
        } catch (_: Exception) {
        }
    }

/**
 * Clear in-memory meta for a playlist row only.
 * Downloaded media in Download/TrimPlaylist stays on disk so Add download can use it again.
 */
internal fun MainActivity.purgeTrackData(track: Track) {
        metaCache.remove(track.uri)
        artCache.remove(track.uri)
        metaLoading.remove(track.uri)
        // Never delete Download/TrimPlaylist media from a playlist remove — only drop the row.
        if (streamPageUri == track.uri) {
            streamPageUri = ""
            streamHeaders = emptyMap()
            streamAudioOnly = false
        }
    }

internal fun MainActivity.replaceOnlineWithLocal(local: Track) {
        val tracks = library.current().tracks
        val matches = tracks.mapIndexedNotNull { index, track ->
            if (track.kind == "online" && titlesMatch(track.title, local.title)) index else null
        }.asReversed()
        if (matches.isEmpty()) {
            tracks += local
            return
        }
        var resumeIndex = -1
        var resumeMs = 0
        var orphanedResumeMs = -1
        val wasPlaying = engine.playing()
        val touchesCurrent = matches.any { it == library.currentTrack }
        // Only cancel the live stream when the playing Online row is the one being replaced.
        if (touchesCurrent) {
            streamGen += 1
            streamBusy = false
        }
        matches.forEachIndexed { order, index ->
            val previous = tracks[index]
            purgeTrackData(previous)
            if (order == matches.lastIndex) {
                if (local.artist.isBlank()) local.artist = previous.artist
                if (local.durationMs <= 0) local.durationMs = previous.durationMs
                if (local.thumb.isBlank() && previous.thumb.isNotBlank()) local.thumb = previous.thumb
                tracks[index] = local
                when {
                    library.currentTrack == index -> {
                        resumeIndex = index
                        resumeMs = engine.position().coerceAtLeast(0)
                    }
                    orphanedResumeMs >= 0 -> {
                        resumeIndex = index
                        resumeMs = orphanedResumeMs
                    }
                }
            } else {
                tracks.removeAt(index)
                if (library.currentTrack == index) {
                    orphanedResumeMs = engine.position().coerceAtLeast(0)
                    library.currentTrack = -1
                } else if (library.currentTrack > index) {
                    library.currentTrack -= 1
                }
            }
        }
        // Switch to the saved file only if that Online row was playing — keep autoplay state.
        if (resumeIndex >= 0) play(resumeIndex, resumeMs, autoplay = wasPlaying)
    }

internal fun MainActivity.displayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0) ?: "Track"
        }
        return uri.lastPathSegment ?: "Track"
    }

internal fun MainActivity.formatTime(ms: Int): String {
        val safe = ms.coerceAtLeast(0) / 1000
        val minutes = (safe % 3600) / 60
        val seconds = safe % 60
        val hours = safe / 3600
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
    }

internal fun MainActivity.toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

internal fun MainActivity.column(l: Int, t: Int, r: Int, b: Int) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(l, t, r, b) }

internal fun MainActivity.row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

internal fun MainActivity.label(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

internal fun MainActivity.muted(value: String) = label(value, 13f, soft(), false)

internal fun MainActivity.caption(value: String) = label(value, 14f, ink(), true).apply { setPadding(0, px(10), 0, px(8)) }

internal fun MainActivity.field(hint: String) = EditText(this).apply {
        this.hint = hint
        setTextColor(ink())
        setHintTextColor(soft())
        background = stroked(fieldBg(), 12)
        setPadding(px(14), px(14), px(14), px(14))
        setSingleLine(true)
        minHeight = px(52)
    }

internal fun MainActivity.dialogField(hint: String) = EditText(this).apply {
        this.hint = hint
        setTextColor(Color.BLACK)
        setSingleLine(true)
    }

internal fun MainActivity.pad(child: View) = FrameLayout(this).apply { setPadding(px(16), px(8), px(16), 0); addView(child) }

internal fun MainActivity.solid(value: String, action: () -> Unit) = TextView(this).apply {
        text = value
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        textSize = 16f
        setPadding(px(12), px(12), px(12), px(12))
        minHeight = px(48)
        contentDescription = value
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(BRAND, 12), rounded(Color.WHITE, 12))
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8) }
        setOnClickListener { action() }
    }

internal fun MainActivity.ghost(value: String, action: () -> Unit) = TextView(this).apply {
        text = value
        setTextColor(ink())
        textSize = 16f
        gravity = Gravity.CENTER
        minHeight = px(48)
        minWidth = px(48)
        contentDescription = value
        setPadding(px(10), px(8), px(10), px(8))
        background = RippleDrawable(ColorStateList.valueOf(if (dark) 0x33FFFFFF else 0x22000000), null, rounded(Color.WHITE, 8))
        setOnClickListener { action() }
    }

internal fun MainActivity.iconPill(kind: String, title: String, filled: Boolean, action: () -> Unit): LinearLayout {
        val box = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = if (filled) rounded(Color.WHITE, 24) else GradientDrawable().apply {
                cornerRadius = px(24).toFloat()
                setStroke(px(1), ink())
            }
            setPadding(px(16), px(8), px(18), px(8))
            setOnClickListener { action() }
        }
        box.addView(Glyph(this).apply {
            this.kind = kind
            this.markColor = if (filled) Color.BLACK else ink()
            val size = px(22)
            layoutParams = LinearLayout.LayoutParams(size, size)
        })
        box.addView(label("  $title", 16f, if (filled) Color.BLACK else ink(), false))
        return box
    }

internal fun MainActivity.pill(value: String, filled: Boolean, action: () -> Unit) = TextView(this).apply {
        text = value
        gravity = Gravity.CENTER
        setTextColor(if (filled) Color.BLACK else ink())
        textSize = 16f
        background = if (filled) rounded(Color.WHITE, 24) else GradientDrawable().apply {
            cornerRadius = px(24).toFloat()
            setStroke(px(1), ink())
        }
        setPadding(px(22), px(10), px(22), px(10))
        minHeight = px(48)
        contentDescription = value
        setOnClickListener { action() }
    }

internal fun MainActivity.iconButton(kind: String, disc: Boolean, lit: Boolean, action: () -> Unit) = Glyph(this).apply {
        this.kind = kind
        this.disc = disc
        this.lit = lit
        if (disc) {
            discColor = BRAND
            markColor = Color.WHITE
        } else {
            markColor = ink()
        }
        val size = if (disc) px(68) else px(48)
        layoutParams = LinearLayout.LayoutParams(size, size).apply {
            marginStart = px(4)
            marginEnd = px(4)
        }
        describe()
        setOnClickListener { action() }
    }

internal fun MainActivity.space(width: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(px(width), 1) }

internal fun MainActivity.spaceH(height: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, px(height)) }

internal fun MainActivity.rounded(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = px(radius).toFloat() }

internal fun MainActivity.stroked(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = px(radius).toFloat()
        setStroke(px(1), line())
    }

internal fun MainActivity.line() = if (dark) OLED_BORDER else Color.rgb(214, 218, 224)

internal fun MainActivity.dividerColor() = if (dark) OLED_DIVIDER else Color.rgb(228, 231, 236)

internal fun MainActivity.hairline() = View(this).apply {
        setBackgroundColor(dividerColor())
        layoutParams = LinearLayout.LayoutParams(MATCH, px(1))
    }

internal fun MainActivity.segmented(options: List<String>, selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val box = row().apply {
            background = stroked(fieldBg(), 12)
            setPadding(px(4), px(4), px(4), px(4))
        }
        var current = selected
        fun paint() {
            for (index in 0 until box.childCount) {
                val child = box.getChildAt(index) as TextView
                val on = index == current
                child.setTextColor(if (on) Color.WHITE else soft())
                child.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
                child.background = if (on) rounded(BRAND, 9) else null
            }
        }
        options.forEachIndexed { index, name ->
            box.addView(TextView(this).apply {
                text = name
                gravity = Gravity.CENTER
                textSize = 14f
                minHeight = px(48)
                contentDescription = name
                setOnClickListener {
                    if (index == current) return@setOnClickListener
                    current = index
                    paint()
                    onPick(index)
                }
            }, LinearLayout.LayoutParams(0, px(48), 1f))
        }
        paint()
        return box
    }

internal fun MainActivity.choiceBox(options: List<String>, selected: Int, icon: String = "", onPick: (Int) -> Unit): View {
        val current = options.getOrElse(selected) { options.first() }
        val box = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = stroked(fieldBg(), 12)
            setPadding(px(12), px(10), px(12), px(10))
            minimumHeight = px(52)
            contentDescription = current
        }
        if (icon.isNotBlank()) {
            box.addView(Mark(this, icon, soft()).apply {
                layoutParams = LinearLayout.LayoutParams(px(20), px(20)).apply { marginEnd = px(8) }
            })
        }
        val title = label(current, 15f, ink(), false)
        box.addView(title, LinearLayout.LayoutParams(0, WRAP, 1f))
        box.addView(Mark(this, "chevron", soft()).apply {
            layoutParams = LinearLayout.LayoutParams(px(16), px(16)).apply { marginStart = px(6) }
        })
        box.setOnClickListener {
            popup(box, options) { choice ->
                title.text = choice
                box.contentDescription = choice
                onPick(options.indexOf(choice))
            }
        }
        return box
    }

internal fun MainActivity.typeTabs(selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val names = listOf("Video", "Music", "Image", "GIF")
        val icons = listOf("video", "music", "image", "gif")
        val box = row().apply {
            background = stroked(fieldBg(), 12)
            setPadding(px(3), px(3), px(3), px(3))
        }
        var current = selected
        fun paint() {
            for (index in 0 until box.childCount) {
                val tab = box.getChildAt(index) as LinearLayout
                val on = index == current
                tab.background = if (on) rounded(BRAND, 9) else null
                (tab.getChildAt(0) as Mark).tint(if (on) Color.WHITE else soft())
                val caption = tab.getChildAt(1) as TextView
                caption.setTextColor(if (on) Color.WHITE else soft())
                caption.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        names.forEachIndexed { index, name ->
            val tab = column(0, px(8), 0, px(8)).apply {
                gravity = Gravity.CENTER
                contentDescription = name
                setOnClickListener {
                    if (index == current) return@setOnClickListener
                    current = index
                    paint()
                    onPick(index)
                }
            }
            tab.addView(Mark(this, icons[index], soft()).apply {
                layoutParams = LinearLayout.LayoutParams(px(22), px(22))
            })
            tab.addView(label(name, 12f, soft(), false).apply {
                gravity = Gravity.CENTER
                setPadding(0, px(5), 0, 0)
            })
            box.addView(tab, LinearLayout.LayoutParams(0, px(68), 1f))
        }
        paint()
        return box
    }

internal fun MainActivity.downloadButton(value: String, action: () -> Unit): View {
        val button = row().apply {
            gravity = Gravity.CENTER
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(BRAND, 12), rounded(Color.WHITE, 12))
            minimumHeight = px(52)
            contentDescription = value
            setPadding(px(16), px(12), px(16), px(12))
            setOnClickListener { action() }
        }
        button.addView(Mark(this, "download", Color.WHITE).apply {
            layoutParams = LinearLayout.LayoutParams(px(20), px(20)).apply { marginEnd = px(8) }
        })
        button.addView(label(value, 16f, Color.WHITE, true))
        return button
    }

internal fun MainActivity.pageBg() = if (dark) BG else Color.rgb(244, 245, 247)

internal fun MainActivity.cardBg() = if (dark) OLED_CARD else Color.WHITE

internal fun MainActivity.sheetBg() = if (dark) OLED_DIALOG else Color.rgb(232, 234, 238)

internal fun MainActivity.fieldBg() = if (dark) OLED_SURFACE else Color.WHITE

internal fun MainActivity.dialogBg() = if (dark) OLED_DIALOG else Color.WHITE

internal fun MainActivity.selectedBg() = if (dark) OLED_SELECTED else Color.rgb(226, 230, 236)

internal fun MainActivity.ink() = if (dark) OLED_INK else Color.rgb(22, 24, 28)

internal fun MainActivity.soft() = if (dark) OLED_SOFT else Color.rgb(90, 96, 105)

internal fun MainActivity.px(value: Int) = (value * resources.displayMetrics.density).toInt()

