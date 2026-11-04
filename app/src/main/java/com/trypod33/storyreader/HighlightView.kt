package com.trypod33.storyreader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

// TextView that paints the spoken-word highlight itself, so nothing depends on span redraws.
class HighlightView(context: Context) : TextView(context) {

    private var hlStart = -1
    private var hlEnd = -1
    private val hlPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setHighlight(start: Int, end: Int, color: Int) {
        hlStart = start
        hlEnd = end
        hlPaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val l = layout
        if (l != null && hlStart >= 0 && hlEnd > hlStart && hlEnd <= text.length) {
            val first = l.getLineForOffset(hlStart)
            val last = l.getLineForOffset(hlEnd - 1)
            for (line in first..last) {
                val s = max(hlStart, l.getLineStart(line))
                val e = min(hlEnd, l.getLineEnd(line))
                if (e <= s) continue
                canvas.drawRect(l.getPrimaryHorizontal(s), l.getLineTop(line).toFloat(),
                    l.getPrimaryHorizontal(e), l.getLineBottom(line).toFloat(), hlPaint)
            }
        }
        super.onDraw(canvas)
    }
}
