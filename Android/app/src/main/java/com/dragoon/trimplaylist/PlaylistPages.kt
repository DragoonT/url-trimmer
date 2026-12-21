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
import android.graphics.drawable.GradientDrawable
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


internal fun MainActivity.listPage(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(pageBg()) }
        val page = column(px(16), px(12), px(16), px(8)).apply { setBackgroundColor(pageBg()) }
        page.addView(pageHead("Trim Playlist") { createPlaylist() })
        val scroll = ScrollView(this)
        val list = column(0, px(4), 0, px(88))
        if (library.playlists.isEmpty()) list.addView(muted("No playlists yet. Tap New playlist to make one."))
        library.playlists.forEachIndexed { index, playlist ->
            val row = row().apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(12), 0, px(12))
                setOnClickListener {
                    library.selected = index
                    library.save()
                    open(Page.DETAIL)
                }
                setOnLongClickListener {
                    playlistMenu(index)
                    true
                }
            }
            val cover = playlist.tracks.firstOrNull()
            row.addView(artView(cover, px(48), px(48)))
            val text = column(px(12), 0, 0, 0)
            text.addView(label(playlist.name, 16f, ink(), true))
            text.addView(muted("${playlist.tracks.size} song${if (playlist.tracks.size == 1) "" else "s"}"))
            row.addView(text, LinearLayout.LayoutParams(0, WRAP, 1f))
            list.addView(row)
            if (index != library.playlists.lastIndex) list.addView(hairline())
        }
        scroll.addView(list)
        page.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
        val fab = column(px(10), px(10), px(10), px(8)).apply {
            gravity = Gravity.CENTER
            background = rounded(BRAND, 32)
            contentDescription = "New playlist"
            setOnClickListener { createPlaylist() }
            addView(label("New", 12f, Color.WHITE, true).apply { gravity = Gravity.CENTER })
            addView(label("playlist", 11f, Color.WHITE, false).apply { gravity = Gravity.CENTER })
            addView(label("+", 18f, Color.WHITE, true).apply { gravity = Gravity.CENTER })
        }
        root.addView(fab, FrameLayout.LayoutParams(px(72), px(72)).apply {
            gravity = Gravity.END or Gravity.BOTTOM
            marginEnd = px(16)
            bottomMargin = px(16)
        })
        return root
    }

internal fun MainActivity.detailPage(): View {
        val playlist = library.current()
        val root = column(px(16), px(8), px(16), px(8)).apply { setBackgroundColor(pageBg()) }
        val top = row().apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(ghost("←") { handleBack() }.apply {
            contentDescription = "Back"
            setTextColor(BRAND)
        })
        top.addView(label(playlist.name, 18f, ink(), true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(ghost("⋮") { playlistMenu(library.selected) }.apply { contentDescription = "Playlist menu" })
        root.addView(top)
        val coverTrack = playlist.tracks.getOrNull(library.currentTrack) ?: playlist.tracks.firstOrNull()
        root.addView(artView(coverTrack, px(168), px(168)).apply {
            layoutParams = LinearLayout.LayoutParams(px(168), px(168)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = px(8)
            }
        })
        root.addView(label(playlist.name, 24f, ink(), true).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(12), 0, 0)
        })
        root.addView(muted("${playlist.tracks.size} song${if (playlist.tracks.size == 1) "" else "s"}").apply {
            gravity = Gravity.CENTER
            setPadding(0, px(4), 0, px(12))
        })
        val actions = row()
        val play = row().apply {
            gravity = Gravity.CENTER
            background = rounded(BRAND, 12)
            contentDescription = "Play"
            setOnClickListener {
                if (playlist.tracks.isEmpty()) {
                    toast("Add a song first")
                } else {
                    val start = if (library.currentTrack in playlist.tracks.indices) library.currentTrack else 0
                    val seek = if (start == library.currentTrack) engine.position().coerceAtLeast(0) else 0
                    play(start, seek)
                }
            }
        }
        play.addView(Glyph(this).apply {
            kind = "play"
            markColor = Color.WHITE
            layoutParams = LinearLayout.LayoutParams(px(18), px(18)).apply { marginEnd = px(8) }
        })
        play.addView(label("Play", 16f, Color.WHITE, true))
        val shuffle = row().apply {
            gravity = Gravity.CENTER
            background = stroked(Color.TRANSPARENT, 12)
            contentDescription = "Shuffle"
            setOnClickListener {
                library.shuffle = !library.shuffle
                library.save()
                if (playlist.tracks.isNotEmpty()) play(if (library.shuffle) playlist.tracks.indices.random() else 0, 0)
                show()
            }
        }
        shuffle.addView(Glyph(this).apply {
            kind = "shuffle"
            markColor = ink()
            layoutParams = LinearLayout.LayoutParams(px(18), px(18)).apply { marginEnd = px(8) }
        })
        shuffle.addView(label("Shuffle", 16f, ink(), false))
        actions.addView(play, LinearLayout.LayoutParams(0, px(48), 1f))
        actions.addView(space(8))
        actions.addView(shuffle, LinearLayout.LayoutParams(0, px(48), 1f))
        root.addView(actions)
        val scroll = ScrollView(this)
        val songs = column(0, px(12), 0, px(8))
        if (playlist.tracks.isEmpty()) songs.addView(muted("No songs yet. Use the menu to add files, a download, or an online song."))
        playlist.tracks.forEachIndexed { index, track ->
            songs.addView(trackRow(index, track, songs, scroll, selectedBg()))
        }
        scroll.addView(songs)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return root
    }

