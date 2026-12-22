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
import android.content.Context.MODE_PRIVATE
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
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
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


internal fun MainActivity.paintChoices(parent: LinearLayout, choices: List<Pair<String, String>>, picked: Set<Int>) {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i) as? TextView ?: continue
            val index = child.tag as? Int ?: continue
            if (index !in choices.indices) continue
            val on = index in picked
            child.text = if (on) "✓  ${choices[index].first}" else "○  ${choices[index].first}"
            child.background = rounded(if (on) selectedBg() else fieldBg(), 10)
        }
    }

internal fun MainActivity.urlPage(): View {
        val scroll = ScrollView(this).apply { setBackgroundColor(pageBg()) }
        val form = column(px(16), px(12), px(16), px(8))
        form.addView(pageHead("Trim URL") {
            appChoices("Trim URL", arrayOf("Paste URL", "Clear")) { which ->
                if (which == 0) {
                    val clip = getSystemService(android.content.ClipboardManager::class.java)
                    val pasted = clip.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty().trim()
                    if (pasted.isBlank()) toast("Clipboard is empty") else {
                        draftUrl = pasted
                        downloadChoices.clear()
                        downloadPicked.clear()
                        downloadChoiceUrl = ""
                        urlField?.setText(pasted)
                        saveTrim()
                        refreshUrlRest()
                    }
                } else {
                    draftUrl = ""
                    downloadChoices.clear()
                    downloadPicked.clear()
                    downloadChoiceUrl = ""
                    urlField?.setText("")
                    saveTrim()
                    refreshUrlRest()
                }
            }
        })
        form.addView(caption("URL"))
        val url = field("Paste video or media URL here").remember(draftUrl) {
            if (it != draftUrl) {
                val hadChoices = downloadChoices.isNotEmpty()
                downloadChoices.clear()
                downloadPicked.clear()
                downloadChoiceUrl = ""
                if (hadChoices) refreshUrlRest()
            }
            draftUrl = it
        }
        urlField = url
        val urlRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = stroked(fieldBg(), 12)
            setPadding(px(12), 0, px(4), 0)
        }
        url.background = null
        url.setPadding(px(8), px(14), px(8), px(14))
        urlRow.addView(Mark(this, "link", soft()).apply {
            layoutParams = LinearLayout.LayoutParams(px(20), px(20))
        })
        urlRow.addView(url, LinearLayout.LayoutParams(0, WRAP, 1f))
        val clearBtn = FrameLayout(this).apply {
            minimumWidth = px(48)
            minimumHeight = px(48)
            contentDescription = "Clear URL"
            setOnClickListener {
                url.setText("")
                draftUrl = ""
                saveTrim()
            }
            addView(Mark(this@urlPage, "close", BRAND), FrameLayout.LayoutParams(px(18), px(18), Gravity.CENTER))
        }
        urlRow.addView(clearBtn, LinearLayout.LayoutParams(px(48), px(48)))
        form.addView(urlRow)
        form.addView(spaceH(12))
        form.addView(hairline())
        form.addView(spaceH(4))
        form.addView(caption("Type"))
        form.addView(typeTabs(downloadFormat) {
            downloadFormat = it
            saveTrim()
            refreshUrlFormat()
        })
        form.addView(spaceH(12))
        form.addView(hairline())
        form.addView(spaceH(4))
        form.addView(caption("Format"))
        val pair = row()
        urlFormatHost = pair
        fillUrlFormat(pair)
        form.addView(pair)
        form.addView(spaceH(12))
        form.addView(hairline())
        form.addView(spaceH(4))
        form.addView(caption("Save to"))
        val saveRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            background = stroked(fieldBg(), 12)
            setPadding(px(12), px(14), px(12), px(14))
            minimumHeight = px(52)
        }
        saveRow.addView(Mark(this, "folder", soft()).apply {
            layoutParams = LinearLayout.LayoutParams(px(20), px(20)).apply { marginEnd = px(8) }
        })
        saveRow.addView(label("Download/TrimPlaylist", 15f, ink(), false))
        form.addView(saveRow)
        form.addView(thumbCheck())
        val rest = column(0, 0, 0, 0)
        urlRestHost = rest
        fillUrlRest(rest)
        form.addView(rest)
        scroll.addView(form)
        scroll.setOnScrollChangeListener { _, _, y, _, _ -> urlScrollY = y }
        val root = column(0, 0, 0, px(8)).apply { setBackgroundColor(pageBg()) }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val foot = column(px(16), px(6), px(16), 0).apply { setBackgroundColor(pageBg()) }
        val download = downloadButton(urlDownloadText()) {
            val entered = try {
                PhoneDownload.normalizePageUrl(url.text.toString())
            } catch (error: Exception) {
                toast(error.message ?: "Enter a video or playlist URL")
                return@downloadButton
            }
            if (downloadBusy) {
                toast("A download is already running")
                return@downloadButton
            }
            saveTrim()
            val trimming = downloadType == 0 && downloadMode == 1
            val trimStart: Double
            val trimEnd: Double
            val trimName = draftName.trim()
            if (trimming) {
                try {
                    trimStart = clock(draftStart)
                    trimEnd = clock(draftEnd)
                } catch (error: Exception) {
                    toast(error.message ?: "Use seconds, MM:SS or HH:MM:SS")
                    return@downloadButton
                }
                if (trimStart < 0 || trimEnd <= trimStart) {
                    toast("End must be after start")
                    return@downloadButton
                }
            } else {
                trimStart = 0.0
                trimEnd = 0.0
            }
            val playlist = entered.contains("list=")
            if (downloadType == 0 && playlist) {
                if (downloadChoiceUrl != entered || downloadChoices.isEmpty()) {
                    loadDownloadChoices(entered)
                    return@downloadButton
                }
                val chosen = downloadPicked.sorted().mapNotNull { downloadChoices.getOrNull(it)?.second }
                if (chosen.isEmpty()) toast("Select a video") else beginDownload(chosen, trimming, trimStart, trimEnd, trimName)
                return@downloadButton
            }
            beginDownload(listOf(entered), trimming, trimStart, trimEnd, trimName)
        }
        urlDownloadLabel = (download as LinearLayout).getChildAt(1) as TextView
        foot.addView(download.apply {
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = px(8) }
        })
        root.addView(foot)
        return root
    }

