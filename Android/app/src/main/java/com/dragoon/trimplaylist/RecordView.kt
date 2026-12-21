package com.dragoon.trimplaylist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View

/** High-craft glossy black vinyl/CD default artwork inside a rounded-square dark tile. */
internal fun drawDefaultDisc(canvas: Canvas, w: Float, h: Float) {
    if (w <= 0f || h <= 0f) return
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = w / 2f
    val cy = h / 2f
    val minSide = minOf(w, h)
    val radius = minSide / 2f
    val corner = minSide * 0.14f
    val rect = RectF(0f, 0f, w, h)

    // Rounded-square OLED dark container tile
    paint.style = Paint.Style.FILL
    paint.shader = LinearGradient(
        0f, 0f, 0f, h,
        Color.rgb(24, 27, 33),
        Color.rgb(16, 18, 22),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRoundRect(rect, corner, corner, paint)
    paint.shader = null

    // Subtle rim shadow under the disc
    val disc = radius * 0.86f
    paint.color = Color.argb(120, 0, 0, 0)
    canvas.drawCircle(cx, cy + minSide * 0.015f, disc * 1.02f, paint)

    // Deep glossy black vinyl/CD body with realistic diagonal specular sheen
    paint.shader = SweepGradient(
        cx,
        cy,
        intArrayOf(
            Color.rgb(12, 13, 16),
            Color.rgb(22, 24, 29),
            Color.rgb(78, 84, 96),
            Color.rgb(112, 120, 134),
            Color.rgb(42, 46, 54),
            Color.rgb(10, 11, 14),
            Color.rgb(18, 20, 24),
            Color.rgb(72, 78, 90),
            Color.rgb(104, 112, 126),
            Color.rgb(34, 38, 44),
            Color.rgb(12, 13, 16),
        ),
        floatArrayOf(0f, 0.08f, 0.16f, 0.21f, 0.28f, 0.44f, 0.56f, 0.65f, 0.71f, 0.80f, 1f),
    )
    canvas.drawCircle(cx, cy, disc, paint)

    // Subtle radial depth vignette so the center & outer edge feel recessed and three-dimensional
    paint.shader = RadialGradient(
        cx, cy, disc,
        intArrayOf(
            Color.argb(30, 0, 0, 0),
            Color.argb(0, 0, 0, 0),
            Color.argb(95, 0, 0, 0),
        ),
        floatArrayOf(0.32f, 0.76f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawCircle(cx, cy, disc, paint)
    paint.shader = null

    // Crisp concentric micro-grooves
    paint.style = Paint.Style.STROKE
    val grooveStep = (disc * 0.068f).coerceAtLeast(1.8f)
    paint.strokeWidth = (minSide * 0.006f).coerceAtLeast(0.75f)
    var g = disc * 0.44f
    var idx = 0
    while (g < disc * 0.94f) {
        paint.color = if (idx % 2 == 0) Color.argb(46, 225, 232, 245) else Color.argb(55, 0, 0, 0)
        canvas.drawCircle(cx, cy, g, paint)
        g += grooveStep
        idx++
    }

    // Fine outer disc rim highlight
    paint.strokeWidth = (minSide * 0.009f).coerceAtLeast(1f)
    paint.color = Color.argb(65, 210, 220, 238)
    canvas.drawCircle(cx, cy, disc - paint.strokeWidth * 0.5f, paint)

    // Clean metallic light-silver center label
    val label = radius * 0.29f
    paint.style = Paint.Style.FILL
    paint.shader = LinearGradient(
        cx - label, cy - label, cx + label, cy + label,
        Color.rgb(228, 232, 238),
        Color.rgb(168, 174, 184),
        Shader.TileMode.CLAMP,
    )
    canvas.drawCircle(cx, cy, label, paint)
    paint.shader = null

    // Crisp dark ring around the center label
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = (minSide * 0.012f).coerceAtLeast(1f)
    paint.color = Color.argb(110, 12, 14, 18)
    canvas.drawCircle(cx, cy, label, paint)

    // Spindle collar and center hole
    paint.style = Paint.Style.FILL
    paint.color = Color.rgb(44, 48, 56)
    canvas.drawCircle(cx, cy, radius * 0.082f, paint)
    paint.color = Color.rgb(10, 11, 14)
    canvas.drawCircle(cx, cy, radius * 0.044f, paint)

    // Subtle hairline tile border
    paint.style = Paint.Style.STROKE
    val stroke = (minSide * 0.012f).coerceIn(1f, 2f)
    paint.strokeWidth = stroke
    paint.color = Color.rgb(38, 42, 51)
    canvas.drawRoundRect(
        RectF(stroke / 2f, stroke / 2f, w - stroke / 2f, h - stroke / 2f),
        corner, corner, paint,
    )
}

internal class RecordView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.rgb(38, 42, 51)
    }
    var art: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val bitmap = art
        if (bitmap != null && !bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) {
            // Full rounded-square CENTER_CROP thumbnail when real artwork exists
            val minSide = minOf(w, h)
            val corner = minSide * 0.14f
            val clip = Path().apply { addRoundRect(RectF(0f, 0f, w, h), corner, corner, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clip)
            val scale = maxOf(w / bitmap.width, h / bitmap.height)
            val drawW = bitmap.width * scale
            val drawH = bitmap.height * scale
            val left = (w - drawW) / 2f
            val top = (h - drawH) / 2f
            canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawW, top + drawH), paint)
            canvas.restore()

            val stroke = (minSide * 0.012f).coerceIn(1f, 2f)
            borderPaint.strokeWidth = stroke
            canvas.drawRoundRect(
                RectF(stroke / 2f, stroke / 2f, w - stroke / 2f, h - stroke / 2f),
                corner, corner, borderPaint,
            )
        } else {
            drawDefaultDisc(canvas, w, h)
        }
    }
}
