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
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaCodecList
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.os.ParcelFileDescriptor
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


internal fun MainActivity.playerPage(): View {
        val track = library.current().tracks.getOrNull(library.currentTrack)
        if (track?.video == true) return videoPlayer(track)
        val root = column(px(18), px(12), px(18), px(16)).apply { setBackgroundColor(pageBg()) }
        val top = row().apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(ghost("⌄") { handleBack() }.apply { contentDescription = "Close player" })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        if (track?.video == true && !fullscreen) {
            playerQuality = ghost(playbackQuality) { qualityMenu() }
            top.addView(playerQuality)
            top.addView(ghost("Fullscreen") { enterFullscreen() })
        }
        root.addView(top)
        if (track?.video == true) {
            videoHost = videoFrame(px(280))
            root.addView(videoHost, LinearLayout.LayoutParams(MATCH, px(280)).apply { topMargin = px(12) })
        } else {
            root.addView(artView(track, px(240), px(240)).apply {
                layoutParams = LinearLayout.LayoutParams(px(240), px(240)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = px(12)
                }
            })
        }
        root.addView(spaceH(18))
        playerTitle = label(track?.title ?: "Select a track", 22f, ink(), true).apply { gravity = Gravity.CENTER }
        root.addView(playerTitle)
        playerArtist = muted(track?.let { trackLine(it) } ?: " ").apply { gravity = Gravity.CENTER }
        root.addView(playerArtist)
        val times = row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(16), 0, 0) }
        playerTime = muted("0:00")
        playerTotal = muted("0:00")
        playerSeek = SeekBar(this).apply {
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) playerTime?.text = formatTime((value / 1000f * engine.duration()).toInt())
                }
                override fun onStartTrackingTouch(bar: SeekBar) { seeking = true }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    seeking = false
                    engine.seek((bar.progress / 1000f * engine.duration()).toInt())
                }
            })
        }
        times.addView(playerTime)
        times.addView(playerSeek, LinearLayout.LayoutParams(0, WRAP, 1f))
        times.addView(playerTotal)
        root.addView(times)
        val controls = row().apply { gravity = Gravity.CENTER; setPadding(0, px(8), 0, 0) }
        playerShuffle = iconButton("shuffle", false, library.shuffle) {
            library.shuffle = !library.shuffle
            library.save()
            // Avoid full Player rebuild (surface tear-down) for a toggle.
            refreshChrome()
        }
        controls.addView(playerShuffle)
        controls.addView(iconButton("prev", false, false) { step(-1) })
        playerPlay = iconButton(if (engine.playing()) "pause" else "play", true, false) { togglePlay() }
        controls.addView(playerPlay)
        controls.addView(iconButton("next", false, false) { step(1) })
        playerRepeat = iconButton(if (library.repeatMode == 2) "repeat1" else "repeat", false, library.repeatMode != 0) {
            library.repeatMode = (library.repeatMode + 1) % 3
            library.save()
            refreshChrome()
        }
        controls.addView(playerRepeat)
        root.addView(controls)
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(TextView(this).apply {
            text = "Queue"
            contentDescription = "Queue"
            setTextColor(ink())
            gravity = Gravity.CENTER
            textSize = 13f
            setPadding(0, px(12), 0, px(8))
            minHeight = px(48)
            setOnClickListener { open(Page.QUEUE) }
        })
        return root
    }

internal fun MainActivity.queuePage(): View {
        val sheet = object : LinearLayout(this) {
            var startY = 0f
            var pulling = false
            lateinit var scroller: ScrollView
            var fromHeader = false
            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startY = ev.rawY
                        pulling = false
                        fromHeader = ev.y < scroller.top
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dy = ev.rawY - startY
                        if (!pulling && fromHeader && dy > px(12)) {
                            pulling = true
                            return true
                        }
                    }
                }
                return super.onInterceptTouchEvent(ev)
            }
            override fun onTouchEvent(event: MotionEvent): Boolean {
                translationY = (event.rawY - startY).coerceAtLeast(0f)
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    if (translationY > px(120)) closeQueue() else animate().translationY(0f).setDuration(180).start()
                    pulling = false
                }
                return true
            }
        }
        sheet.orientation = LinearLayout.VERTICAL
        sheet.setBackgroundColor(sheetBg())
        sheet.setPadding(px(16), px(10), px(16), px(12))
        val handle = View(this).apply { background = rounded(Color.rgb(190, 190, 190), 4) }
        sheet.addView(handle, LinearLayout.LayoutParams(px(46), px(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = px(12) })
        sheet.addView(label("Queue", 16f, ink(), true).apply { gravity = Gravity.CENTER })
        val from = row().apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(12), 0, px(8)) }
        val fromText = column(0, 0, 0, 0)
        fromText.addView(muted("Playing from"))
        fromText.addView(label(library.current().name, 18f, ink(), true))
        from.addView(fromText, LinearLayout.LayoutParams(0, WRAP, 1f))
        sheet.addView(from)
        val scroll = ScrollView(this)
        val songs = column(0, 0, 0, px(12))
        library.current().tracks.forEachIndexed { index, track ->
            songs.addView(trackRow(index, track, songs, scroll, selectedBg()))
        }
        scroll.addView(songs)
        sheet.scroller = scroll
        sheet.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return sheet
    }