internal fun MainActivity.urlDownloadText() =
        if (downloadType == 0 && downloadChoices.isNotEmpty()) "Download selected" else "Start download"

internal fun MainActivity.refreshUrlFormat() {
        val host = urlFormatHost ?: return
        if (history.lastOrNull() != Page.URL) return
        fillUrlFormat(host)
    }

internal fun MainActivity.refreshUrlRest() {
        val host = urlRestHost ?: return
        if (history.lastOrNull() != Page.URL) return
        fillUrlRest(host)
        val text = urlDownloadText()
        urlDownloadLabel?.text = text
        (urlDownloadLabel?.parent as? View)?.contentDescription = text
    }

internal fun MainActivity.fillUrlFormat(pair: LinearLayout) {
        pair.removeAllViews()
        val formatIcon = when (downloadFormat) {
            1 -> "music"
            2 -> "image"
            3 -> "gif"
            else -> "video"
        }
        when (downloadFormat) {
            1 -> {
                val types = listOf("MP3", "M4A", "OGG", "Opus", "FLAC", "WAV", "AAC")
                pair.addView(choiceBox(types, downloadAudioType, formatIcon) {
                    downloadAudioType = it
                    saveTrim()
                    refreshUrlFormat()
                }, LinearLayout.LayoutParams(0, WRAP, 1f))
                if (downloadAudioType !in listOf(4, 5)) {
                    pair.addView(space(8))
                    val qualities = listOf("Best", "320 kbps", "256 kbps", "192 kbps", "128 kbps", "96 kbps", "64 kbps")
                    pair.addView(choiceBox(qualities, downloadAudio) { downloadAudio = it; saveTrim() }, LinearLayout.LayoutParams(0, WRAP, 1f))
                }
            }
            2 -> {
                pair.addView(choiceBox(listOf("JPG", "PNG", "WebP", "BMP", "TIFF"), downloadImageType, formatIcon) { downloadImageType = it; saveTrim() }, LinearLayout.LayoutParams(0, WRAP, 1f))
                pair.addView(space(8))
                pair.addView(choiceBox(listOf("Best", "1920", "1280", "720", "480"), downloadPictureQuality) { downloadPictureQuality = it; saveTrim() }, LinearLayout.LayoutParams(0, WRAP, 1f))
            }
            3 -> pair.addView(choiceBox(listOf("Best", "720", "480", "360", "240"), downloadPictureQuality, formatIcon) { downloadPictureQuality = it; saveTrim() }, LinearLayout.LayoutParams(MATCH, WRAP))
            else -> {
                pair.addView(choiceBox(listOf("MP4", "WebM", "MKV", "MOV"), downloadVideoType, formatIcon) { downloadVideoType = it; saveTrim() }, LinearLayout.LayoutParams(0, WRAP, 1f))
                pair.addView(space(8))
                pair.addView(choiceBox(listOf("Best", "1080", "720", "480", "360"), downloadQuality) { downloadQuality = it; saveTrim() }, LinearLayout.LayoutParams(0, WRAP, 1f))
            }
        }
    }

