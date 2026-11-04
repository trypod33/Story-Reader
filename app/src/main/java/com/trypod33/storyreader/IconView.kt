package com.trypod33.storyreader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View

// A small square button that draws its own symbol. No text labels.
class IconView(context: Context, val icon: String) : View(context) {

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accent = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cut = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val d = resources.displayMetrics.density

    init {
        bg.style = Paint.Style.FILL
        border.style = Paint.Style.STROKE
        border.strokeWidth = 1.5f * d
        fg.style = Paint.Style.FILL
        accent.style = Paint.Style.FILL
        cut.style = Paint.Style.FILL
        setColors(0xFFFFFFFF.toInt(), 0xFFBEBEBE.toInt(), 0xFF282828.toInt(), 0xFF228B22.toInt())
    }

    fun setColors(bgColor: Int, borderColor: Int, fgColor: Int, accentColor: Int) {
        bg.color = bgColor
        border.color = borderColor
        fg.color = fgColor
        accent.color = accentColor
        cut.color = bgColor
        contentDescription = icon
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = 10 * d
        val cx = w / 2f
        val cy = h / 2f
        val s = w * 0.56f
        canvas.drawRoundRect(0f, 0f, w, h, r, r, bg)
        canvas.drawRoundRect(border.strokeWidth / 2f, border.strokeWidth / 2f,
            w - border.strokeWidth / 2f, h - border.strokeWidth / 2f, r, r, border)
        when (icon) {
            "play" -> {
                val p = s * 0.30f
                path.reset()
                path.moveTo(cx - p * 0.6f, cy - p * 0.9f)
                path.lineTo(cx - p * 0.6f, cy + p * 0.9f)
                path.lineTo(cx + p, cy)
                path.close()
                canvas.drawPath(path, accent)
            }
            "pause" -> {
                val barW = s * 0.20f
                val barH = s * 1.05f
                canvas.drawRoundRect(cx - s * 0.17f - barW / 2, cy - barH / 2,
                    cx - s * 0.17f + barW / 2, cy + barH / 2, barW / 2, barW / 2, fg)
                canvas.drawRoundRect(cx + s * 0.17f - barW / 2, cy - barH / 2,
                    cx + s * 0.17f + barW / 2, cy + barH / 2, barW / 2, barW / 2, fg)
            }
            "back" -> {
                val p = s * 0.26f
                path.reset()
                path.moveTo(cx + p * 0.75f, cy - p)
                path.lineTo(cx + p * 0.75f, cy + p)
                path.lineTo(cx - p * 0.15f, cy)
                path.close()
                canvas.drawPath(path, fg)
                path.reset()
                path.moveTo(cx - p * 0.05f, cy - p)
                path.lineTo(cx - p * 0.05f, cy + p)
                path.lineTo(cx - p * 0.95f, cy)
                path.close()
                canvas.drawPath(path, fg)
            }
            "fwd" -> {
                val p = s * 0.26f
                path.reset()
                path.moveTo(cx - p * 0.75f, cy - p)
                path.lineTo(cx - p * 0.75f, cy + p)
                path.lineTo(cx + p * 0.15f, cy)
                path.close()
                canvas.drawPath(path, fg)
                path.reset()
                path.moveTo(cx + p * 0.05f, cy - p)
                path.lineTo(cx + p * 0.05f, cy + p)
                path.lineTo(cx + p * 0.95f, cy)
                path.close()
                canvas.drawPath(path, fg)
            }
            "paste" -> {
                val w = s * 0.56f
                val h = s * 0.74f
                val x0 = cx - w / 2
                val y0 = cy - h / 2 + s * 0.08f
                canvas.drawRoundRect(x0, y0, x0 + w, y0 + h, s * 0.08f, s * 0.08f, fg)
                canvas.drawRoundRect(cx - w * 0.20f, y0 - s * 0.12f, cx + w * 0.20f, y0 + s * 0.06f,
                    s * 0.05f, s * 0.05f, fg)
            }
            "copy" -> {
                val w = s * 0.46f
                val h = s * 0.60f
                canvas.drawRoundRect(cx - w / 2 + s * 0.12f, cy - h / 2 - s * 0.12f,
                    cx + w / 2 + s * 0.12f, cy + h / 2 - s * 0.12f, s * 0.06f, s * 0.06f, fg)
                canvas.drawRoundRect(cx - w / 2 - s * 0.12f, cy - h / 2 + s * 0.12f,
                    cx + w / 2 - s * 0.12f, cy + h / 2 + s * 0.12f, s * 0.06f, s * 0.06f, bg)
                canvas.drawRoundRect(cx - w / 2 - s * 0.12f + border.strokeWidth / 2,
                    cy - h / 2 + s * 0.12f + border.strokeWidth / 2,
                    cx + w / 2 - s * 0.12f - border.strokeWidth / 2,
                    cy + h / 2 + s * 0.12f - border.strokeWidth / 2, s * 0.06f, s * 0.06f, border)
            }
            "stop" -> {
                val side = s * 0.58f
                canvas.drawRoundRect(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2,
                    s * 0.10f, s * 0.10f, fg)
            }
            "folder" -> {
                val fw = s * 0.64f
                val fh = s * 0.46f
                val x0 = cx - fw / 2
                val y0 = cy - fh / 2
                canvas.drawRoundRect(x0, y0 + s * 0.06f, x0 + fw * 0.44f, y0 + s * 0.20f,
                    s * 0.05f, s * 0.05f, fg)
                canvas.drawRoundRect(x0, y0 + s * 0.14f, x0 + fw, y0 + fh, s * 0.07f, s * 0.07f, fg)
            }
            "restart" -> {
                val rr = s * 0.40f
                val arc = Paint(Paint.ANTI_ALIAS_FLAG)
                arc.style = Paint.Style.STROKE
                arc.strokeWidth = s * 0.14f
                arc.strokeCap = Paint.Cap.ROUND
                arc.color = fg.color
                canvas.drawArc(cx - rr, cy - rr, cx + rr, cy + rr, -50f, 210f, false, arc)
                val ax = cx + rr * 0.15f
                val ay = cy - rr * 0.98f
                path.reset()
                path.moveTo(ax - s * 0.16f, ay + s * 0.08f)
                path.lineTo(ax + s * 0.16f, ay - s * 0.04f)
                path.lineTo(ax - s * 0.02f, ay + s * 0.28f)
                path.close()
                canvas.drawPath(path, fg)
            }
            "moon" -> {
                val mr = s * 0.40f
                canvas.drawCircle(cx, cy, mr, fg)
                canvas.drawCircle(cx + mr * 0.55f, cy - mr * 0.60f, mr * 0.85f, cut)
            }
        }
    }
}