internal fun MainActivity.closeQueue() {
        val sheet = if (body.childCount > 0) body.getChildAt(body.childCount - 1) else return
        sheet.animate().translationY(resources.displayMetrics.heightPixels.toFloat()).setDuration(180).withEndAction {
            if (history.lastOrNull() == Page.QUEUE) {
                history.removeLast()
                motion = 0
                show()
            }
        }.start()
    }

internal fun MainActivity.refreshMini() {
        miniWrap.removeAllViews()
        miniTitle = null
        miniPlay = null
        val page = history.last()
        val track = library.current().tracks.getOrNull(library.currentTrack)
        if (track == null || page == Page.PLAYER || page == Page.QUEUE || page == Page.URL || page == Page.ONLINE || page == Page.EDITOR || page == Page.SIGNIN || page == Page.SETTINGS || page == Page.ABOUT) return
        val bar = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = stroked(cardBg(), 14)
            setPadding(px(10), px(8), px(10), px(8))
            setOnClickListener { open(Page.PLAYER) }
        }
        miniWrap.setPadding(px(16), px(4), px(16), px(8))
        bar.addView(artView(track, px(44), px(44)))
        val text = column(px(12), 0, px(8), 0)
        miniTitle = label(track.title, 14f, ink(), true).apply { maxLines = 1 }
        text.addView(miniTitle)
        val duration = track.durationMs.takeIf { it > 0 } ?: metaCache[track.uri]?.durationMs ?: 0
        text.addView(muted(if (duration > 0) formatTime(duration) else trackLine(track)).apply { maxLines = 1 })
        bar.addView(text, LinearLayout.LayoutParams(0, WRAP, 1f))
        miniPlay = iconButton(if (engine.playing()) "pause" else "play", true, false) { togglePlay() }.apply {
            layoutParams = LinearLayout.LayoutParams(px(44), px(44))
        }
        bar.addView(miniPlay)
        miniWrap.addView(bar)
    }

internal fun MainActivity.refreshClock() {
        val duration = engine.duration()
        val position = engine.position()
        if (!seeking && duration > 0) {
            playerSeek?.progress = (position * 1000L / duration).toInt().coerceIn(0, 1000)
            playerTime?.text = formatTime(position)
            playerTotal?.text = formatTime(duration)
            val quality = playbackQuality.takeIf { it.isNotBlank() && it != "Source" } ?: playbackQuality
            playerClockLine?.text = "${formatTime(position)} / ${formatTime(duration)} • $quality"
        }
        val playing = engine.playing()
        playerPlay?.kind = if (playing) "pause" else "play"
        playerPlay?.describe()
        playerPlay?.invalidate()
        miniPlay?.kind = if (playing) "pause" else "play"
        miniPlay?.describe()
        miniPlay?.invalidate()
        playerShuffle?.let {
            it.lit = library.shuffle
            it.invalidate()
        }
        playerRepeat?.let {
            it.kind = if (library.repeatMode == 2) "repeat1" else "repeat"
            it.lit = library.repeatMode != 0
            it.invalidate()
        }
        val track = library.current().tracks.getOrNull(library.currentTrack)
        if (track != null) playerArtist?.text = trackLine(track)
        // Keep playhead in memory while ready (playing or paused) so close/reopen can restore it.
        if (engine.ready) library.positionMs = position
        syncSession(false)
    }

internal fun MainActivity.refreshChrome() {
        refreshClock()
        refreshMini()
    }

internal fun MainActivity.isLocalTrack(track: Track): Boolean {
        if (track.kind == "file") return true
        val uri = track.uri
        return uri.startsWith("content:") || uri.startsWith("file:") ||
            (uri.startsWith("/") && !uri.startsWith("//"))
    }

/** Tallest H.264 picture this phone's player can show. 4K stays black on a 1080p decoder. */
internal fun MainActivity.watchHeight(): Int {
        var max = 0
        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (info in codecs.codecInfos) {
            if (info.isEncoder || "video/avc" !in info.supportedTypes) continue
            val upper = info.getCapabilitiesForType("video/avc").videoCapabilities?.supportedHeights?.upper ?: continue
            if (upper > max) max = upper
        }
        if (max <= 0) return 1080
        return minOf(max, 1080)
    }