internal fun MainActivity.fillUrlRest(form: LinearLayout) {
        form.removeAllViews()
        form.addView(caption("Download type"))
        form.addView(segmented(listOf("Single video", "Playlist"), downloadType) {
            downloadType = it
            downloadChoices.clear()
            downloadPicked.clear()
            downloadChoiceUrl = ""
            saveTrim()
            refreshUrlRest()
        })
        if (downloadType == 0) {
            form.addView(caption("Mode"))
            form.addView(segmented(listOf("Full download", "Trim"), downloadMode) {
                downloadMode = it
                saveTrim()
                refreshUrlRest()
            })
        }
        if (downloadType == 1) form.addView(muted("Playlist downloads always use Full mode and each video’s original title."))
        val name = field("Use original title").remember(draftName) { draftName = it }
        val start = field("0:00").remember(draftStart) { draftStart = it }
        val end = field("3:30").remember(draftEnd) { draftEnd = it }
        if (downloadType == 0) {
            form.addView(caption("Filename (optional)"))
            form.addView(name)
            form.addView(muted("Leave this empty to keep the name from the link."))
        }
        if (downloadType == 0 && downloadMode == 1) {
            form.addView(caption("Start"))
            form.addView(start)
            form.addView(caption("End"))
            form.addView(end)
            form.addView(muted("The saved file is cut from Start to End."))
        }
        drop(form, "Authentication", listOf("Cookie file", "Platform account", "No authentication"), downloadAuth) {
            downloadAuth = it
            saveTrim()
            refreshUrlRest()
        }
        if (downloadAuth == 0) cookiePicker(form)
        if (downloadAuth == 1) platformPicker(form)
        form.addView(caption("Volume multiplier"))
        val volume = field("1").remember(draftVolume.ifBlank { "1" }) { draftVolume = it.ifBlank { "1" } }
        form.addView(volume)
        form.addView(muted("1 = original volume · 2 = boost"))
        form.addView(muted("Add a saved file to a playlist from the playlist screen."))
        val picking = downloadType == 0 && downloadChoices.isNotEmpty()
        if (picking) {
            form.addView(spaceH(8))
            form.addView(muted(if (downloadMode == 1) "Choose one video. Nothing is downloaded until you continue." else "Choose the videos in this playlist. Nothing is downloaded until you continue."))
            downloadChoices.forEachIndexed { index, (title, _) ->
                val picked = index in downloadPicked
                form.addView(spaceH(6))
                form.addView(TextView(this).apply {
                    text = if (picked) "✓  $title" else "○  $title"
                    setTextColor(ink())
                    textSize = 16f
                    setPadding(px(12), px(12), px(12), px(12))
                    background = rounded(if (picked) selectedBg() else fieldBg(), 10)
                    tag = index
                    setOnClickListener {
                        if (downloadMode == 1) {
                            downloadPicked.clear()
                            downloadPicked.add(index)
                        } else if (index in downloadPicked) {
                            downloadPicked.remove(index)
                        } else {
                            downloadPicked.add(index)
                        }
                        paintChoices(form, downloadChoices, downloadPicked)
                    }
                })
            }
        }
        form.addView(spaceH(8))
    }

internal fun MainActivity.cookiePicker(form: LinearLayout) {
        val names = cookiesDir().listFiles()?.filter { it.extension.equals("txt", true) }?.map { it.name } ?: emptyList()
        val options = listOf("No cookies") + names
        val selected = options.indexOf(cookieName).let { if (it < 0) 0 else it }
        drop(form, "Cookies", options, selected) { cookieName = if (it == 0) "" else options[it]; saveTrim() }
        form.addView(solid("Create new") { createCookie() })
    }

internal fun MainActivity.createCookie() {
        appChoices("Create cookie file", arrayOf("Manual .txt", "Import .txt file")) { which ->
            if (which == 0) {
                appPrompt("Cookie file name", "cookies", "Edit", hint = "File name") { raw ->
                    val clean = raw.ifBlank { "cookies" }.removeSuffix(".txt") + ".txt"
                    editorFile = File(cookiesDir(), clean)
                    if (!editorFile!!.exists()) editorFile!!.writeText("# Netscape HTTP Cookie File\n")
                    cookieName = clean
                    saveTrim()
                    open(Page.EDITOR)
                }
            } else {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "text/plain"
                }, PICK_COOKIE)
            }
        }
    }