internal fun MainActivity.playlistMenu(index: Int) {
        val here = index == library.selected && history.last() == Page.DETAIL
        val items = if (here) arrayOf("Add files", "Add download", "Online", "Rename", "Delete") else arrayOf("Open", "Rename", "Delete")
        appChoices("Playlist", items) { which ->
            when (items[which]) {
                "Open" -> { library.selected = index; open(Page.DETAIL) }
                "Add files" -> pickMedia()
                "Add download" -> addDownload()
                "Online" -> { onlineChoices.clear(); onlinePicked.clear(); open(Page.ONLINE) }
                "Rename" -> renamePlaylist(index)
                "Delete" -> deletePlaylist(index)
            }
        }
    }

internal fun MainActivity.addDownload() {
        if (needsMediaReadPermission()) {
            toast("Allow music/video access to see Download/TrimPlaylist")
            requestMediaReadPermission()
            return
        }
        val usedUris = library.current().tracks.map { it.uri }.toSet()
        val usedNames = library.current().tracks.map { normalizeTrackTitle(it.title) }.toSet()
        val all = listTrimDownloads()
        val files = all.filter { (name, uri) ->
            uri.toString() !in usedUris && normalizeTrackTitle(name) !in usedNames
        }
        if (files.isEmpty()) {
            toast(
                when {
                    all.isNotEmpty() -> "All downloads are already in this playlist"
                    else -> "No media found in Download/TrimPlaylist/"
                },
            )
            return
        }
        val labels = files.map { (name, uri) -> friendlyDownloadPath(uri, name) }.toTypedArray()
        val checked = BooleanArray(files.size) { true }
        appMultiChoice("Add download", labels, checked, confirmLabel = "Add", cancelLabel = "Cancel") { picked ->
            files.forEachIndexed { index, (name, uri) ->
                if (!picked[index]) return@forEachIndexed
                val title = name.substringBeforeLast('.')
                val local = Track(title, uri.toString(), "file", Library.looksLikeVideo(name))
                replaceOnlineWithLocal(local)
                if (!isActivelyPlayingUri(local.uri)) ensureMeta(local)
                else {
                    metaCache[local.uri] = Meta(
                        local.artist.ifBlank { guessArtist(local.title) },
                        local.durationMs,
                        local.thumb,
                    )
                }
            }
            library.save()
            toast("Using files from Download/TrimPlaylist/")
            refreshAfterPlaylistChange()
        }
    }

internal fun MainActivity.pickMedia() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*"))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, PICK_MEDIA)
    }

internal fun MainActivity.addPickedMedia(data: Intent) {
        val uris = mutableListOf<Uri>()
        val clip = data.clipData
        if (clip != null) for (i in 0 until clip.itemCount) uris += clip.getItemAt(i).uri else data.data?.let { uris += it }
        uris.forEach { uri ->
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) {}
            val name = displayName(uri)
            val mime = contentResolver.getType(uri).orEmpty()
            library.current().tracks += Track(name, uri.toString(), "file", mime.startsWith("video") || Library.looksLikeVideo(name))
        }
        library.save()
        refreshAfterPlaylistChange()
    }

internal fun MainActivity.removeTrack(index: Int) {
        val tracks = library.current().tracks
        if (index !in tracks.indices) return
        val removed = tracks[index]
        // Drop the playlist row only — keep Download/TrimPlaylist files for Add download.
        if (library.currentTrack == index) {
            streamGen += 1
            streamBusy = false
        }
        purgeTrackData(removed)
        tracks.removeAt(index)
        when {
            library.currentTrack == index -> {
                engine.stop()
                library.currentTrack = -1
                library.positionMs = 0
            }
            library.currentTrack > index -> library.currentTrack -= 1
        }
        library.save()
        show()
    }