private fun MainActivity.probeVideo(uri: Uri): Pair<Int, String> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(this, uri)
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty()
            height to mime
        } catch (_: Exception) {
            0 to ""
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

internal fun MainActivity.videoNeedsScale(uri: Uri): Boolean {
        val (height, mime) = probeVideo(uri)
        if (height > watchHeight()) return true
        val kind = mime.lowercase()
        return kind.contains("av01") || kind.contains("vp9") || kind.contains("vp09")
    }

/** Make a 1080p H.264 copy so an existing 4K file still has a picture. */
internal fun MainActivity.scaleVideoForPhone(uri: Uri, cap: Int): Uri {
        val ffmpeg = File(applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!ffmpeg.exists()) return uri
        val folder = File(cacheDir, "watch").apply { mkdirs() }
        val out = File(folder, "h$cap-${uri.toString().hashCode()}.mp4")
        if (out.exists() && out.length() > 100_000L) return Uri.fromFile(out)
        val descriptor = try {
            contentResolver.openFileDescriptor(uri, "r")
        } catch (_: Exception) {
            null
        } ?: return uri
        descriptor.use { pfd ->
            val cmd = listOf(
                ffmpeg.absolutePath,
                "-y",
                "-i", "/proc/self/fd/${pfd.fd}",
                "-vf", "scale=-2:$cap",
                "-c:v", "libx264",
                "-preset", "veryfast",
                "-crf", "23",
                "-c:a", "aac",
                "-b:a", "160k",
                "-movflags", "+faststart",
                out.absolutePath,
            )
            val process = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val log = process.inputStream.bufferedReader().readText()
            val code = process.waitFor()
            if (code != 0 || !out.exists() || out.length() < 1000L) {
                out.delete()
                android.util.Log.e("TrimPlaylist", "scale failed: $log")
                return uri
            }
        }
        return Uri.fromFile(out)
    }

/** Restore last track + time after app reopen (paused), matching PC resume behavior. */
internal fun MainActivity.restorePlaybackSession() {
        if (sessionRestored) return
        sessionRestored = true
        val index = library.currentTrack
        if (index !in library.current().tracks.indices) return
        val seek = library.positionMs.coerceAtLeast(0)
        // Always reopen paused — never Reels-style autoplay just because the app became visible.
        engine.wantPlay = false
        play(index, seek, autoplay = false)
    }

internal fun MainActivity.play(index: Int, seekMs: Int, autoplay: Boolean = true) {
        warnNotesOff()
        val track = library.current().tracks.getOrNull(index) ?: return
        if (track.uri.isBlank()) {
            trackSwitching = false
            toast("Choose this file again")
            refreshChrome()
            return
        }
        // Point library + shade at the intended track immediately so notification Play
        // cannot revive the song that just finished while the next one is still loading.
        val previousVideo = library.current().tracks.getOrNull(library.currentTrack)?.video
        trackSwitching = true
        library.currentTrack = index
        library.positionMs = seekMs.coerceAtLeast(0)
        if (engine.ready && !engine.playing()) engine.ready = false
        // Local / saved downloads must never go through the online stream path.
        if (isLocalTrack(track)) {
            streamGen += 1
            streamBusy = false
            streamHeaders = emptyMap()
            streamPageUri = ""
            streamAudioOnly = false
            val source = Uri.parse(track.uri)
            if (track.video && videoNeedsScale(source)) {
                val cap = watchHeight()
                applyStreamQuality("${cap}p")
                toast("This phone plays up to ${cap}p. Preparing a copy…")
                thread {
                    val playable = scaleVideoForPhone(source, cap)
                    runOnUiThread {
                        beginPlay(index, playable, true, seekMs, online = false, autoplay = autoplay, previousVideo = previousVideo)
                    }
                }
                return
            }
            if (track.video) {
                val (height, _) = probeVideo(source)
                if (height > 0) applyStreamQuality("${height}p")
            }
            beginPlay(index, source, track.video, seekMs, online = false, autoplay = autoplay, previousVideo = previousVideo)
            return
        }
        if (track.kind == "online" && (track.uri.contains("youtube.com") || track.uri.contains("youtu.be"))) {
            val gen = ++streamGen
            streamBusy = true
            streamPageUri = track.uri
            streamAudioOnly = !track.video
            library.save()
            refreshChrome()
            val audio = !track.video
            val cookie = authCookieHeader("www.youtube.com")
            val cookiesFile = authCookiesFile(track.uri)
            val cap = if (chosenHeight > 0) minOf(chosenHeight, watchHeight()) else watchHeight()
            PhoneDownload.cachedStream(track.uri, audio, cap)?.let { stream ->
                streamBusy = false
                trackSwitching = false
                applyStreamQuality(stream.label)
                streamHeaders = stream.headers
                beginPlay(index, Uri.parse(stream.url), track.video, seekMs, online = true, autoplay = autoplay, previousVideo = previousVideo)
                return
            }
            if (autoplay) toast("Opening stream…")
            Thread {
                try {
                    val stream = PhoneDownload.playback(applicationContext, track.uri, audio, cap, cookie, cookiesFile)
                    runOnUiThread {
                        if (gen != streamGen) return@runOnUiThread
                        streamBusy = false
                        applyStreamQuality(stream.label)
                        streamHeaders = stream.headers
                        beginPlay(index, Uri.parse(stream.url), track.video, seekMs, online = true, autoplay = autoplay, previousVideo = previousVideo)
                    }
                } catch (error: Exception) {
                    runOnUiThread {
                        if (gen != streamGen) return@runOnUiThread
                        streamBusy = false
                        trackSwitching = false
                        streamHeaders = emptyMap()
                        streamPageUri = ""
                        toast(error.message ?: "Couldn't open that stream")
                        refreshChrome()
                    }
                }
            }.start()
            return
        }
        streamGen += 1
        streamBusy = false
        streamHeaders = emptyMap()
        streamPageUri = ""
        streamAudioOnly = false
        beginPlay(index, Uri.parse(track.uri), track.video, seekMs, online = false, autoplay = autoplay, previousVideo = previousVideo)
    }

internal fun MainActivity.buildStreamHeaders(cookie: String?): Map<String, String> {
        val headers = linkedMapOf(
            "User-Agent" to "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip",
            "Referer" to "https://www.youtube.com/",
        )
        if (!cookie.isNullOrBlank()) headers["Cookie"] = cookie
        return headers
    }

internal fun MainActivity.beginPlay(
        index: Int,
        uri: Uri,
        video: Boolean,
        seekMs: Int,
        online: Boolean = false,
        autoplay: Boolean = true,
        previousVideo: Boolean? = null,
    ) {
        trackSwitching = true
        library.currentTrack = index
        val track = library.current().tracks.getOrNull(index)
        val gain = track?.volume ?: 1f
        library.positionMs = seekMs.coerceAtLeast(0)
        library.save(sync = !autoplay)
        if (!video) releasePersistentVideo(force = true)
        val onPlayer = history.lastOrNull() == Page.PLAYER
        // Always start now — never queue forever waiting for a TextureView. A null surface
        // still plays audio; video frames bind later when the player page attaches.
        engine.play(uri, video, seekMs, gain, online, autoplay)
        if (!onPlayer) {
            if (hasWindowFocus()) open(Page.PLAYER) else refreshChrome()
            return
        }
        val layoutChanged = previousVideo != null && previousVideo != track?.video
        val needRebuild = layoutChanged || (video && engine.surface == null && videoTexture?.isAvailable != true)
        if (needRebuild) {
            motion = 0
            show()
        } else {
            playerTitle?.text = track?.title ?: "Select a track"
            playerArtist?.text = track?.let { trackLine(it) } ?: " "
            refreshChrome()
        }
    }

internal fun MainActivity.retryOnlineStream(fromMs: Int) {
        val page = streamPageUri
        if (page.isBlank()) return
        val index = library.currentTrack
        if (index < 0) return
        val gen = ++streamGen
        streamBusy = true
        trackSwitching = true
        refreshChrome()
        val audio = streamAudioOnly
        val cookie = authCookieHeader("www.youtube.com")
        val cookiesFile = authCookiesFile(page)
        val cap = if (chosenHeight > 0) minOf(chosenHeight, watchHeight()) else watchHeight()
        Thread {
            try {
                val stream = PhoneDownload.playback(applicationContext, page, audio, cap, cookie, cookiesFile)
                runOnUiThread {
                    if (gen != streamGen) return@runOnUiThread
                    streamBusy = false
                    applyStreamQuality(stream.label)
                    streamHeaders = stream.headers
                    val track = library.current().tracks.getOrNull(index) ?: return@runOnUiThread
                    if (isLocalTrack(track)) {
                        trackSwitching = false
                        return@runOnUiThread
                    }
                    beginPlay(index, Uri.parse(stream.url), track.video, fromMs.coerceAtLeast(0), online = true)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (gen != streamGen) return@runOnUiThread
                    streamBusy = false
                    trackSwitching = false
                    toast(error.message ?: "Couldn't open that stream")
                    refreshChrome()
                }
            }
        }.start()
    }

internal fun MainActivity.togglePlay() {
        // Only block while an online scrape is in flight. A stuck trackSwitching used to
        // swallow shade Play forever (infinite loading) until the user opened the track.
        if (streamBusy) {
            refreshChrome()
            return
        }
        if (engine.ready) {
            engine.toggle()
            refreshChrome()
            return
        }
        val index = if (library.currentTrack >= 0) library.currentTrack else 0
        if (library.current().tracks.isEmpty()) toast("Add a song first") else play(index, library.positionMs, autoplay = true)
    }

internal fun MainActivity.step(direction: Int) {
        val tracks = library.current().tracks
        if (tracks.isEmpty()) return
        val start = if (library.currentTrack >= 0) library.currentTrack else 0
        if (direction < 0 && engine.position() > 3000) {
            engine.seek(0)
            return
        }
        val next = if (library.shuffle && tracks.size > 1) {
            var pick = start
            while (pick == start) pick = tracks.indices.random()
            pick
        } else {
            val candidate = start + direction
            when {
                candidate in tracks.indices -> candidate
                library.repeatMode == 1 -> if (direction > 0) 0 else tracks.lastIndex
                else -> {
                    trackSwitching = false
                    refreshChrome()
                    return
                }
            }
        }
        play(next, 0)
    }

internal fun MainActivity.onTrackEnded() {
        if (library.repeatMode == 2 && library.currentTrack >= 0) play(library.currentTrack, 0)
        else {
            val last = library.currentTrack >= library.current().tracks.lastIndex && !library.shuffle
            if (last && library.repeatMode == 0) {
                engine.ready = false
                trackSwitching = false
                library.positionMs = 0
                refreshChrome()
            } else step(1)
        }
    }

internal fun MainActivity.applyStreamQuality(label: String) {
        if (label.isBlank()) return
        playbackQuality = label
        playerQuality?.text = label
    }

internal fun MainActivity.qualityMenu() {
        val options = arrayOf("Best", "1080p", "720p", "480p", "360p")
        val heights = intArrayOf(0, 1080, 720, 480, 360)
        appChoices("Quality", options) { which ->
            val cap = heights[which]
            chosenHeight = cap
            val track = library.current().tracks.getOrNull(library.currentTrack)
            if (track?.kind == "online" && (track.uri.contains("youtube.com") || track.uri.contains("youtu.be"))) {
                applyStreamQuality(options[which])
                play(library.currentTrack, engine.position().coerceAtLeast(0))
            } else {
                val (height, _) = probeVideo(Uri.parse(track?.uri ?: return@appChoices))
                applyStreamQuality(if (height > 0) "${height}p" else "Source")
                toast(if (height > 0) "This file is ${height}p" else "This file has one size")
            }
        }
    }

/** One player for portrait and landscape. Fullscreen only resizes this view. */
internal fun MainActivity.videoPlayer(track: Track): View {
        val root = column(0, 0, 0, 0).apply { setBackgroundColor(pageBg()) }
        val stage = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        playerStage = stage
        videoHost = videoFrame(MATCH)
        stage.addView(videoHost, FrameLayout.LayoutParams(MATCH, MATCH))
        val chrome = youtubeChrome(track)
        fullscreenChrome = chrome
        stage.addView(chrome, FrameLayout.LayoutParams(MATCH, MATCH))
        playerUnlock = TextView(this).apply {
            text = "Unlock"
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(px(18), px(10), px(18), px(10))
            background = rounded(Color.argb(180, 0, 0, 0), 20)
            visibility = View.GONE
            setOnClickListener {
                screenLocked = false
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                visibility = View.GONE
                revealFullscreenChrome()
            }
        }
        stage.addView(playerUnlock, FrameLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER })
        val stageLp = if (fullscreen) LinearLayout.LayoutParams(MATCH, 0, 1f) else LinearLayout.LayoutParams(MATCH, videoStripHeight())
        root.addView(stage, stageLp)
        val below = column(px(16), px(16), px(16), px(18)).apply { setBackgroundColor(pageBg()) }
        playerTitle = label(track.title, 18f, ink(), true)
        below.addView(playerTitle)
        playerArtist = muted(track.let { trackLine(it) })
        below.addView(playerArtist)
        below.addView(TextView(this).apply {
            text = "Queue"
            contentDescription = "Queue"
            setTextColor(ink())
            textSize = 13f
            setPadding(0, px(18), 0, px(8))
            setOnClickListener { open(Page.QUEUE) }
        })
        below.visibility = if (fullscreen) View.GONE else View.VISIBLE
        playerBelow = below
        root.addView(below)
        root.post {
            fitPicture()
            revealFullscreenChrome()
        }
        return root
    }

