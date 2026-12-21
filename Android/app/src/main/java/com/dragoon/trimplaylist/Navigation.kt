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


internal fun MainActivity.titleBar(title: String): View {
        return label(title, 22f, ink(), true).apply {
            setPadding(0, px(4), 0, px(8))
            contentDescription = title
        }
    }

internal fun MainActivity.pageHead(title: String, menu: () -> Unit): View {
        val bar = row().apply { gravity = Gravity.CENTER_VERTICAL }
        bar.addView(titleBar(title), LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(ghost("⋮", menu).apply { contentDescription = "Menu" })
        return bar
    }

internal fun MainActivity.buildNav() {
        bottomNav = row().apply {
            gravity = Gravity.CENTER
            setPadding(px(4), px(6), px(4), px(6))
        }
        bottomNav.addView(navTab("Playlists", Page.LIST, "list"), LinearLayout.LayoutParams(0, px(60), 1f))
        bottomNav.addView(navTab("Trim URL", Page.URL, "link"), LinearLayout.LayoutParams(0, px(60), 1f))
        bottomNav.addView(navTab("Settings", Page.SETTINGS, "gear"), LinearLayout.LayoutParams(0, px(60), 1f))
        paintNav()
    }

internal fun MainActivity.navTab(name: String, page: Page, kind: String) = column(0, px(4), 0, px(2)).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        tag = page
        contentDescription = name
        minimumHeight = px(56)
        addView(NavIcon(this@navTab, kind, soft()).apply {
            layoutParams = LinearLayout.LayoutParams(px(22), px(22))
        })
        addView(label(name, 11.5f, soft(), false).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(3), 0, 0)
        })
        setOnClickListener {
            if (history.lastOrNull() == page && history.size == 1) return@setOnClickListener
            if (page == Page.URL) urlScrollY = 0
            history.clear()
            history.add(page)
            motion = 0
            show()
        }
    }

internal fun MainActivity.paintNav() {
        val navTop = GradientDrawable().apply {
            setColor(pageBg())
        }
        val layers = android.graphics.drawable.LayerDrawable(arrayOf(
            GradientDrawable().apply { setColor(dividerColor()) },
            navTop,
        ))
        layers.setLayerInset(1, 0, px(1), 0, 0)
        bottomNav.background = layers
        val section = when (history.lastOrNull()) {
            Page.URL, Page.EDITOR, Page.SIGNIN -> Page.URL
            Page.SETTINGS, Page.ABOUT -> Page.SETTINGS
            else -> Page.LIST
        }
        for (i in 0 until bottomNav.childCount) {
            val child = bottomNav.getChildAt(i) as? LinearLayout ?: continue
            val on = child.tag == section
            val color = if (on) BRAND else soft()
            (child.getChildAt(0) as? NavIcon)?.tint(color)
            (child.getChildAt(1) as? TextView)?.apply {
                setTextColor(color)
                setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
            }
        }
    }

internal fun MainActivity.placeNav() {
        val page = history.lastOrNull()
        val hide = page == Page.PLAYER || page == Page.QUEUE || page == Page.SIGNIN || page == Page.EDITOR || fullscreen
        bottomNav.visibility = if (hide) View.GONE else View.VISIBLE
        paintNav()
    }

internal fun MainActivity.applyBars() {
        window.statusBarColor = pageBg()
        window.navigationBarColor = pageBg()
        if (Build.VERSION.SDK_INT >= 30) {
            val appearance = if (dark) 0 else android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(
                appearance,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            )
        }
    }

internal fun MainActivity.drop(parent: LinearLayout, captionText: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        parent.addView(caption(captionText))
        val box = choiceBox(options, selected) { onPick(it) }
        parent.addView(box)
        parent.addView(spaceH(8))
    }

internal fun MainActivity.popup(anchor: View, options: List<String>, onPick: (String) -> Unit) {
        if (options.isEmpty()) return
        anchor.post {
            val list = column(px(6), px(6), px(6), px(6))
            options.forEach { option ->
                list.addView(TextView(this).apply {
                    text = option
                    setTextColor(ink())
                    textSize = 15f
                    setPadding(px(12), px(12), px(12), px(12))
                    minHeight = px(48)
                    gravity = Gravity.CENTER_VERTICAL
                })
            }
            val scroll = ScrollView(this).apply {
                addView(list)
                isVerticalScrollBarEnabled = true
            }
            val width = maxOf(anchor.width, px(220))
            val height = minOf(px(options.size * 50 + 16), px(340))
            val popup = PopupWindow(scroll, width, height, true)
            popup.setBackgroundDrawable(stroked(dialogBg(), 12))
            popup.isOutsideTouchable = true
            popup.isFocusable = true
            popup.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            popup.softInputMode = android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            options.forEachIndexed { index, _ ->
                (list.getChildAt(index) as TextView).setOnClickListener {
                    popup.dismiss()
                    onPick(options[index])
                }
            }
            popup.showAsDropDown(anchor)
        }
    }

internal class NavIcon(context: android.content.Context, private val kind: String, color: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun tint(color: Int) {
        paint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val minSide = minOf(w, h)
        if (minSide <= 0f) return
        paint.strokeWidth = (minSide * 0.075f).coerceAtLeast(1.6f)
        paint.style = Paint.Style.STROKE
        when (kind) {
            "link" -> {
                canvas.save()
                canvas.rotate(-45f, w / 2f, h / 2f)
                canvas.drawRoundRect(w * 0.14f, h * 0.38f, w * 0.54f, h * 0.62f, h * 0.12f, h * 0.12f, paint)
                canvas.drawRoundRect(w * 0.46f, h * 0.38f, w * 0.86f, h * 0.62f, h * 0.12f, h * 0.12f, paint)
                canvas.restore()
            }
            "gear" -> {
                // Crisp 8-tooth geometric gear icon
                val cx = w / 2f
                val cy = h / 2f
                val rInner = minSide * 0.14f
                val rRing = minSide * 0.28f
                val rTooth = minSide * 0.39f
                canvas.drawCircle(cx, cy, rInner, paint)
                canvas.drawCircle(cx, cy, rRing, paint)
                for (i in 0 until 8) {
                    val angle = Math.toRadians(i * 45.0)
                    val cos = Math.cos(angle).toFloat()
                    val sin = Math.sin(angle).toFloat()
                    canvas.drawLine(
                        cx + cos * rRing,
                        cy + sin * rRing,
                        cx + cos * rTooth,
                        cy + sin * rTooth,
                        paint,
                    )
                }
            }
            else -> {
                // Bulleted playlist lines (matching Sharp OLED Polish)
                val ys = floatArrayOf(h * 0.27f, h * 0.50f, h * 0.73f)
                for (y in ys) {
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(w * 0.20f, y, minSide * 0.055f, paint)
                    paint.style = Paint.Style.STROKE
                    canvas.drawLine(w * 0.36f, y, w * 0.84f, y, paint)
                }
            }
        }
    }
}
