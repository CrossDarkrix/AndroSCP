package com.crossdarkrix.androscp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Line icons drawn at runtime on a 24-unit grid (Material-style stroke
 * icons), so buttons can be icon-only with a tooltip instead of wide
 * text labels. No bundled assets; bitmaps are cached per name+color.
 */
object Icons {
    private val cache = HashMap<String, Bitmap>()

    fun get(ctx: Context, name: String, color: Int): Bitmap {
        val key = "$name/$color"
        cache[key]?.let { return it }
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(size / 24f, size / 24f)
        val stroke = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 1.7f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color
        }
        val fill = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            this.color = color
        }
        draw(canvas, name, stroke, fill)
        cache[key] = bmp
        return bmp
    }

    private fun pathOf(vararg pts: Float): Path {
        val p = Path()
        p.moveTo(pts[0], pts[1])
        var i = 2
        while (i < pts.size) {
            p.lineTo(pts[i], pts[i + 1])
            i += 2
        }
        return p
    }

    private fun draw(c: Canvas, name: String, s: Paint, f: Paint) {
        when (name) {
            "upload" -> {
                c.drawPath(pathOf(4f, 15f, 4f, 20f, 20f, 20f, 20f, 15f), s)
                c.drawPath(pathOf(12f, 15f, 12f, 5f), s)
                c.drawPath(pathOf(6.5f, 10f, 12f, 4.5f, 17.5f, 10f), s)
            }
            "download" -> {
                c.drawPath(pathOf(4f, 15f, 4f, 20f, 20f, 20f, 20f, 15f), s)
                c.drawPath(pathOf(12f, 4f, 12f, 14.5f), s)
                c.drawPath(pathOf(6.5f, 9.5f, 12f, 15f, 17.5f, 9.5f), s)
            }
            "edit" -> {
                val p = pathOf(4f, 20f, 5.2f, 15.8f, 15.8f, 5.2f, 18.8f, 8.2f, 8.2f, 18.8f)
                p.close()
                c.drawPath(p, s)
                c.drawPath(pathOf(14.3f, 6.7f, 17.3f, 9.7f), s)
            }
            "new" -> {
                val p = pathOf(3.5f, 19f, 3.5f, 6.5f, 9f, 6.5f, 11f, 8.5f, 20.5f, 8.5f, 20.5f, 19f)
                p.close()
                c.drawPath(p, s)
                c.drawPath(pathOf(13.4f, 14f, 18.2f, 14f), s)
                c.drawPath(pathOf(15.8f, 11.6f, 15.8f, 16.4f), s)
            }
            "rename" -> {
                c.drawPath(pathOf(4f, 5f, 20f, 5f), s)
                c.drawPath(pathOf(4f, 19f, 20f, 19f), s)
                c.drawPath(pathOf(12f, 8.5f, 12f, 15.5f), s)
                c.drawPath(pathOf(9f, 8.5f, 15f, 8.5f), s)
                c.drawPath(pathOf(9f, 15.5f, 15f, 15.5f), s)
            }
            "delete" -> {
                c.drawPath(pathOf(4f, 6.5f, 20f, 6.5f), s)
                c.drawPath(pathOf(9.5f, 6.5f, 9.5f, 4f, 14.5f, 4f, 14.5f, 6.5f), s)
                val p = pathOf(6f, 6.5f, 7.3f, 19.5f, 16.7f, 19.5f, 18f, 6.5f)
                p.close()
                c.drawPath(p, s)
                c.drawPath(pathOf(10.2f, 10f, 10.6f, 16.5f), s)
                c.drawPath(pathOf(13.8f, 10f, 13.4f, 16.5f), s)
            }
            "refresh" -> {
                c.drawArc(RectF(4.5f, 4.5f, 19.5f, 19.5f), -80f, 265f, false, s)
                c.drawPath(pathOf(9.6f, 4.4f, 13.6f, 4.2f), s)
                c.drawPath(pathOf(13.6f, 4.2f, 12.8f, 8f), s)
            }
            "ssh" -> {
                c.drawRoundRect(RectF(3.5f, 5f, 20.5f, 19f), 2f, 2f, s)
                c.drawPath(pathOf(7f, 9.8f, 10.8f, 12.2f, 7f, 14.6f), s)
                c.drawPath(pathOf(12.8f, 15.8f, 16.8f, 15.8f), s)
            }
            "tree" -> {
                c.drawRect(RectF(3.5f, 3.5f, 8.5f, 8.5f), s)
                c.drawRect(RectF(15.5f, 9.5f, 20.5f, 14.5f), s)
                c.drawRect(RectF(15.5f, 15.5f, 20.5f, 20.5f), s)
                c.drawPath(pathOf(6f, 8.5f, 6f, 18f), s)
                c.drawPath(pathOf(6f, 12f, 15.5f, 12f), s)
                c.drawPath(pathOf(6f, 18f, 15.5f, 18f), s)
            }
            "list" -> {
                c.drawPath(pathOf(9.5f, 6f, 20f, 6f), s)
                c.drawPath(pathOf(9.5f, 12f, 20f, 12f), s)
                c.drawPath(pathOf(9.5f, 18f, 20f, 18f), s)
                c.drawCircle(5.8f, 6f, 1.4f, f)
                c.drawCircle(5.8f, 12f, 1.4f, f)
                c.drawCircle(5.8f, 18f, 1.4f, f)
            }
            "open" -> {
                c.drawPath(pathOf(5f, 9.5f, 5f, 19f, 19f, 19f, 19f, 14.5f), s)
                c.drawPath(pathOf(11.5f, 12.5f, 18.5f, 5.5f), s)
                c.drawPath(pathOf(13.8f, 5.3f, 18.7f, 5.3f, 18.7f, 10.2f), s)
            }
            "back" -> c.drawPath(pathOf(14.5f, 5f, 8f, 12f, 14.5f, 19f), s)
            "fwd" -> c.drawPath(pathOf(9.5f, 5f, 16f, 12f, 9.5f, 19f), s)
            "up" -> {
                c.drawPath(pathOf(12f, 19f, 12f, 6f), s)
                c.drawPath(pathOf(6f, 11f, 12f, 5f, 18f, 11f), s)
            }
            "plus" -> {
                c.drawPath(pathOf(12f, 5f, 12f, 19f), s)
                c.drawPath(pathOf(5f, 12f, 19f, 12f), s)
            }
        }
    }
}