internal fun MainActivity.videoStripHeight(): Int {
        val width = resources.displayMetrics.widthPixels
        return (width * 9f / 16f).toInt().coerceAtLeast(px(180))
    }

internal fun MainActivity.applyVideoLayout() {
        val stage = playerStage ?: return
        val lp = stage.layoutParams as? LinearLayout.LayoutParams ?: return
        if (fullscreen) {
            lp.height = 0
            lp.weight = 1f
            playerBelow?.visibility = View.GONE
        } else {
            lp.height = videoStripHeight()
            lp.weight = 0f
            playerBelow?.visibility = View.VISIBLE
        }
        stage.layoutParams = lp
        playerVideoTitle?.visibility = if (fullscreen) View.VISIBLE else View.GONE
        playerFullButton?.text = if (fullscreen) "↙" else "⛶"
        applyFullscreenSystem(fullscreen && history.lastOrNull() == Page.PLAYER)
        stage.post { fitPicture() }
    }

internal fun MainActivity.youtubeChrome(track: Track): View {
        val chrome = FrameLayout(this)
        val top = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(6), px(10), px(6), px(4))
            setBackgroundColor(Color.argb(120, 0, 0, 0))
        }
        top.addView(ghost("⌄") {
            if (fullscreen) exitFullscreen() else handleBack()
        }.apply {
            setTextColor(Color.WHITE)
            contentDescription = "Close player"
        })
        playerVideoTitle = label(track.title, 15f, Color.WHITE, true).apply {
            visibility = if (fullscreen) View.VISIBLE else View.GONE
            maxLines = 1
        }
        top.addView(playerVideoTitle, LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(ghost("⚙") {
            shell.removeCallbacks(hideFullscreenChrome)
            playerSettingsMenu()
        }.apply {
            setTextColor(Color.WHITE)
            contentDescription = "Player settings"
        })
        chrome.addView(top, FrameLayout.LayoutParams(MATCH, WRAP).apply { gravity = Gravity.TOP })
        val center = row().apply { gravity = Gravity.CENTER }
        center.addView(iconButton("prev", false, false) { step(-1); revealFullscreenChrome() }.apply { markColor = Color.WHITE })
        playerPlay = iconButton(if (engine.playing()) "pause" else "play", true, false) {
            togglePlay()
            revealFullscreenChrome()
        }
        center.addView(playerPlay)
        center.addView(iconButton("next", false, false) { step(1); revealFullscreenChrome() }.apply { markColor = Color.WHITE })
        chrome.addView(center, FrameLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.CENTER })
        val bottom = column(px(12), px(6), px(8), px(10)).apply {
            setBackgroundColor(Color.argb(120, 0, 0, 0))
        }
        val meta = row().apply { gravity = Gravity.CENTER_VERTICAL }
        playerClockLine = label("0:00 / 0:00 • $playbackQuality", 13f, Color.WHITE, false)
        meta.addView(playerClockLine, LinearLayout.LayoutParams(0, WRAP, 1f))
        playerFullButton = ghost(if (fullscreen) "↙" else "⛶") {
            if (fullscreen) exitFullscreen() else enterFullscreen()
        }.apply { setTextColor(Color.WHITE); textSize = 20f }
        meta.addView(playerFullButton)
        bottom.addView(meta)
        playerSeek = SeekBar(this).apply {
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val clock = formatTime((value / 1000f * engine.duration()).toInt())
                    playerClockLine?.text = "$clock / ${formatTime(engine.duration())} • $playbackQuality"
                }
                override fun onStartTrackingTouch(bar: SeekBar) {
                    seeking = true
                    shell.removeCallbacks(hideFullscreenChrome)
                }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    seeking = false
                    engine.seek((bar.progress / 1000f * engine.duration()).toInt())
                    revealFullscreenChrome()
                }
            })
        }
        bottom.addView(playerSeek)
        chrome.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP).apply { gravity = Gravity.BOTTOM })
        return chrome
    }