internal fun MainActivity.editorPage(): View {
        val file = editorFile ?: File(cookiesDir(), "cookies.txt")
        val root = column(px(16), px(12), px(16), px(12)).apply { setBackgroundColor(pageBg()) }
        root.addView(label(file.name, 18f, ink(), true))
        root.addView(muted("Type the cookie file here, the same way you would in a text editor."))
        val editor = EditText(this).apply {
            setTextColor(ink())
            setHintTextColor(MUTED)
            typeface = Typeface.MONOSPACE
            background = rounded(Color.rgb(20, 24, 32), 10)
            setPadding(px(12), px(12), px(12), px(12))
            gravity = Gravity.TOP
        }
        root.addView(editor, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(solid("Save") {
            cookiesDir().mkdirs()
            file.writeText(editor.text.toString())
            cookieName = file.name
            toast("Saved ${file.name}")
            onBackPressed()
        })
        return root
    }

internal fun MainActivity.platformPicker(form: LinearLayout) {
        val names = listOf("YouTube", "Facebook", "Instagram", "X / Twitter", "TikTok", "Twitch")
        drop(form, "Platform", names, downloadPlatform) {
            downloadPlatform = it
            saveTrim()
            if (history.lastOrNull() == Page.ONLINE) refreshOnlineRest() else refreshUrlRest()
        }
        val connected = getSharedPreferences("trim-playlist", MODE_PRIVATE).getBoolean(platformKey(), false)
        form.addView(muted(if (connected) "Signed in on this phone." else "Not signed in."))
        form.addView(solid(if (connected) "Open ${names[downloadPlatform]} again" else "Sign in to ${names[downloadPlatform]}") {
            open(Page.SIGNIN)
        })
    }

internal fun MainActivity.signInPage(): View {
        val names = listOf("YouTube", "Facebook", "Instagram", "X / Twitter", "TikTok", "Twitch")
        val urls = listOf(
            "https://accounts.google.com/ServiceLogin?service=youtube&hl=en&passive=true&continue=https%3A%2F%2Fm.youtube.com%2F",
            "https://m.facebook.com/login",
            "https://www.instagram.com/accounts/login/",
            "https://x.com/i/flow/login",
            "https://www.tiktok.com/login",
            "https://www.twitch.tv/login",
        )
        val root = column(0, 0, 0, 0).apply { setBackgroundColor(Color.WHITE) }
        val bar = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(pageBg())
            setPadding(px(12), px(10), px(12), px(10))
        }
        bar.addView(label(names[downloadPlatform], 18f, ink(), true), LinearLayout.LayoutParams(0, WRAP, 1f))
        val done = TextView(this).apply {
            text = "Done"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 15f
            background = rounded(BRAND, 12)
            setPadding(px(16), px(8), px(16), px(8))
            setOnClickListener {
                val signedIn = sessionSaved()
                getSharedPreferences("trim-playlist", MODE_PRIVATE).edit().putBoolean(platformKey(), signedIn).apply()
                toast(if (signedIn) "Signed in to ${names[downloadPlatform]}" else "Finish the login on this page, then tap Done")
                if (signedIn) onBackPressed()
            }
        }
        bar.addView(done)
        root.addView(bar)
        val status = TextView(this).apply {
            text = "Loading ${names[downloadPlatform]} inside Trim Playlist"
            setTextColor(Color.rgb(30, 30, 30))
            textSize = 13f
            setPadding(px(12), px(8), px(12), px(8))
            setBackgroundColor(Color.rgb(232, 236, 242))
        }
        root.addView(status)
        val activity = this
        val holder = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        val pages = ArrayDeque<WebView>()
        val browserUa = WebSettings.getDefaultUserAgent(this)
            .replace("; wv", "")
            .replace("Version/4.0 ", "")
        lateinit var client: WebViewClient
        lateinit var chrome: WebChromeClient
        fun prepare(page: WebView) {
            page.setBackgroundColor(Color.WHITE)
            val cookies = CookieManager.getInstance()
            cookies.setAcceptCookie(true)
            cookies.setAcceptThirdPartyCookies(page, true)
            page.settings.javaScriptEnabled = true
            page.settings.domStorageEnabled = true
            page.settings.javaScriptCanOpenWindowsAutomatically = true
            page.settings.setSupportMultipleWindows(true)
            page.settings.mediaPlaybackRequiresUserGesture = true
            page.settings.userAgentString = browserUa
            page.webViewClient = client
            page.webChromeClient = chrome
        }
        fun show(page: WebView) {
            holder.removeAllViews()
            holder.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        client = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme == "http" || scheme == "https") return false
                if (scheme == "intent") {
                    val opened = runCatching {
                        val intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                        intent.addCategory(Intent.CATEGORY_BROWSABLE)
                        intent.component = null
                        intent.selector = null
                        startActivity(intent)
                    }.isSuccess
                    if (!opened) {
                        val next = externalFallback(uri)
                        if (next != null) view.loadUrl(next)
                        else status.text = "Approve the Google prompt on this phone, then return here"
                    }
                    return true
                }
                val next = externalFallback(uri)
                if (next != null) view.loadUrl(next)
                else status.text = "That link stays inside Trim Playlist"
                return true
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                val page = view ?: return
                if (url.isNullOrBlank() || url == "about:blank") {
                    if (page.canGoBack()) page.goBack()
                    else status.text = "The sign-in step came back blank. Tap Sign in again."
                    return
                }
                status.text = "Sign in on this page, then tap Done"
            }
            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    status.text = error?.description?.toString()?.ifBlank { null } ?: "Could not open the sign-in page"
                }
            }
        }
        val watch = object : Runnable {
            override fun run() {
                if (!status.isAttachedToWindow) return
                if (sessionSaved()) {
                    getSharedPreferences("trim-playlist", MODE_PRIVATE).edit().putBoolean(platformKey(), true).apply()
                    downloadAuth = 1
                    saveTrim()
                    toast("Signed in to ${names[downloadPlatform]}")
                    onBackPressed()
                    return
                }
                status.postDelayed(this, 1000)
            }
        }
        status.postDelayed(watch, 1500)
        chrome = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99 && status.text.startsWith("Loading")) {
                    status.text = "Loading ${names[downloadPlatform]} · $newProgress%"
                }
            }
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                // Google's account and 2FA step open a new window. Keep it on screen.
                val popup = WebView(activity)
                prepare(popup)
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = popup
                resultMsg.sendToTarget()
                pages.addLast(popup)
                show(popup)
                return true
            }
            override fun onCloseWindow(window: WebView) {
                if (pages.size > 1 && window == pages.last()) {
                    pages.removeLast()
                    window.destroy()
                    show(pages.last())
                }
            }
        }
        val web = WebView(this)
        prepare(web)
        pages.addLast(web)
        show(web)
        web.loadUrl(urls[downloadPlatform])
        root.addView(holder, LinearLayout.LayoutParams(MATCH, 0, 1f))
        return root
    }

