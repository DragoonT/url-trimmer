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
import android.media.audiofx.DynamicsProcessing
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
import android.view.WindowInsets
import android.view.WindowInsetsController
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

class MainActivity : Activity() {
    internal lateinit var library: Library
    internal lateinit var engine: Engine
    internal lateinit var body: FrameLayout
    internal lateinit var shell: FrameLayout
    internal lateinit var miniWrap: LinearLayout
    internal lateinit var downloadStrip: LinearLayout
    internal lateinit var downloadTrack: FrameLayout
    internal lateinit var downloadFill: View
    internal lateinit var downloadLabel: TextView
    internal var onlineType = 0
    internal var onlineFormat = 0
    internal var onlineDraft = ""
    internal val onlineChoices = mutableListOf<Pair<String, String>>()
    internal val onlinePicked = mutableSetOf<Int>()
    internal var streamBusy = false
    internal var streamGen = 0
    /** True while advancing/loading the next track so shade Play cannot restart the finished one. */
    internal var trackSwitching = false
    internal var catalogBusy = false
    internal var streamHeaders: Map<String, String> = emptyMap()
    internal var streamPageUri = ""
    internal var streamAudioOnly = false
    internal val downloadChoices = mutableListOf<Pair<String, String>>()
    internal val downloadPicked = mutableSetOf<Int>()
    internal var downloadChoiceUrl = ""
    internal var downloadBusy = false
    internal var downloadCleared = false
    internal lateinit var bottomNav: LinearLayout
    internal val history = ArrayDeque<Page>()
    internal var fullscreen = false
    internal var fullscreenChrome: View? = null
    internal var playerStage: FrameLayout? = null
    internal var playerBelow: View? = null
    internal var playerClockLine: TextView? = null
    internal var playerFullButton: TextView? = null
    internal var playerVideoTitle: TextView? = null
    internal var playerUnlock: TextView? = null
    internal var holdPortraitPlayer = false
    internal var screenLocked = false
    internal var playbackSpeed = 1f
    internal var sleepMinutes = 0
    internal val sleepStop = Runnable {
        sleepMinutes = 0
        engine.pause(fromUser = true)
        toast("Sleep timer")
        refreshChrome()
    }
    internal var pictureWidth = 0
    internal var pictureHeight = 0
    internal val hideFullscreenChrome = Runnable { fullscreenChrome?.visibility = View.GONE }
    internal var seeking = false
    internal var editorFile: File? = null
    internal var downloadType = 0
    internal var downloadMode = 0
    internal var downloadFormat = 0
    internal var downloadQuality = 0
    internal var downloadAudio = 0
    internal var downloadImageType = 0
    internal var downloadVideoType = 0
    internal var downloadAudioType = 0
    internal var downloadPictureQuality = 0
    internal var downloadAuth = 2
    internal var downloadThumb = false
    internal var downloadPlatform = 0
    internal var cookieName = ""
    internal var draftUrl = ""
    internal var draftName = ""
    internal var draftStart = ""
    internal var draftEnd = ""
    internal var draftVolume = "1"
    internal var urlScrollY = 0
    internal var urlScrollHold = false
    internal var urlField: EditText? = null
    internal var urlFormatHost: LinearLayout? = null
    internal var urlRestHost: LinearLayout? = null
    internal var urlDownloadLabel: TextView? = null
    internal var onlineRestHost: LinearLayout? = null
    internal var onlineChoiceHost: LinearLayout? = null
    internal var playbackQuality = "Source"
    internal var chosenHeight = 0
    internal var playerQuality: TextView? = null
    internal var dark = true
    internal var notesOn = true
    internal var dragAnchor = 0f
    internal val dragShift = HashMap<View, Int>()
    internal var miniTitle: TextView? = null
    internal var miniPlay: Glyph? = null
    internal var playerSeek: SeekBar? = null
    internal var playerTime: TextView? = null
    internal var playerTotal: TextView? = null
    internal var playerPlay: Glyph? = null
    internal var playerShuffle: Glyph? = null
    internal var playerRepeat: Glyph? = null
    internal var playerTitle: TextView? = null
    internal var playerArtist: TextView? = null
    internal var videoHost: FrameLayout? = null
    /** Reused across Player/Queue/Fullscreen rebuilds so video playhead does not jump. */
    internal var videoTexture: TextureView? = null
    internal var savedVideoSurfaceTexture: android.graphics.SurfaceTexture? = null
    internal var motion = 0
    internal var closingSheet = false
    internal lateinit var session: MediaSession
    internal var noteKey = ""
    internal var askedNotes = false
    internal var noteDenied = false
    internal var notesDialog: View? = null
    internal var appModal: View? = null
    internal var serviceUp = false
    internal var cover: Bitmap? = null
    internal val metaCache = HashMap<String, Meta>()
    internal val artCache = HashMap<String, Bitmap>()
    internal val metaLoading = HashSet<String>()
    internal val metaLabels = ArrayList<Pair<String, TextView>>()
    internal val artViews = ArrayList<Pair<String, RecordView>>()
    internal val ticker = Handler(Looper.getMainLooper())
    internal val tick = object : Runnable {
        override fun run() {
            refreshClock()
            // Keep checking while the app stays open so a new release can popup without quitting.
            if (appInForeground) maybeCheckUpdate(force = false)
            ticker.postDelayed(this, 400)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        library = Library(this)
        val prefs = getSharedPreferences("trim-playlist", MODE_PRIVATE)
        dark = prefs.getBoolean("dark", true)
        notesOn = prefs.getBoolean("notes", true)
        downloadType = prefs.getInt("trim-type", 0)
        downloadMode = prefs.getInt("trim-mode", 0)
        downloadFormat = prefs.getInt("trim-format", 0)
        downloadQuality = prefs.getInt("trim-quality", 0)
        downloadAudio = prefs.getInt("trim-audio", 0)
        downloadImageType = prefs.getInt("trim-image-type", 0)
        downloadVideoType = prefs.getInt("trim-video-type", 0)
        downloadAudioType = prefs.getInt("trim-audio-type", 0)
        downloadPictureQuality = prefs.getInt("trim-picture-quality", 0)
        downloadAuth = prefs.getInt("trim-auth", 2)
        downloadThumb = prefs.getBoolean("trim-thumb", false)
        downloadPlatform = prefs.getInt("trim-platform", 0)
        cookieName = prefs.getString("trim-cookie", "") ?: ""
        draftUrl = prefs.getString("trim-url", "") ?: ""
        draftName = prefs.getString("trim-name", "") ?: ""
        draftStart = prefs.getString("trim-start", "") ?: ""
        draftEnd = prefs.getString("trim-end", "") ?: ""
        draftVolume = prefs.getString("trim-volume", "1") ?: "1"
        engine = Engine()
        engine.onChange = { refreshChrome() }
        PhoneDownload.initEngine(applicationContext)
        thread { runCatching { PhoneDownload.refreshEngine(applicationContext) } }
        session = MediaSession(this, "TrimPlaylist")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { runOnUiThread { if (!engine.playing()) togglePlay() } }
            override fun onPause() { runOnUiThread { if (engine.playing()) togglePlay() } }
            override fun onSkipToNext() { runOnUiThread { step(1) } }
            override fun onSkipToPrevious() { runOnUiThread { step(-1) } }
            override fun onSeekTo(pos: Long) { runOnUiThread { engine.seek(pos.toInt()) } }
        })
        PlaybackBridge.onAction = { action ->
            runOnUiThread {
                when (action) {
                    PlaybackService.PREV -> step(-1)
                    PlaybackService.NEXT -> step(1)
                    PlaybackService.TOGGLE -> togglePlay()
                }
            }
        }
        history.add(Page.LIST)
        shell = FrameLayout(this).apply { setBackgroundColor(pageBg()) }
        body = FrameLayout(this)
        miniWrap = column(0, 0, 0, 0)
        val column = column(0, 0, 0, 0).apply { setBackgroundColor(pageBg()) }
        column.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))
        downloadStrip = column(px(14), px(10), px(14), px(10)).apply {
            background = stroked(cardBg(), 12)
            visibility = View.GONE
            setOnClickListener {
                val full = downloadLabel.text?.toString().orEmpty().trim()
                if (full.isNotBlank()) appConfirm(title = "Status", message = full, confirmLabel = "OK", cancelLabel = "Clear", onConfirm = { }, onCancel = { downloadCleared = true; downloadStrip.visibility = View.GONE })
            }
        }
        downloadLabel = label(" ", 13f, ink(), false).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f)
        }
        val clear = label("Clear", 13f, BRAND, true).apply {
            gravity = Gravity.CENTER
            minHeight = px(36)
            setPadding(px(12), px(6), px(4), px(6))
            contentDescription = "Clear status"
            setOnClickListener { downloadCleared = true; downloadStrip.visibility = View.GONE }
        }
        val head = row().apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(downloadLabel)
        head.addView(clear)
        downloadTrack = FrameLayout(this).apply { background = rounded(if (dark) Color.rgb(36, 40, 50) else Color.rgb(210, 214, 220), 3) }
        downloadFill = View(this).apply {
            background = rounded(BRAND, 3)
            pivotX = 0f
            scaleX = 0f
        }
        downloadTrack.addView(downloadFill, FrameLayout.LayoutParams(MATCH, MATCH))
        downloadStrip.addView(head)
        downloadStrip.addView(downloadTrack, LinearLayout.LayoutParams(MATCH, px(4)).apply { topMargin = px(8) })
        column.addView(downloadStrip, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            marginStart = px(16)
            marginEnd = px(16)
            topMargin = px(4)
            bottomMargin = px(6)
        })
        column.addView(miniWrap)
        buildNav()
        column.addView(bottomNav)
        shell.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        shell.setOnApplyWindowInsetsListener { view, insets ->
            val hideBars = fullscreen && history.lastOrNull() == Page.PLAYER
            if (hideBars) {
                view.setPadding(0, 0, 0, 0)
            } else if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        setContentView(shell)
        shell.requestApplyInsets()
        applyBars()
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { handleBack() }
        }
        show()
        ticker.post(tick)
        if (notesOn) ensureNotePermission()
        // Like PC: reopen at the saved track + time (paused).
        shell.post { restorePlaybackSession() }
    }

    override fun onStart() {
        super.onStart()
        appInForeground = true
        // Check as soon as the activity is visible — warm process, no force-stop needed.
        shell.post { maybeCheckUpdate(force = true) }
    }

    override fun onResume() {
        super.onResume()
        // Resume in-app install after the user allows installs from this app.
        val pending = pendingUpdateApk
        if (pending.isNotBlank() && packageManager.canRequestPackageInstalls()) {
            pendingUpdateApk = ""
            installUpdateApk(File(pending))
        }
    }

    override fun onPause() {
        persistPlaybackPosition()
        super.onPause()
    }

    override fun onStop() {
        appInForeground = false
        persistPlaybackPosition()
        super.onStop()
    }

    /** Flush playhead so closing the app at 3:20 restores 3:20 next launch. */
    internal fun persistPlaybackPosition() {
        if (library.currentTrack < 0 && !engine.ready) return
        if (engine.ready) library.positionMs = engine.position().coerceAtLeast(0)
        library.save(sync = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("openPlayer", false) && library.currentTrack >= 0 && history.last() != Page.PLAYER) {
            motion = 1
            history.add(Page.PLAYER)
            show()
        }
    }

    override fun onDestroy() {
        ticker.removeCallbacks(tick)
        PlaybackBridge.onAction = null
        noteKey = ""
        releasePersistentVideo(force = true)
        stopService(Intent(this, PlaybackService::class.java))
        session.release()
        engine.release()
        super.onDestroy()
    }

    internal var updateBusy = false
    internal var pendingUpdateApk = ""
    internal var updateChecking = false
    internal var appInForeground = false
    internal var lastUpdateCheckMs = 0L
    internal var sessionRestored = false
    internal var updateOverlay: View? = null
    internal var latestLine = ""
    internal var latestApk = ""
    internal var latestVersion = ""

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 44) {
            noteDenied = grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED
            if (!noteDenied) syncSession(true)
        }
        if (requestCode == 45 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
            addDownload()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val track = library.current().tracks.getOrNull(library.currentTrack)
        if (track?.video != true || history.lastOrNull() != Page.PLAYER || screenLocked) return
        val landscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (!landscape) holdPortraitPlayer = false
        if (!holdPortraitPlayer) fullscreen = landscape
        if (playerStage != null) applyVideoLayout() else show()
    }

    internal fun enterFullscreen() {
        holdPortraitPlayer = false
        screenLocked = false
        fullscreen = true
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (playerStage != null) {
            applyVideoLayout()
            revealFullscreenChrome()
        } else {
            show()
        }
    }

    internal fun exitFullscreen() {
        screenLocked = false
        holdPortraitPlayer = true
        fullscreen = false
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (playerStage != null) applyVideoLayout() else show()
    }

    /** Tap shows the transport bar. It hides again on its own, the way YouTube does. */
    internal fun revealFullscreenChrome() {
        val chrome = fullscreenChrome ?: return
        chrome.visibility = View.VISIBLE
        shell.removeCallbacks(hideFullscreenChrome)
        shell.postDelayed(hideFullscreenChrome, 3000)
    }

    internal fun toggleFullscreenChrome() {
        if (screenLocked) {
            playerUnlock?.visibility = if (playerUnlock?.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            return
        }
        val chrome = fullscreenChrome ?: return
        if (chrome.visibility == View.VISIBLE) {
            shell.removeCallbacks(hideFullscreenChrome)
            chrome.visibility = View.GONE
        } else {
            revealFullscreenChrome()
        }
    }

    internal fun applyFullscreenSystem(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val controller = window.insetsController
            if (controller != null) {
                if (on) {
                    controller.hide(WindowInsets.Type.systemBars())
                    controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else {
                    controller.show(WindowInsets.Type.systemBars())
                }
            }
            shell.requestApplyInsets()
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (on) {
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
    }

    // Android 12 and older still deliver Back here. Android 13 and later use the callback registered in onCreate.
    @Deprecated("Phone back stack")
    // unslop-anything-ignore back-gesture
    override fun onBackPressed() {
        handleBack()
    }

    internal fun handleBack() {
        if (appModal != null) {
            dismissAppModal()
            return
        }
        if (fullscreen) {
            exitFullscreen()
            return
        }
        if (history.size > 1) {
            closingSheet = history.last() == Page.PLAYER || history.last() == Page.QUEUE
            motion = -1
            history.removeLast()
            show()
            return
        }
        if (history.lastOrNull() != Page.LIST) {
            history.clear()
            history.add(Page.LIST)
            motion = 0
            show()
            return
        }
        finish()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        if (requestCode == PICK_MEDIA) addPickedMedia(data)
        if (requestCode == PICK_COOKIE) importCookie(data.data)
    }

    /** Redraw the list in place. Playback stays up; the player page is not rebuilt. */
    internal fun refreshAfterPlaylistChange() {
        val page = history.lastOrNull()
        if (page == Page.DETAIL || page == Page.LIST || page == Page.QUEUE) {
            show()
            return
        }
        if (engine.ready || engine.playing()) {
            val track = library.current().tracks.getOrNull(library.currentTrack)
            if (page == Page.PLAYER) {
                playerTitle?.text = track?.title ?: "Select a track"
                playerVideoTitle?.text = track?.title ?: ""
                playerArtist?.text = track?.let { trackLine(it) } ?: " "
            }
            refreshChrome()
            return
        }
        show()
    }

    internal fun show() {
        shell.removeCallbacks(hideFullscreenChrome)
        fullscreenChrome = null
        playerStage = null
        playerBelow = null
        playerClockLine = null
        playerFullButton = null
        playerVideoTitle = null
        playerUnlock = null
        playerSeek = null
        playerTime = null
        playerTotal = null
        playerPlay = null
        playerTitle = null
        playerArtist = null
        urlField = null
        urlFormatHost = null
        urlRestHost = null
        urlDownloadLabel = null
        onlineRestHost = null
        onlineChoiceHost = null
        videoHost = null
        metaLabels.clear()
        artViews.clear()
        val page = history.last()
        val pageView = when (page) {
            Page.LIST -> listPage()
            Page.DETAIL -> detailPage()
            Page.PLAYER -> playerPage()
            Page.QUEUE -> queuePage()
            Page.URL -> urlPage()
            Page.ONLINE -> onlinePage()
            Page.EDITOR -> editorPage()
            Page.SIGNIN -> signInPage()
            Page.SETTINGS -> settingsPage()
            Page.ABOUT -> aboutPage()
        }
        val previous = if (body.childCount > 0) body.getChildAt(body.childCount - 1) else null
        val direction = motion
        val sheet = closingSheet
        motion = 0
        closingSheet = false
        body.addView(pageView, FrameLayout.LayoutParams(MATCH, MATCH))
        pageView.isFocusableInTouchMode = true
        pageView.post {
            pageView.clearFocus()
            if (page != Page.URL && page != Page.ONLINE && page != Page.EDITOR) pageView.requestFocus()
        }
        if (previous == null || direction == 0) {
            if (previous != null) body.removeView(previous)
        } else if (direction > 0 && (page == Page.PLAYER || page == Page.QUEUE)) {
            val travel = resources.displayMetrics.heightPixels.toFloat()
            pageView.translationY = travel
            pageView.animate().translationY(0f).setDuration(280).setInterpolator(DecelerateInterpolator()).withEndAction {
                body.removeView(previous)
            }.start()
        } else if (direction > 0) {
            val travel = resources.displayMetrics.widthPixels.toFloat()
            pageView.translationX = travel
            pageView.animate().translationX(0f).setDuration(240).withEndAction { body.removeView(previous) }.start()
        } else if (sheet) {
            body.removeView(pageView)
            body.addView(pageView, 0)
            previous.animate().translationY(resources.displayMetrics.heightPixels.toFloat()).setDuration(240).withEndAction {
                body.removeView(previous)
            }.start()
        } else {
            body.removeView(pageView)
            body.addView(pageView, 0)
            previous.animate().translationX(resources.displayMetrics.widthPixels.toFloat()).setDuration(220).withEndAction {
                body.removeView(previous)
            }.start()
        }
        refreshMini()
        placeDownload()
        placeNav()
        applyFullscreenSystem(page == Page.PLAYER && fullscreen)
    }

    internal fun open(page: Page) {
        motion = 1
        history.add(page)
        show()
    }

    internal fun EditText.remember(current: String, assign: (String) -> Unit): EditText {
        setText(current)
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { assign(s?.toString().orEmpty()); saveTrim() }
        })
        return this
    }

    internal inner class Engine {
        private val player = MediaPlayer()
        private var token = 0
        var surface: Surface? = null
        var ready = false
        var volume = 1f
        var trackGain = 1f
        private var dp: DynamicsProcessing? = null
        private var queued: Pair<Uri, Int>? = null
        private var queuedGain = 1f
        private var videoMode = false
        private var streamRetries = 0
        private var onlineUri = false
        var onChange: (() -> Unit)? = null
        /** False after the user pauses/stops — blocks Reels-style auto-resume on app re-entry / focus gain. */
        var wantPlay = false
        private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(audioAttributes())
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        pauseInternal()
                        onChange?.invoke()
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        pauseInternal()
                        onChange?.invoke()
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        // Only resume after a system interruption, never after an explicit user pause.
                        if (wantPlay && ready && !playing()) {
                            try {
                                player.start()
                                onChange?.invoke()
                            } catch (_: IllegalStateException) {
                            }
                        }
                    }
                }
            }
            .build()

        fun attach(next: Surface) {
            surface = next
            if (videoMode) {
                try { player.setSurface(next) } catch (_: IllegalStateException) {}
                // Next-track may have started with a null surface (audio only). Rebind is enough.
                if (ready && queued == null) {
                    onChange?.invoke()
                    return
                }
            }
            // If media is already running, only rebind the surface — never restart from a queued seek.
            if (ready && queued == null) return
            queued?.let { (uri, seek) ->
                queued = null
                play(uri, true, seek, queuedGain, queuedOnline, queuedAutoplay)
            }
        }

        fun detach() {
            try { player.setSurface(null) } catch (_: IllegalStateException) {}
            surface = null
        }

        private var queuedOnline = false
        private var queuedAutoplay = true
        fun queue(uri: Uri, seekMs: Int, gain: Float, online: Boolean = false, autoplay: Boolean = true) {
            queued = uri to seekMs
            queuedGain = gain
            queuedOnline = online
            queuedAutoplay = autoplay
            videoMode = true
        }

        fun play(uri: Uri, video: Boolean, seekMs: Int, gain: Float = trackGain, online: Boolean = false, autoplay: Boolean = true) {
            trackGain = gain.coerceIn(0.5f, 5f)
            val current = ++token
            ready = false
            wantPlay = autoplay
            videoMode = video
            queued = null
            streamRetries = 0
            // Only treat as online when this play request is an Online stream — never because
            // a previous Online page URL is still sitting in streamPageUri after switching offline.
            onlineUri = online && (uri.scheme == "http" || uri.scheme == "https")
            if (!onlineUri) {
                streamPageUri = ""
                streamHeaders = emptyMap()
            }
            // Paused restore must not take audio focus — that used to auto-start on re-entry.
            if (autoplay) {
                getSystemService(AudioManager::class.java).requestAudioFocus(focusRequest)
            }
            try {
                player.reset()
                player.setWakeMode(this@MainActivity, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                player.setAudioAttributes(audioAttributes())
                val headers = when {
                    onlineUri && streamHeaders.isNotEmpty() -> streamHeaders
                    onlineUri && uri.host?.contains("googlevideo") == true -> mapOf(
                        "User-Agent" to "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip",
                        "Referer" to "https://www.youtube.com/",
                    )
                    else -> emptyMap()
                }
                if (headers.isEmpty()) player.setDataSource(this@MainActivity, uri) else player.setDataSource(this@MainActivity, uri, headers)
                player.setSurface(if (video) surface else null)
                player.setOnVideoSizeChangedListener { _, width, height ->
                    if (current != token || width <= 0 || height <= 0) return@setOnVideoSizeChangedListener
                    runOnUiThread {
                        pictureWidth = width
                        pictureHeight = height
                        fitPicture()
                    }
                }
                player.setOnPreparedListener {
                    if (current != token) return@setOnPreparedListener
                    ready = true
                    trackSwitching = false
                    streamRetries = 0
                    if (videoMode) try { player.setSurface(surface) } catch (_: IllegalStateException) {}
                    applyVolume()
                    applySpeed()
                    if (seekMs > 0) it.seekTo(seekMs)
                    if (autoplay && wantPlay) it.start()
                    onChange?.invoke()
                }
                player.setOnCompletionListener {
                    if (current != token) return@setOnCompletionListener
                    // PlaybackCompleted still reports ready; clear it so shade Play cannot
                    // restart this finished track while we advance to the next one.
                    ready = false
                    trackSwitching = true
                    onChange?.invoke()
                    onTrackEnded()
                }
                player.setOnErrorListener { _, _, _ ->
                    if (current != token) return@setOnErrorListener true
                    val position = try { player.currentPosition } catch (_: IllegalStateException) { seekMs }
                    ready = false
                    trackSwitching = false
                    // Offline / saved files must never fall back into the Online reconnect path.
                    val currentTrack = library.current().tracks.getOrNull(library.currentTrack)
                    if (currentTrack != null && isLocalTrack(currentTrack)) {
                        onlineUri = false
                        streamPageUri = ""
                        streamHeaders = emptyMap()
                        toast("Couldn't play that track")
                        onChange?.invoke()
                        return@setOnErrorListener true
                    }
                    if (onlineUri && streamPageUri.isNotBlank() && streamRetries < 4) {
                        streamRetries += 1
                        trackSwitching = true
                        toast("Reconnecting stream…")
                        retryOnlineStream(position)
                        return@setOnErrorListener true
                    }
                    toast("Couldn't play that track")
                    onChange?.invoke()
                    true
                }
                player.prepareAsync()
            } catch (_: Exception) {
                ready = false
                trackSwitching = false
                toast("Couldn't open that track")
                onChange?.invoke()
            }
        }

        fun toggle() {
            if (!ready) return
            if (playing()) pause(fromUser = true) else resumeFromUser()
        }

        fun resumeFromUser() {
            wantPlay = true
            getSystemService(AudioManager::class.java).requestAudioFocus(focusRequest)
            if (ready) try { player.start() } catch (_: IllegalStateException) {}
        }

        fun pause(fromUser: Boolean = false) {
            if (fromUser) {
                wantPlay = false
                try {
                    getSystemService(AudioManager::class.java).abandonAudioFocusRequest(focusRequest)
                } catch (_: Exception) {
                }
            }
            pauseInternal()
        }

        private fun pauseInternal() {
            if (ready) try { if (player.isPlaying) player.pause() } catch (_: IllegalStateException) {}
        }

        fun stop() {
            token += 1
            ready = false
            wantPlay = false
            trackSwitching = false
            queued = null
            try {
                getSystemService(AudioManager::class.java).abandonAudioFocusRequest(focusRequest)
            } catch (_: Exception) {
            }
            try { player.reset() } catch (_: IllegalStateException) {}
        }
        fun seek(ms: Int) { if (ready && ms >= 0) try { player.seekTo(ms) } catch (_: IllegalStateException) {} }
        fun position() = try { if (ready) player.currentPosition else library.positionMs } catch (_: IllegalStateException) { 0 }
        fun duration() = try { if (ready) player.duration.coerceAtLeast(0) else 0 } catch (_: IllegalStateException) { 0 }
        fun playing() = try { ready && player.isPlaying } catch (_: IllegalStateException) { false }
        fun applySpeed() {
            if (!ready) return
            try {
                val playingNow = player.isPlaying
                player.playbackParams = player.playbackParams.setSpeed(playbackSpeed)
                if (!playingNow) player.pause()
            } catch (_: Exception) {
            }
        }

        fun applyVolume() {
            if (!ready) return
            val effective = (volume * trackGain).coerceIn(0.5f, 5f)
            val base = effective.coerceAtMost(1f)
            try { player.setVolume(base, base) } catch (_: IllegalStateException) {}
            applyBoost(effective)
        }

        // Boost past 100% with DynamicsProcessing (Android 9+). Lower Android
        // versions and the standard player volume cap at 1.0.
        private fun applyBoost(effective: Float) {
            val db = if (effective > 1.001f) 20f * kotlin.math.log10(effective) else 0f
            if (db <= 0.01f) {
                dp?.release()
                dp = null
                return
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
            try {
                dp?.release()
                dp = null
                val config = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2, // stereo
                    false, 0, // pre-EQ
                    false, 0, // MBC
                    false, 0, // post-EQ
                    false, // limiter
                )
                    .setInputGainAllChannelsTo(db)
                    .build()
                val dpNew = DynamicsProcessing(0, player.audioSessionId, config)
                dpNew.setEnabled(true)
                dp = dpNew
            } catch (_: Exception) {
                dp = null
            }
        }
        fun release() { token += 1; surface?.release(); surface = null; dp?.release(); dp = null; player.release() }
        private fun audioAttributes() = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }

}