internal fun MainActivity.createPlaylist() {
        prompt("New playlist", "", "Create") { name ->
            val title = name.ifBlank { "New playlist" }
            library.playlists += Playlist(title, mutableListOf())
            library.selected = library.playlists.lastIndex
            library.currentTrack = -1
            library.save()
            open(Page.DETAIL)
        }
    }

internal fun MainActivity.renamePlaylist(index: Int) {
        prompt("Rename", library.playlists[index].name, "Save") { name ->
            if (name.isNotEmpty()) library.playlists[index].name = name
            library.save()
            show()
        }
    }

internal fun MainActivity.prompt(title: String, value: String, ok: String, done: (String) -> Unit) {
        appPrompt(title, value, ok, hint = "Playlist name", done = done)
    }

internal fun MainActivity.deletePlaylist(index: Int) {
        if (library.playlists.size == 1) {
            toast("Keep at least one playlist")
            return
        }
        val name = library.playlists[index].name
        appConfirm(
            title = "Delete this playlist?",
            message = name,
            confirmLabel = "Delete",
            cancelLabel = "Cancel",
            onConfirm = {
                if (index !in library.playlists.indices) return@appConfirm
                library.playlists.removeAt(index)
                library.selected = 0
                library.currentTrack = -1
                engine.stop()
                library.save()
                if (history.last() == Page.DETAIL) handleBack() else show()
            },
        )
    }

internal fun MainActivity.importCookie(uri: Uri?) {
        if (uri == null) return
        val name = displayName(uri).ifBlank { "imported.txt" }.let { if (it.endsWith(".txt")) it else "$it.txt" }
        val text = contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
        File(cookiesDir(), name).writeText(text)
        cookieName = name
        saveTrim()
        toast("Imported $name")
        show()
    }

internal fun MainActivity.trackRow(index: Int, track: Track, songs: LinearLayout, scroller: ScrollView, selected: Int): View {
        val row = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(8), 0, px(8))
            if (index == library.currentTrack) setBackgroundColor(selected)
            setOnClickListener {
                val at = songs.indexOfChild(this).coerceAtLeast(0)
                // Same track: keep current position (Queue used to always restart at 0).
                val seek = if (at == library.currentTrack) engine.position().coerceAtLeast(0) else 0
                play(at, seek)
            }
            setOnLongClickListener {
                val at = songs.indexOfChild(this).coerceAtLeast(0)
                appConfirm(
                    title = "Remove this song?",
                    message = track.title,
                    confirmLabel = "Remove",
                    cancelLabel = "Cancel",
                    onConfirm = { removeTrack(at) },
                )
                true
            }
        }
        row.addView(artView(track, px(46), px(46)))
        val info = column(px(10), 0, 0, 0)
        info.addView(label(track.title, 15f, ink(), true))
        info.addView(lineView(track))
        row.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f))
        val duration = track.durationMs.takeIf { it > 0 } ?: metaCache[track.uri]?.durationMs ?: 0
        if (duration > 0) row.addView(muted(formatTime(duration)).apply { setPadding(px(6), 0, px(4), 0) })
        val volChip = TextView(this).apply {
            text = if (track.volume > 1.01f || track.volume < 0.99f) String.format("×%.1f", track.volume) else "Vol."
            setTextColor(if (track.volume > 1.01f || track.volume < 0.99f) ink() else soft())
            textSize = 12f
            gravity = Gravity.CENTER
            background = stroked(Color.TRANSPARENT, 8)
            setPadding(px(8), px(4), px(8), px(4))
            contentDescription = "Track volume"
            setOnClickListener {
                if (index == library.currentTrack && engine.ready) {
                    engine.trackGain = track.volume
                    engine.applyVolume()
                }
                showVolumeDialog(index, track, this)
            }
        }
        row.addView(volChip)
        row.addView(TextView(this).apply {
            this.text = "≡"
            setTextColor(ink())
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(px(12), px(8), px(4), px(8))
            minWidth = px(48)
            minHeight = px(48)
            contentDescription = "Reorder"
            setOnTouchListener { _, event -> dragSong(songs, scroller, row, selected, event) }
        })
        return row
    }