internal fun MainActivity.externalFallback(uri: Uri): String? {
        val raw = uri.toString()
        val browser = Regex("browser_fallback_url=([^;]+)").find(raw)?.groupValues?.getOrNull(1)
        if (!browser.isNullOrBlank()) return Uri.decode(browser)
        if (uri.scheme.equals("intent", true)) {
            val body = raw.removePrefix("intent:").substringBefore("#Intent")
            val inner = Regex("scheme=([^;]+)").find(raw)?.groupValues?.getOrNull(1)
            if ((inner == "http" || inner == "https") && body.startsWith("//")) return "$inner:$body"
        }
        return null
    }

internal fun MainActivity.platformForUrl(pageUrl: String): Int? {
        val host = Uri.parse(pageUrl).host?.lowercase().orEmpty()
        return when {
            host.contains("youtube.com") || host.contains("youtu.be") -> 0
            host.contains("facebook.com") -> 1
            host.contains("instagram.com") -> 2
            host == "x.com" || host.endsWith(".x.com") || host.contains("twitter.com") -> 3
            host.contains("tiktok.com") -> 4
            host.contains("twitch.tv") -> 5
            else -> null
        }
    }

internal fun MainActivity.sessionSaved(): Boolean {
        val cookies = CookieManager.getInstance()
        cookies.flush()
        val probes = when (downloadPlatform) {
            0 -> listOf("https://youtube.com", "https://m.youtube.com", "https://accounts.google.com", "https://google.com")
            1 -> listOf("https://facebook.com", "https://m.facebook.com")
            2 -> listOf("https://instagram.com", "https://www.instagram.com")
            3 -> listOf("https://x.com", "https://twitter.com")
            4 -> listOf("https://tiktok.com", "https://www.tiktok.com")
            else -> listOf("https://twitch.tv", "https://www.twitch.tv")
        }
        val blob = probes.mapNotNull { cookies.getCookie(it) }.joinToString("; ")
        val markers = when (downloadPlatform) {
            0 -> listOf("SAPISID=", "LOGIN_INFO=", "__Secure-1PSID=")
            1 -> listOf("c_user=")
            2 -> listOf("sessionid=", "ds_user_id=")
            3 -> listOf("auth_token=")
            4 -> listOf("sessionid=")
            else -> listOf("auth-token=")
        }
        return markers.any { blob.contains(it) }
    }

