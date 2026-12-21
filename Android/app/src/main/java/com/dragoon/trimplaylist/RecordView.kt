package com.dragoon.trimplaylist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.SweepGradient
import android.view.View

internal class RecordView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var art: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val radius = minOf(w, h) / 2f
        val plate = radius * 0.16f
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = Color.rgb(22, 22, 24)
        canvas.drawRoundRect(0f, 0f, w, h, plate, plate, paint)

        val disc = radius * 0.90f
        paint.shader = SweepGradient(
            cx,
            cy,
            intArrayOf(
                Color.rgb(18, 18, 20),
                Color.rgb(62, 62, 66),
                Color.rgb(16, 16, 18),
                Color.rgb(48, 48, 52),
                Color.rgb(18, 18, 20),
            ),
            floatArrayOf(0f, 0.22f, 0.48f, 0.74f, 1f),
        )
        canvas.drawCircle(cx, cy, disc, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (radius * 0.018f).coerceAtLeast(1f)
        var groove = disc * 0.42f
        while (groove < disc * 0.94f) {
            paint.color = Color.argb(70, 210, 210, 214)
            canvas.drawCircle(cx, cy, groove, paint)
            groove += radius * 0.055f
        }

        val label = radius * 0.30f
        val bitmap = art
        if (bitmap != null && !bitmap.isRecycled) {
            val dest = RectF(cx - label, cy - label, cx + label, cy + label)
            val clip = Path().apply { addCircle(cx, cy, label, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clip)
            val scale = maxOf(dest.width() / bitmap.width, dest.height() / bitmap.height)
            val drawW = bitmap.width * scale
            val drawH = bitmap.height * scale
            canvas.drawBitmap(
                bitmap,
                null,
                RectF(cx - drawW / 2f, cy - drawH / 2f, cx + drawW / 2f, cy + drawH / 2f),
                paint,
            )
            canvas.restore()
        } else {
            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(176, 176, 180)
            canvas.drawCircle(cx, cy, label, paint)
        }

        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(28, 28, 30)
        canvas.drawCircle(cx, cy, radius * 0.055f, paint)
        paint.color = Color.rgb(8, 8, 10)
        canvas.drawCircle(cx, cy, radius * 0.028f, paint)
    }
}