internal fun MainActivity.showVolumeDialog(index: Int, track: Track, chip: TextView) {
        lateinit var seek: SeekBar
        appContentModal(
            title = "Track volume",
            message = "${track.title}\n0.5 quieter · 1.0 original · 5.0 boost",
            confirmLabel = "Save",
            cancelLabel = "Cancel",
            onConfirm = {
                val v = 0.5f + seek.progress / 10f
                library.current().tracks.getOrNull(index)?.volume = v
                library.save()
                chip.text = String.format("×%.1f", v)
                chip.setTextColor(if (v > 1.01f || v < 0.99f) ink() else soft())
                if (index == library.currentTrack && engine.ready) {
                    engine.trackGain = v
                    engine.applyVolume()
                }
            },
            onCancel = {
                if (index == library.currentTrack && engine.ready) {
                    engine.trackGain = library.current().tracks.getOrNull(index)?.volume ?: 1f
                    engine.applyVolume()
                }
            },
        ) {
            val value = TextView(this@showVolumeDialog).apply {
                text = String.format("×%.1f", track.volume)
                setTextColor(ink())
                textSize = 16f
                gravity = Gravity.CENTER
                setPadding(0, px(6), 0, px(12))
            }
            seek = SeekBar(this@showVolumeDialog).apply {
                max = 45 // 0.5 .. 5.0 in 0.1 steps
                progress = ((track.volume.coerceIn(0.5f, 5f) - 0.5f) * 10f).toInt()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                        val v = 0.5f + progress / 10f
                        value.text = String.format("×%.1f", v)
                        if (index == library.currentTrack && engine.ready) {
                            engine.trackGain = v
                            engine.applyVolume()
                        }
                    }
                    override fun onStartTrackingTouch(bar: SeekBar?) {}
                    override fun onStopTrackingTouch(bar: SeekBar?) {}
                })
            }
            addView(value)
            addView(seek)
        }
    }

internal fun MainActivity.dragSong(songs: LinearLayout, scroller: ScrollView, row: View, selected: Int, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragAnchor = event.rawY
                dragShift.clear()
                row.parent?.requestDisallowInterceptTouchEvent(true)
                scroller.requestDisallowInterceptTouchEvent(true)
                row.elevation = px(18).toFloat()
                row.alpha = 0.96f
            }
            MotionEvent.ACTION_MOVE -> {
                row.translationY = event.rawY - dragAnchor
                val from = songs.indexOfChild(row)
                val target = hoverIndex(songs, row)
                val height = row.height
                for (i in 0 until songs.childCount) {
                    val child = songs.getChildAt(i)
                    if (i == from) continue
                    val shift = when {
                        from < target && i in (from + 1)..target -> -height
                        target < from && i in target until from -> height
                        else -> 0
                    }
                    if (dragShift[child] != shift) {
                        dragShift[child] = shift
                        child.animate().translationY(shift.toFloat()).setDuration(140).start()
                    }
                }
                val loc = IntArray(2)
                scroller.getLocationOnScreen(loc)
                val local = event.rawY - loc[1]
                when {
                    local < px(64) -> scroller.scrollBy(0, -px(18))
                    local > scroller.height - px(64) -> scroller.scrollBy(0, px(18))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val from = songs.indexOfChild(row)
                val target = hoverIndex(songs, row)
                for (i in 0 until songs.childCount) songs.getChildAt(i).animate().cancel()
                row.translationY = 0f
                row.elevation = 0f
                row.alpha = 1f
                for (i in 0 until songs.childCount) songs.getChildAt(i).translationY = 0f
                dragShift.clear()
                if (from >= 0 && target >= 0 && target != from) {
                    songs.removeView(row)
                    songs.addView(row, target)
                    relocate(from, target)
                    for (i in 0 until songs.childCount) {
                        songs.getChildAt(i).setBackgroundColor(if (i == library.currentTrack) selected else Color.TRANSPARENT)
                    }
                    library.save()
                }
            }
        }
        return true
    }

internal fun MainActivity.hoverIndex(songs: LinearLayout, row: View): Int {
        val from = songs.indexOfChild(row)
        if (from < 0) return -1
        val loc = IntArray(2)
        row.getLocationOnScreen(loc)
        val center = loc[1] + row.height / 2f
        var target = from
        for (i in 0 until songs.childCount) {
            if (i == from) continue
            val child = songs.getChildAt(i)
            child.getLocationOnScreen(loc)
            val mid = loc[1] - child.translationY + child.height / 2f
            if (i > from && center > mid) target = i
            if (i < from && center < mid && (target == from || i < target)) target = i
        }
        return target
    }

internal fun MainActivity.relocate(from: Int, to: Int) {
        val tracks = library.current().tracks
        if (from !in tracks.indices || to !in tracks.indices) return
        tracks.add(to, tracks.removeAt(from))
        val current = library.currentTrack
        library.currentTrack = when {
            current == from -> to
            from < current && to >= current -> current - 1
            from > current && to <= current -> current + 1
            else -> current
        }
    }