internal fun MainActivity.saveTrim() {
        getSharedPreferences("trim-playlist", MODE_PRIVATE).edit()
            .putInt("trim-type", downloadType)
            .putInt("trim-mode", downloadMode)
            .putInt("trim-format", downloadFormat)
            .putInt("trim-quality", downloadQuality)
            .putInt("trim-audio", downloadAudio)
            .putInt("trim-image-type", downloadImageType)
            .putInt("trim-video-type", downloadVideoType)
            .putInt("trim-audio-type", downloadAudioType)
            .putInt("trim-picture-quality", downloadPictureQuality)
            .putInt("trim-auth", downloadAuth)
            .putBoolean("trim-thumb", downloadThumb)
            .putInt("trim-platform", downloadPlatform)
            .putString("trim-cookie", cookieName)
            .putString("trim-url", draftUrl)
            .putString("trim-name", draftName)
            .putString("trim-start", draftStart)
            .putString("trim-end", draftEnd)
            .putString("trim-volume", draftVolume)
            .apply()
    }

internal fun MainActivity.reportDownload(text: String, fraction: Float) {
        runOnUiThread {
            if (downloadCleared) return@runOnUiThread
            downloadStrip.background = stroked(cardBg(), 12)
            downloadLabel.text = text
            downloadLabel.setTextColor(ink())
            downloadTrack.background = rounded(if (dark) Color.rgb(36, 40, 50) else Color.rgb(210, 214, 220), 3)
            downloadFill.pivotX = 0f
            downloadFill.scaleX = fraction.coerceIn(0f, 1f)
            placeDownload()
        }
    }

internal fun MainActivity.placeDownload() {
        val showBar = updateBusy || (!downloadCleared && history.lastOrNull() == Page.URL && downloadLabel.text.isNotBlank())
        downloadStrip.visibility = if (showBar) View.VISIBLE else View.GONE
    }

internal fun MainActivity.loadDownloadChoices(pageUrl: String) {
        downloadBusy = true
        toast("Loading playlist…")
        val cookie = authCookieHeader(if (pageUrl.contains("youtu")) "www.youtube.com" else (Uri.parse(pageUrl).host ?: ""))
        Thread {
            try {
                val found = PhoneDownload.catalog(pageUrl, cookie)
                runOnUiThread {
                    downloadBusy = false
                    downloadChoices.clear()
                    downloadChoices += found
                    downloadPicked.clear()
                    downloadChoiceUrl = pageUrl
                    refreshUrlRest()
                }
            } catch (error: Exception) {
                runOnUiThread {
                    downloadBusy = false
                    toast(error.message ?: "Couldn't read that playlist")
                }
            }
        }.start()
    }

internal fun MainActivity.clock(value: String): Double {
        val parts = value.trim().split(":")
        if (parts.isEmpty() || parts.size > 3 || parts.any { it.isBlank() }) error("Use seconds, MM:SS or HH:MM:SS")
        return parts.fold(0.0) { total, part -> total * 60 + part.toDouble() }
    }