internal fun MainActivity.playerSettingsMenu() {
        val speed = if (playbackSpeed == 1f) "1x" else "${playbackSpeed}x"
        val sleep = if (sleepMinutes == 0) "Off" else "$sleepMinutes min"
        appChoices(
            "Settings",
            arrayOf(
                "Quality          $playbackQuality",
                "Playback speed   $speed",
                "Lock screen",
                "Sleep timer      $sleep",
            ),
        ) { which ->
            when (which) {
                0 -> qualityMenu()
                1 -> speedMenu()
                2 -> lockPlayer()
                3 -> sleepMenu()
            }
        }
    }

internal fun MainActivity.speedMenu() {
        val labels = arrayOf("0.5x", "0.75x", "1x", "1.25x", "1.5x", "2x")
        val values = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        appChoices("Playback speed", labels) { which ->
            playbackSpeed = values[which]
            engine.applySpeed()
            revealFullscreenChrome()
        }
    }

internal fun MainActivity.lockPlayer() {
        screenLocked = true
        requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        shell.removeCallbacks(hideFullscreenChrome)
        fullscreenChrome?.visibility = View.GONE
        playerUnlock?.visibility = View.VISIBLE
    }

internal fun MainActivity.sleepMenu() {
        val labels = arrayOf("Off", "15 min", "30 min", "45 min", "60 min")
        val minutes = intArrayOf(0, 15, 30, 45, 60)
        appChoices("Sleep timer", labels) { which ->
            shell.removeCallbacks(sleepStop)
            sleepMinutes = minutes[which]
            if (sleepMinutes > 0) shell.postDelayed(sleepStop, sleepMinutes * 60_000L)
            revealFullscreenChrome()
        }
    }

