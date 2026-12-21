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


internal class Glyph(context: android.content.Context) : View(context) {
    var kind = "play"
    var lit = false
    var disc = false
    var discColor = Color.WHITE
    var markColor = Color.WHITE

    fun describe() {
        contentDescription = when (kind) {
            "pause" -> "Pause"
            "prev" -> "Previous"
            "next" -> "Next"
            "shuffle" -> "Shuffle"
            "repeat" -> "Repeat"
            "repeat1" -> "Repeat one"
            else -> "Play"
        }
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        if (disc) {
            paint.style = Paint.Style.FILL
            paint.color = discColor
            canvas.drawCircle(cx, cy, minOf(w, h) / 2f, paint)
        }
        paint.color = if (disc) markColor else if (lit) BRAND else markColor
        val s = minOf(w, h) * if (disc) 0.25f else 0.31f
        when (kind) {
            "pause" -> {
                paint.style = Paint.Style.FILL
                val r = (s * 0.14f).coerceAtLeast(1.5f)
                canvas.drawRoundRect(cx - s * 0.68f, cy - s * 0.92f, cx - s * 0.18f, cy + s * 0.92f, r, r, paint)
                canvas.drawRoundRect(cx + s * 0.18f, cy - s * 0.92f, cx + s * 0.68f, cy + s * 0.92f, r, r, paint)
            }
            "prev", "next" -> drawSkip(canvas, cx, cy, s, kind == "next")
            "shuffle" -> drawShuffle(canvas, cx, cy, s)
            "repeat", "repeat1" -> drawRepeat(canvas, cx, cy, s, kind == "repeat1")
            else -> {
                // Optically centered play triangle (shifted slightly right of geometric center)
                paint.style = Paint.Style.FILL
                val path = Path()
                path.moveTo(cx - s * 0.50f, cy - s * 0.92f)
                path.lineTo(cx + s * 0.92f, cy)
                path.lineTo(cx - s * 0.50f, cy + s * 0.92f)
                path.close()
                canvas.drawPath(path, paint)
            }
        }
    }

    private fun drawSkip(canvas: Canvas, cx: Float, cy: Float, s: Float, forward: Boolean) {
        paint.style = Paint.Style.FILL
        val dir = if (forward) 1f else -1f
        val path = Path()
        path.moveTo(cx - dir * s * 0.10f, cy - s * 0.88f)
        path.lineTo(cx + dir * s * 0.92f, cy)
        path.lineTo(cx - dir * s * 0.10f, cy + s * 0.88f)
        path.close()
        canvas.drawPath(path, paint)
        val r = (s * 0.12f).coerceAtLeast(1.5f)
        canvas.drawRoundRect(cx - dir * s * 0.96f, cy - s * 0.88f, cx - dir * s * 0.58f, cy + s * 0.88f, r, r, paint)
    }

    private fun drawShuffle(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (s * 0.22f).coerceAtLeast(2f)
        val top = Path()
        top.moveTo(cx - s * 0.92f, cy - s * 0.48f)
        top.cubicTo(cx - s * 0.12f, cy - s * 0.48f, cx + s * 0.08f, cy + s * 0.48f, cx + s * 0.72f, cy + s * 0.48f)
        canvas.drawPath(top, paint)
        val bottom = Path()
        bottom.moveTo(cx - s * 0.92f, cy + s * 0.48f)
        bottom.cubicTo(cx - s * 0.12f, cy + s * 0.48f, cx + s * 0.08f, cy - s * 0.48f, cx + s * 0.72f, cy - s * 0.48f)
        canvas.drawPath(bottom, paint)
        // Crisp open chevron arrowheads matching stroke weight
        val ah = s * 0.30f
        canvas.drawLine(cx + s * 0.72f - ah, cy - s * 0.48f - ah * 0.85f, cx + s * 0.88f, cy - s * 0.48f, paint)
        canvas.drawLine(cx + s * 0.72f - ah, cy - s * 0.48f + ah * 0.85f, cx + s * 0.88f, cy - s * 0.48f, paint)
        canvas.drawLine(cx + s * 0.72f - ah, cy + s * 0.48f - ah * 0.85f, cx + s * 0.88f, cy + s * 0.48f, paint)
        canvas.drawLine(cx + s * 0.72f - ah, cy + s * 0.48f + ah * 0.85f, cx + s * 0.88f, cy + s * 0.48f, paint)
    }