internal fun MainActivity.beginDownload(pages: List<String>, trimming: Boolean, trimStart: Double, trimEnd: Double, trimName: String) {
        if (needsLegacyWritePermission()) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 45)
            toast("Allow storage access, then start the download again")
            return
        }
        downloadBusy = true
        downloadCleared = false
        val audio = downloadFormat == 1
        val picture = downloadFormat == 2 || downloadFormat == 3
        val imageTypes = listOf("jpg", "png", "webp", "bmp", "tiff")
        val videoTypes = listOf("mp4", "webm", "mkv", "mov")
        val musicTypes = listOf("mp3", "m4a", "ogg", "opus", "flac", "wav", "aac")
        val audioQualities = listOf("best", "320", "256", "192", "128", "96", "64")
        val saveType = if (audio) musicTypes.getOrElse(downloadAudioType) { "mp3" } else if (picture) "" else videoTypes.getOrElse(downloadVideoType) { "mp4" }
        val audioQuality = audioQualities.getOrElse(downloadAudio) { "best" }
        val imageQualities = listOf("best", "1920", "1280", "720", "480")
        val gifQualities = listOf("best", "720", "480", "360", "240")
        val pictureType = if (downloadFormat == 3) "gif" else imageTypes.getOrElse(downloadImageType) { "jpg" }
        val pictureQuality = if (downloadFormat == 3) gifQualities.getOrElse(downloadPictureQuality) { "best" } else imageQualities.getOrElse(downloadPictureQuality) { "best" }
        val cap = watchHeight()
        val heights = intArrayOf(cap, minOf(1080, cap), minOf(720, cap), minOf(480, cap), minOf(360, cap))
        val maxHeight = if (picture) cap else heights.getOrElse(downloadQuality) { cap }
        val pictureStart = if (picture && trimming) trimStart else null
        val pictureEnd = if (picture && trimming) trimEnd else null
        val firstPage = pages.firstOrNull().orEmpty()
        platformForUrl(firstPage)?.let { platform ->
            downloadPlatform = platform
            downloadAuth = 1
            saveTrim()
        }
        val cookieHost = if (firstPage.contains("youtu")) "www.youtube.com" else (Uri.parse(firstPage).host ?: "youtube.com")
        val cookie = authCookieHeader(cookieHost)
        val cookiesFile = authCookiesFile(firstPage)
        reportDownload("Starting · 0%", 0f)
        Thread {
            try {
                reportDownload("Updating downloader…", 0.01f)
                PhoneDownload.refreshEngine(applicationContext)
                val items = pages.flatMap { PhoneDownload.items(it, audio, maxHeight, cookie, cookiesFile) }
                val folder = stagingDownloadDir()
                val saved = mutableListOf<Pair<Track, String>>()
                items.forEachIndexed { index, item ->
                    val place = if (items.size > 1) "${index + 1}/${items.size} · " else ""
                    var file = PhoneDownload.save(folder, item, cookie) { fraction ->
                        if (fraction < 0f) reportDownload("Downloading ${item.title} · $place", 0.08f)
                        else reportDownload("Downloading ${item.title} · $place${(fraction * 100).toInt()}%", fraction)
                    }
                    if (picture) {
                        reportDownload("Saving ${if (downloadFormat == 3) "GIF" else pictureType.uppercase()} ${item.title} · $place", 0.98f)
                        file = PhoneDownload.exportPicture(applicationContext, file, pictureType, pictureQuality, pictureStart, pictureEnd)
                    } else if (trimming) {
                        reportDownload("Trimming ${item.title} · $place", 0.98f)
                        file = PhoneDownload.cut(file, trimStart, trimEnd, trimName.ifBlank { item.title.substringBefore(" · ") })
                    }
                    if (!picture && saveType.isNotBlank() && file.extension.lowercase() != saveType) {
                        reportDownload("Saving ${saveType.uppercase()} ${item.title} · $place", 0.985f)
                        file = PhoneDownload.exportMedia(applicationContext, file, saveType, audioQuality)
                    }
                    reportDownload("Saving ${item.title} · $place", 0.99f)
                    val chosenName = if (items.size == 1) trimName.trim() else ""
                    val title = chosenName.ifBlank { item.title.substringBefore(" · ") }.ifBlank { file.nameWithoutExtension }
                    if (chosenName.isNotBlank()) {
                        val renamed = PhoneDownload.namedCopy(file, title)
                        if (renamed.absolutePath != file.absolutePath) file = renamed
                    }
                    val savedThumb = if (downloadThumb) saveDownloadThumb(title, item.thumbUrl) else ""
                    val (uri, path) = publishToTrimPlaylist(file)
                    val local = Track(
                        title = title,
                        uri = uri.toString(),
                        kind = "file",
                        video = !picture && (item.video || Library.looksLikeVideo(file.name)),
                        artist = item.artist,
                        durationMs = item.durationMs,
                        thumb = if (downloadThumb) savedThumb.ifBlank { item.thumbUrl } else "",
                    )
                    saved += local to path
                    reportDownload("Saved $path", 1f)
                }
                val summary = if (saved.size == 1) {
                    "Saved ${saved[0].second}"
                } else {
                    "Saved ${saved.size} files in Download/TrimPlaylist/"
                }
                reportDownload("$summary · 100%", 1f)
                runOnUiThread { offerDownloadedTracks(saved) }
            } catch (error: Exception) {
                val message = error.message ?: "Download failed"
                val platform = platformForUrl(firstPage)
                runOnUiThread {
                    if (platform != null && !sessionSaved()) {
                        downloadPlatform = platform
                        downloadAuth = 1
                        saveTrim()
                        open(Page.SIGNIN)
                        reportDownload("Sign in, then start the download again", 0f)
                    } else {
                        reportDownload(message, 0f)
                    }
                }
            } finally {
                downloadBusy = false
            }
        }.start()
    }