/** Keep the picture's shape and let it fill the screen the way a player does. */
internal fun MainActivity.fitPicture() {
        val view = videoTexture ?: return
        val viewW = view.width.toFloat()
        val viewH = view.height.toFloat()
        val videoW = pictureWidth.toFloat()
        val videoH = pictureHeight.toFloat()
        if (viewW <= 0f || viewH <= 0f || videoW <= 0f || videoH <= 0f) return
        val viewAspect = viewW / viewH
        val videoAspect = videoW / videoH
        val matrix = Matrix()
        if (videoAspect > viewAspect) {
            matrix.setScale(1f, viewAspect / videoAspect, viewW / 2f, viewH / 2f)
        } else {
            matrix.setScale(videoAspect / viewAspect, 1f, viewW / 2f, viewH / 2f)
        }
        view.setTransform(matrix)
    }

/**
 * One TextureView for the whole activity. Rebuilding Player (Queue close, Fullscreen,
 * Source, shuffle) used to destroy the surface and rewind playback — keep it alive.
 */
internal fun MainActivity.videoFrame(height: Int): FrameLayout {
        val frame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val texture = videoTexture ?: TextureView(this).also { tv ->
            videoTexture = tv
            tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                    savedVideoSurfaceTexture = st
                    engine.attach(Surface(st))
                }
                override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                    fitPicture()
                }
                override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                    // Keep SurfaceTexture while media is active OR while the next track is
                    // starting — completion clears ready before beginPlay, and releasing here
                    // used to leave next video queued forever (infinite loading).
                    if (engine.ready || trackSwitching || streamBusy) {
                        savedVideoSurfaceTexture = st
                        return false
                    }
                    engine.detach()
                    savedVideoSurfaceTexture = null
                    videoTexture = null
                    return true
                }
                override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) = Unit
            }
        }
        (texture.parent as? ViewGroup)?.removeView(texture)
        val kept = savedVideoSurfaceTexture
        if (kept != null && !texture.isAvailable) {
            try {
                texture.setSurfaceTexture(kept)
            } catch (_: Exception) {
            }
        }
        frame.addView(texture, FrameLayout.LayoutParams(MATCH, MATCH))
        texture.setOnClickListener { toggleFullscreenChrome() }
        if (texture.isAvailable) {
            val st = texture.surfaceTexture
            if (st != null) {
                savedVideoSurfaceTexture = st
                engine.attach(Surface(st))
            }
        }
        return frame
    }

