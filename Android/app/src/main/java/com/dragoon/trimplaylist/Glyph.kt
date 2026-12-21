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
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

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
        paint.color = if (disc) markColor else if (lit) Color.rgb(50, 118, 255) else markColor
        val s = minOf(w, h) * if (disc) 0.26f else 0.32f
        when (kind) {
            "pause" -> {
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(cx - s * 0.72f, cy - s, cx - s * 0.18f, cy + s, 3f, 3f, paint)
                canvas.drawRoundRect(cx + s * 0.18f, cy - s, cx + s * 0.72f, cy + s, 3f, 3f, paint)
            }
            "prev", "next" -> drawSkip(canvas, cx, cy, s, kind == "next")
            "shuffle" -> drawShuffle(canvas, cx, cy, s)
            "repeat", "repeat1" -> drawRepeat(canvas, cx, cy, s, kind == "repeat1")
            else -> {
                paint.style = Paint.Style.FILL
                val path = Path()
                path.moveTo(cx - s * 0.45f, cy - s)
                path.lineTo(cx + s * 0.9f, cy)
                path.lineTo(cx - s * 0.45f, cy + s)
                path.close()
                canvas.drawPath(path, paint)
            }
        }
    }

    private fun drawSkip(canvas: Canvas, cx: Float, cy: Float, s: Float, forward: Boolean) {
        paint.style = Paint.Style.FILL
        val dir = if (forward) 1f else -1f
        val path = Path()
        path.moveTo(cx - dir * s * 0.05f, cy - s)
        path.lineTo(cx + dir * s, cy)
        path.lineTo(cx - dir * s * 0.05f, cy + s)
        path.close()
        canvas.drawPath(path, paint)
        canvas.drawRoundRect(cx - dir * s * 1.05f, cy - s, cx - dir * s * 0.62f, cy + s, 2f, 2f, paint)
    }

    private fun drawShuffle(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = s * 0.22f
        val top = Path()
        top.moveTo(cx - s, cy - s * 0.45f)
        top.cubicTo(cx - s * 0.1f, cy - s * 0.45f, cx + s * 0.1f, cy + s * 0.45f, cx + s * 0.72f, cy + s * 0.45f)
        canvas.drawPath(top, paint)
        val bottom = Path()
        bottom.moveTo(cx - s, cy + s * 0.45f)
        bottom.cubicTo(cx - s * 0.1f, cy + s * 0.45f, cx + s * 0.1f, cy - s * 0.45f, cx + s * 0.72f, cy - s * 0.45f)
        canvas.drawPath(bottom, paint)
        paint.style = Paint.Style.FILL
        arrowHead(canvas, cx + s * 0.72f, cy - s * 0.45f, s * 0.45f, -0.4f)
        arrowHead(canvas, cx + s * 0.72f, cy + s * 0.45f, s * 0.45f, 0.4f)
    }

    private fun drawRepeat(canvas: Canvas, cx: Float, cy: Float, s: Float, one: Boolean) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = s * 0.2f
        canvas.drawArc(cx - s, cy - s * 0.85f, cx + s * 0.75f, cy + s * 0.85f, 30f, 290f, false, paint)
        paint.style = Paint.Style.FILL
        arrowHead(canvas, cx + s * 0.15f, cy - s * 0.85f, s * 0.42f, -1.2f)
        if (one) {
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = s * 0.85f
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

/** Small stroke icons for the download form and playlist chrome. */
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
        paint.strokeWidth = w * 0.08f
        paint.style = Paint.Style.STROKE
        when (kind) {
            "video" -> {
                canvas.drawRoundRect(w * 0.12f, h * 0.22f, w * 0.88f, h * 0.78f, w * 0.12f, w * 0.12f, paint)
                paint.style = Paint.Style.FILL
                val play = Path()
                play.moveTo(w * 0.40f, h * 0.36f)
                play.lineTo(w * 0.66f, h * 0.50f)
                play.lineTo(w * 0.40f, h * 0.64f)
                play.close()
                canvas.drawPath(play, paint)
            }
            "music" -> {
                canvas.drawCircle(w * 0.34f, h * 0.70f, w * 0.14f, paint)
                canvas.drawLine(w * 0.48f, h * 0.70f, w * 0.48f, h * 0.24f, paint)
                canvas.drawLine(w * 0.48f, h * 0.24f, w * 0.74f, h * 0.34f, paint)
            }
            "image" -> {
                canvas.drawRoundRect(w * 0.14f, h * 0.20f, w * 0.86f, h * 0.80f, w * 0.08f, w * 0.08f, paint)
                canvas.drawCircle(w * 0.36f, h * 0.40f, w * 0.07f, paint)
                val hill = Path()
                hill.moveTo(w * 0.22f, h * 0.68f)
                hill.lineTo(w * 0.42f, h * 0.48f)
                hill.lineTo(w * 0.56f, h * 0.60f)
                hill.lineTo(w * 0.68f, h * 0.50f)
                hill.lineTo(w * 0.80f, h * 0.68f)
                canvas.drawPath(hill, paint)
            }
            "gif" -> {
                canvas.drawRoundRect(w * 0.12f, h * 0.22f, w * 0.88f, h * 0.78f, w * 0.10f, w * 0.10f, paint)
                paint.style = Paint.Style.FILL
                paint.textAlign = Paint.Align.CENTER
                paint.textSize = h * 0.28f
                canvas.drawText("GIF", w / 2f, h * 0.60f, paint)
            }
            "link" -> {
                canvas.drawRoundRect(w * 0.16f, h * 0.38f, w * 0.58f, h * 0.74f, w * 0.14f, w * 0.14f, paint)
                canvas.drawRoundRect(w * 0.42f, h * 0.26f, w * 0.84f, h * 0.62f, w * 0.14f, w * 0.14f, paint)
            }
            "folder" -> {
                val folder = Path()
                folder.moveTo(w * 0.14f, h * 0.34f)
                folder.lineTo(w * 0.38f, h * 0.34f)
                folder.lineTo(w * 0.46f, h * 0.44f)
                folder.lineTo(w * 0.86f, h * 0.44f)
                folder.lineTo(w * 0.86f, h * 0.78f)
                folder.lineTo(w * 0.14f, h * 0.78f)
                folder.close()
                canvas.drawPath(folder, paint)
            }
            "download" -> {
                canvas.drawLine(w * 0.50f, h * 0.18f, w * 0.50f, h * 0.62f, paint)
                canvas.drawLine(w * 0.32f, h * 0.46f, w * 0.50f, h * 0.64f, paint)
                canvas.drawLine(w * 0.68f, h * 0.46f, w * 0.50f, h * 0.64f, paint)
                canvas.drawLine(w * 0.22f, h * 0.78f, w * 0.78f, h * 0.78f, paint)
            }
            "close" -> {
                canvas.drawLine(w * 0.28f, h * 0.28f, w * 0.72f, h * 0.72f, paint)
                canvas.drawLine(w * 0.72f, h * 0.28f, w * 0.28f, h * 0.72f, paint)
            }
            else -> {
                canvas.drawLine(w * 0.62f, h * 0.22f, w * 0.32f, h * 0.50f, paint)
                canvas.drawLine(w * 0.32f, h * 0.50f, w * 0.62f, h * 0.78f, paint)
            }
        }
    }
}