internal fun MainActivity.thumbCheck(): View {
        val mark = label(if (downloadThumb) "✓" else "○", 18f, if (downloadThumb) BRAND else soft(), true).apply {
            setPadding(0, 0, px(10), 0)
        }
        val hint = muted(if (downloadThumb) "The cover image is saved with the file." else "Off. The cover image is not downloaded.")
        val box = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(10), 0, px(4))
            contentDescription = "Save thumbnail"
            setOnClickListener {
                downloadThumb = !downloadThumb
                saveTrim()
                mark.text = if (downloadThumb) "✓" else "○"
                mark.setTextColor(if (downloadThumb) BRAND else soft())
                hint.text = if (downloadThumb) "The cover image is saved with the file." else "Off. The cover image is not downloaded."
            }
        }
        box.addView(mark)
        val text = column(0, 0, 0, 0)
        text.addView(label("Save thumbnail", 15f, ink(), false))
        text.addView(hint)
        box.addView(text, LinearLayout.LayoutParams(0, WRAP, 1f))
        return box
    }

internal fun MainActivity.saveDownloadThumb(title: String, thumbUrl: String): String {
        if (thumbUrl.isBlank()) return ""
        return try {
            val staged = PhoneDownload.saveThumb(stagingDownloadDir(), title, thumbUrl)
            if (!staged.startsWith("file:")) return staged
            val thumbFile = File(Uri.parse(staged).path ?: return staged)
            if (!thumbFile.exists()) return staged
            publishToTrimPlaylist(thumbFile).first.toString()
        } catch (_: Exception) {
            thumbUrl
        }
    }

internal fun MainActivity.offerDownloadedTracks(saved: List<Pair<Track, String>>) {
        if (saved.isEmpty()) return
        val labels = saved.map { it.second }.toTypedArray()
        val checked = BooleanArray(saved.size) { true }
        appMultiChoice(
            title = "Add saved files to playlist?",
            labels = labels,
            checked = checked,
            confirmLabel = "Add",
            cancelLabel = "Later",
        ) { picked ->
            saved.forEachIndexed { index, (local, _) ->
                if (!picked[index]) return@forEachIndexed
                // Replace matching Online rows so Play uses storage, not the stream.
                replaceOnlineWithLocal(local)
                // Skip heavy meta while this file is playing — retriever stops MediaPlayer.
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
            toast("Added from Download/TrimPlaylist/")
            refreshAfterPlaylistChange()
        }
    }

internal fun MainActivity.authCookieHeader(host: String): String? {
        if (downloadAuth == 2) return null
        if (downloadAuth == 1) return CookieManager.getInstance().getCookie("https://$host")?.takeIf { it.isNotBlank() }
        if (cookieName.isBlank()) return null
        val file = File(cookiesDir(), cookieName)
        if (!file.exists()) return null
        val pairs = file.readLines().mapNotNull { line ->
            if (line.isBlank() || line.startsWith("#")) return@mapNotNull null
            val parts = line.split('\t')
            if (parts.size < 7) return@mapNotNull null
            val domain = parts[0].removePrefix(".").lowercase()
            val target = host.lowercase()
            if (target != domain && !target.endsWith(".$domain") && !domain.endsWith(target)) return@mapNotNull null
            "${parts[5]}=${parts[6]}"
        }
        return pairs.joinToString("; ").ifBlank { null }
    }

/** Netscape cookies.txt for yt-dlp, or a temp file built from the in-app sign-in. */
internal fun MainActivity.authCookiesFile(pageUrl: String): File? {
        if (downloadAuth == 2) return null
        if (downloadAuth == 0) {
            if (cookieName.isBlank()) return null
            return File(cookiesDir(), cookieName).takeIf { it.exists() && it.length() > 0 }
        }
        val host = Uri.parse(pageUrl).host ?: return null
        val domains = linkedSetOf(
            host,
            host.removePrefix("www.").removePrefix("m.").removePrefix("mobile."),
            "facebook.com",
            "instagram.com",
            "youtube.com",
            "tiktok.com",
            "x.com",
            "twitter.com",
            "twitch.tv",
        )
        val manager = CookieManager.getInstance()
        val lines = ArrayList<String>()
        lines += "# Netscape HTTP Cookie File"
        domains.forEach { domain ->
            val raw = manager.getCookie("https://$domain") ?: manager.getCookie("https://www.$domain") ?: return@forEach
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
        val temp = File(cacheDir, "ytdlp-cookies.txt")
        temp.writeText(lines.joinToString("\n") + "\n")
        return temp
    }