internal fun MainActivity.releasePersistentVideo(force: Boolean = false) {
        if (!force && engine.ready) return
        engine.detach()
        savedVideoSurfaceTexture?.let { st ->
            try {
                st.release()
            } catch (_: Exception) {
            }
        }
        savedVideoSurfaceTexture = null
        videoTexture?.let { tv ->
            (tv.parent as? ViewGroup)?.removeView(tv)
        }
        videoTexture = null
    }

internal fun MainActivity.lineView(track: Track): TextView {
        val view = muted(trackLine(track))
        metaLabels.add(track.uri to view)
        return view
    }

internal fun MainActivity.artView(track: Track?, w: Int, h: Int): RecordView {
        val view = RecordView(this).apply { layoutParams = LinearLayout.LayoutParams(w, h) }
        if (track == null || track.uri.isBlank()) return view
        artCache[track.uri]?.let { view.art = it }
        artViews.add(track.uri to view)
        ensureMeta(track)
        return view
    }

internal fun MainActivity.trackLine(track: Track): String {
        val known = metaCache[track.uri]
        if (known == null) ensureMeta(track)
        return formatMeta(track, known)
    }

internal fun MainActivity.formatMeta(track: Track, known: Meta?): String {
        val artist = known?.artist?.takeIf { it.isNotBlank() }
            ?: track.artist.takeIf { it.isNotBlank() }
            ?: guessArtist(track.title)
        val stored = known?.durationMs?.takeIf { it > 0 } ?: track.durationMs
        val duration = if (stored > 0) stored else if (sameTrack(track)) engine.duration() else 0
        return if (duration > 0) "$artist · ${formatTime(duration)}" else artist
    }

internal fun MainActivity.sameTrack(track: Track) = library.current().tracks.getOrNull(library.currentTrack)?.uri == track.uri

/** True when MediaPlayer is using this URI — opening MediaMetadataRetriever on it can kill playback. */
internal fun MainActivity.isActivelyPlayingUri(uri: String): Boolean =
        uri.isNotBlank() && engine.ready && library.current().tracks.getOrNull(library.currentTrack)?.uri == uri

internal fun MainActivity.guessArtist(title: String): String {
        val name = title.substringBeforeLast('.')
        val parts = name.split(" - ").map { it.trim() }.filter { it.isNotEmpty() }
        val head = parts.firstOrNull().orEmpty()
        return when {
            parts.size >= 3 && head.all { it.isDigit() } -> parts[1]
            parts.size >= 2 && !head.all { it.isDigit() } -> parts[0]
            else -> "Unknown artist"
        }
    }

private val artProbed = HashSet<String>()

internal fun MainActivity.ensureMeta(track: Track) {
        if (track.uri.isBlank() || metaLoading.contains(track.uri)) return
        if (metaCache[track.uri] == null && (track.artist.isNotBlank() || track.durationMs > 0 || track.thumb.isNotBlank())) {
            metaCache[track.uri] = Meta(track.artist.ifBlank { guessArtist(track.title) }, track.durationMs, track.thumb)
        }
        val cached = metaCache[track.uri]
        if (cached != null && artCache.containsKey(track.uri)) return
        if (cached != null && artProbed.contains(track.uri)) return
        // While this file is playing, only fill cache from known fields — never open a retriever on it.
        if (isActivelyPlayingUri(track.uri)) {
            if (cached == null) {
                metaCache[track.uri] = Meta(
                    track.artist.ifBlank { guessArtist(track.title) },
                    track.durationMs,
                    track.thumb,
                )
            }
            if (!artCache.containsKey(track.uri) && track.thumb.isNotBlank() && !track.thumb.startsWith("embedded:") && !track.thumb.startsWith("video:")) {
                thread(name = "track-art") {
                    val art = decodeArt(track.thumb)
                    if (art != null) runOnUiThread {
                        artCache[track.uri] = art
                        artViews.filter { it.first == track.uri && it.second.isAttachedToWindow }.forEach { it.second.art = art }
                    }
                }
            }
            return
        }
        metaLoading.add(track.uri)
        thread(name = "track-meta") {
            try {
                val isLocal = track.uri.startsWith("content:") || track.uri.startsWith("file:") || track.uri.startsWith("/")
                val needsProbe = cached == null || track.kind == "online" || (isLocal && !artCache.containsKey(track.uri) && (track.thumb.isBlank() || track.thumb.startsWith("embedded:") || track.thumb.startsWith("video:")))
                val loaded = if (!needsProbe && cached != null) cached else readMeta(track)
                val art = loadArtBitmap(track, loaded)
                runOnUiThread {
                    artProbed.add(track.uri)
                    metaCache[track.uri] = loaded
                    if (art != null) artCache[track.uri] = art
                    applyTrackMeta(track, loaded)
                    val line = formatMeta(track, loaded)
                    metaLabels.filter { it.first == track.uri && it.second.isAttachedToWindow }.forEach { it.second.text = line }
                    artViews.filter { it.first == track.uri && it.second.isAttachedToWindow }.forEach { it.second.art = artCache[track.uri] ?: art }
                    if (sameTrack(track)) {
                        playerArtist?.text = line
                        syncSession(true)
                    }
                }
            } finally {
                runOnUiThread { metaLoading.remove(track.uri) }
            }
        }
    }