    private fun drawRepeat(canvas: Canvas, cx: Float, cy: Float, s: Float, one: Boolean) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (s * 0.20f).coerceAtLeast(2f)
        canvas.drawArc(cx - s * 0.92f, cy - s * 0.82f, cx + s * 0.78f, cy + s * 0.82f, 30f, 290f, false, paint)
        paint.style = Paint.Style.FILL
        arrowHead(canvas, cx + s * 0.18f, cy - s * 0.82f, s * 0.38f, -1.2f)
        if (one) {
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = s * 0.82f
            canvas.drawText("1", cx - s * 0.05f, cy + s * 0.28f, paint)
        }
    }

    private fun arrowHead(canvas: Canvas, x: Float, y: Float, size: Float, tilt: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(tilt * 57f)
        val path = Path()
        path.moveTo(size, 0f)
        path.lineTo(-size * 0.6f, -size * 0.55f)
        path.lineTo(-size * 0.6f, size * 0.55f)
        path.close()
        canvas.drawPath(path, paint)
        canvas.restore()
    }
}

/** Crisp geometric stroke icons (uniform ~1.6dp on 24dp grid, rounded caps, optically balanced). */
internal class Mark(context: android.content.Context, private val kind: String, color: Int) : View(context) {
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
        val sw = (minSide * 0.075f).coerceAtLeast(1.6f)
        paint.strokeWidth = sw
        paint.style = Paint.Style.STROKE
        when (kind) {
            "video" -> {
                canvas.drawRoundRect(w * 0.12f, h * 0.20f, w * 0.88f, h * 0.80f, w * 0.14f, w * 0.14f, paint)
                paint.style = Paint.Style.FILL
                val play = Path()
                play.moveTo(w * 0.42f, h * 0.36f)
                play.lineTo(w * 0.66f, h * 0.50f)
                play.lineTo(w * 0.42f, h * 0.64f)
                play.close()
                canvas.drawPath(play, paint)
            }
            "music" -> {
                canvas.drawCircle(w * 0.34f, h * 0.72f, w * 0.13f, paint)
                canvas.drawLine(w * 0.47f, h * 0.72f, w * 0.47f, h * 0.22f, paint)
                val flag = Path()
                flag.moveTo(w * 0.47f, h * 0.22f)
                flag.lineTo(w * 0.76f, h * 0.31f)
                flag.lineTo(w * 0.76f, h * 0.44f)
                canvas.drawPath(flag, paint)
            }
            "image" -> {
                canvas.drawRoundRect(w * 0.14f, h * 0.18f, w * 0.86f, h * 0.82f, w * 0.12f, w * 0.12f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(w * 0.35f, h * 0.38f, w * 0.065f, paint)
                paint.style = Paint.Style.STROKE
                val hill = Path()
                hill.moveTo(w * 0.20f, h * 0.72f)
                hill.lineTo(w * 0.42f, h * 0.50f)
                hill.lineTo(w * 0.56f, h * 0.63f)
                hill.lineTo(w * 0.69f, h * 0.51f)
                hill.lineTo(w * 0.82f, h * 0.72f)
                canvas.drawPath(hill, paint)
            }
            "gif" -> {
                canvas.drawRoundRect(w * 0.10f, h * 0.22f, w * 0.90f, h * 0.78f, w * 0.12f, w * 0.12f, paint)
                paint.style = Paint.Style.FILL
                paint.textAlign = Paint.Align.CENTER
                paint.textSize = h * 0.27f
                paint.typeface = Typeface.DEFAULT_BOLD
                canvas.drawText("GIF", w / 2f, h * 0.60f, paint)
            }
            "link" -> {
                canvas.save()
                canvas.rotate(-45f, w / 2f, h / 2f)
                canvas.drawRoundRect(w * 0.14f, h * 0.38f, w * 0.54f, h * 0.62f, h * 0.12f, h * 0.12f, paint)
                canvas.drawRoundRect(w * 0.46f, h * 0.38f, w * 0.86f, h * 0.62f, h * 0.12f, h * 0.12f, paint)
                canvas.restore()
            }
            "folder" -> {
                val folder = Path()
                folder.moveTo(w * 0.14f, h * 0.28f)
                folder.lineTo(w * 0.40f, h * 0.28f)
                folder.lineTo(w * 0.48f, h * 0.38f)
                folder.lineTo(w * 0.86f, h * 0.38f)
                folder.lineTo(w * 0.86f, h * 0.78f)
                folder.lineTo(w * 0.14f, h * 0.78f)
                folder.close()
                canvas.drawPath(folder, paint)
            }
            "download" -> {
                canvas.drawLine(w * 0.50f, h * 0.16f, w * 0.50f, h * 0.62f, paint)
                canvas.drawLine(w * 0.31f, h * 0.45f, w * 0.50f, h * 0.64f, paint)
                canvas.drawLine(w * 0.69f, h * 0.45f, w * 0.50f, h * 0.64f, paint)
                val tray = Path()
                tray.moveTo(w * 0.20f, h * 0.68f)
                tray.lineTo(w * 0.20f, h * 0.80f)
                tray.lineTo(w * 0.80f, h * 0.80f)
                tray.lineTo(w * 0.80f, h * 0.68f)
                canvas.drawPath(tray, paint)
            }
            "close" -> {
                canvas.drawLine(w * 0.26f, h * 0.26f, w * 0.74f, h * 0.74f, paint)
                canvas.drawLine(w * 0.74f, h * 0.26f, w * 0.26f, h * 0.74f, paint)
            }
            "plus" -> {
                paint.strokeWidth = (minSide * 0.095f).coerceAtLeast(2f)
                canvas.drawLine(w * 0.50f, h * 0.22f, w * 0.50f, h * 0.78f, paint)
                canvas.drawLine(w * 0.22f, h * 0.50f, w * 0.78f, h * 0.50f, paint)
            }
            "chevron" -> {
                canvas.drawLine(w * 0.24f, h * 0.38f, w * 0.50f, h * 0.64f, paint)
                canvas.drawLine(w * 0.50f, h * 0.64f, w * 0.76f, h * 0.38f, paint)
            }
            "eq" -> {
                paint.strokeWidth = (minSide * 0.11f).coerceAtLeast(2f)
                canvas.drawLine(w * 0.20f, h * 0.68f, w * 0.20f, h * 0.44f, paint)
                canvas.drawLine(w * 0.40f, h * 0.68f, w * 0.40f, h * 0.24f, paint)
                canvas.drawLine(w * 0.60f, h * 0.68f, w * 0.60f, h * 0.36f, paint)
                canvas.drawLine(w * 0.80f, h * 0.68f, w * 0.80f, h * 0.50f, paint)
            }
            "back" -> {
                canvas.drawLine(w * 0.78f, h * 0.50f, w * 0.24f, h * 0.50f, paint)
                canvas.drawLine(w * 0.48f, h * 0.26f, w * 0.24f, h * 0.50f, paint)
                canvas.drawLine(w * 0.48f, h * 0.74f, w * 0.24f, h * 0.50f, paint)
            }
            else -> {
                canvas.drawLine(w * 0.62f, h * 0.22f, w * 0.32f, h * 0.50f, paint)
                canvas.drawLine(w * 0.32f, h * 0.50f, w * 0.62f, h * 0.78f, paint)
            }
        }
    }
}
