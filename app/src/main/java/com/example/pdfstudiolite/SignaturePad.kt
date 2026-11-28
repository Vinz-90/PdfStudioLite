package com.example.pdfstudiolite

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.view.MotionEvent
import android.view.View

/** Signature capture. Normalized coordinates make the shape independent of device size. */
class SignaturePad(context: Context) : View(context) {
    private val lines = mutableListOf<MutableList<PointF>>()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 5f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    init { setBackgroundColor(Color.WHITE) }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        lines.forEach { line ->
            if (line.isEmpty()) return@forEach
            if (line.size == 1) {
                canvas.drawPoint(line[0].x * width, line[0].y * height, ink)
            } else {
                val path = Path().apply {
                    moveTo(line[0].x * width, line[0].y * height)
                    line.drop(1).forEach { lineTo(it.x * width, it.y * height) }
                }
                canvas.drawPath(path, ink)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0 || height <= 0) return false
        val pt = PointF((event.x / width).coerceIn(0f, 1f), (event.y / height).coerceIn(0f, 1f))
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lines.add(mutableListOf(pt))
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> lines.lastOrNull()?.add(pt)
            MotionEvent.ACTION_UP -> {
                lines.lastOrNull()?.add(pt)
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
            else -> return false
        }
        invalidate()
        return true
    }

    fun reset() { lines.clear(); invalidate() }
    fun signature(): List<List<PointF>> = lines.filter { it.size >= 2 }
        .map { stroke -> stroke.map { PointF(it.x, it.y) } }
}