internal fun MainActivity.applyTrackMeta(track: Track, loaded: Meta) {
        var changed = false
        if (loaded.artist.isNotBlank() && track.artist != loaded.artist) {
            track.artist = loaded.artist
            changed = true
        }
        if (loaded.durationMs > 0 && track.durationMs != loaded.durationMs) {
            track.durationMs = loaded.durationMs
            changed = true
        }
        if (loaded.thumbUrl.isNotBlank() && track.thumb != loaded.thumbUrl) {
            track.thumb = loaded.thumbUrl
            changed = true
        }
        if (changed) library.save()
    }

internal fun MainActivity.loadArtBitmap(track: Track, loaded: Meta): Bitmap? {
        artCache[track.uri]?.let { return it }
        val sources = listOf(track.thumb, loaded.thumbUrl).filter { it.isNotBlank() }.distinct()
        for (source in sources) {
            decodeArt(source)?.let { return it }
        }
        return null
    }

private fun MainActivity.retrieveLocalArt(targetUri: String, preferFrame: Boolean): Bitmap? {
        if (targetUri.isBlank() || isActivelyPlayingUri(targetUri)) return null
        val retriever = MediaMetadataRetriever()
        return try {
            val uri = Uri.parse(targetUri)
            when {
                targetUri.startsWith("content:") || targetUri.startsWith("file:") -> retriever.setDataSource(this, uri)
                targetUri.startsWith("/") -> retriever.setDataSource(targetUri)
                else -> retriever.setDataSource(this, uri)
            }
            if (!preferFrame) {
                retriever.embeddedPicture?.let { bytes ->
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { return it }
                }
            }
            val hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            if (preferFrame || hasVideo) {
                retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(-1L)
            } else null
        } catch (_: Exception) {
            null
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

internal fun MainActivity.decodeArt(source: String): Bitmap? = try {
        when {
            source.startsWith("embedded:") -> retrieveLocalArt(source.removePrefix("embedded:"), preferFrame = false)
            source.startsWith("video:") -> retrieveLocalArt(source.removePrefix("video:"), preferFrame = true)
            source.startsWith("content:") || source.startsWith("file:") -> {
                contentResolver.openInputStream(Uri.parse(source))?.use { android.graphics.BitmapFactory.decodeStream(it) }
            }
            source.startsWith("/") -> android.graphics.BitmapFactory.decodeFile(source)
            source.startsWith("http://") || source.startsWith("https://") -> {
                val connection = URL(source).openConnection() as java.net.HttpURLConnection
                connection.connectTimeout = 12000
                connection.readTimeout = 12000
                connection.setRequestProperty("User-Agent", "Mozilla/5.0")
                connection.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }.also { connection.disconnect() }
            }
            else -> null
        }
    } catch (_: Exception) {
        null
    }

internal fun MainActivity.readMeta(track: Track): Meta {
        val guess = track.artist.takeIf { it.isNotBlank() } ?: guessArtist(track.title)
        val youtube = track.kind == "online" && (track.uri.contains("youtube.com") || track.uri.contains("youtu.be"))
        if (youtube) {
            return try {
                val cookie = authCookieHeader("www.youtube.com")
                val info = PhoneDownload.info(track.uri, cookie)
                Meta(
                    artist = info.artist.ifBlank { guess },
                    durationMs = info.durationMs.takeIf { it > 0 } ?: track.durationMs,
                    thumbUrl = info.thumbUrl.ifBlank { track.thumb },
                )
            } catch (_: Exception) {
                Meta(guess, track.durationMs, track.thumb)
            }
        }
        // Retriever + MediaPlayer on the same local URI stops playback on many phones.
        if (isActivelyPlayingUri(track.uri)) {
            return Meta(guess, track.durationMs, track.thumb)
        }
        val retriever = MediaMetadataRetriever()
        return try {
            val uri = Uri.parse(track.uri)
            when {
                track.uri.startsWith("content:") || track.uri.startsWith("file:") -> retriever.setDataSource(this, uri)
                track.uri.startsWith("/") -> retriever.setDataSource(track.uri)
                track.uri.startsWith("http://") || track.uri.startsWith("https://") -> retriever.setDataSource(track.uri, HashMap())
                else -> retriever.setDataSource(this, uri)
            }
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.takeIf { it.isNotBlank() }
                ?: guess
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toIntOrNull()
                ?: track.durationMs
            val embedded = retriever.embeddedPicture
            val hasVideo = track.video || retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            var thumb = track.thumb
            var artBitmap: Bitmap? = null
            if (embedded != null) {
                artBitmap = android.graphics.BitmapFactory.decodeByteArray(embedded, 0, embedded.size)
                if (artBitmap != null && thumb.isBlank()) thumb = "embedded:${track.uri}"
            }
            if (artBitmap == null && hasVideo) {
                artBitmap = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(-1L)
                if (artBitmap != null && thumb.isBlank()) thumb = "video:${track.uri}"
            }
            if (artBitmap != null) artCache[track.uri] = artBitmap
            Meta(artist, duration, thumb)
        } catch (_: Exception) {
            Meta(guess, track.durationMs, track.thumb)
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

