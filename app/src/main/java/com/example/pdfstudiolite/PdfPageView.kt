package com.example.pdfstudiolite

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Displays one PDF page and draws in-progress modifications over it. */
class PdfPageView(context: Context) : View(context) {
    var tool = EditorTool.VIEW
        set(value) { field = value; draftInk.clear(); draftBox = null; invalidate() }
    var marks: List<PdfMark> = emptyList()
        set(value) { field = value; invalidate() }
    // Search marks are strictly temporary UI overlays, never exported into the PDF.
    var searchHits: List<PdfSearchMatch> = emptyList()
        set(value) { field = value; invalidate() }
    var activeSearchHit: PdfSearchMatch? = null
        set(value) { field = value; invalidate() }

    var onPlace: ((Float, Float) -> Unit)? = null
    var onSelectText: ((Float, Float) -> Unit)? = null
    private val fontCache = mutableMapOf<String, android.graphics.Typeface>()
    var onCover: ((Float, Float, Float, Float) -> Unit)? = null
    var onHighlight: ((Float, Float, Float, Float) -> Unit)? = null
    var penColor: Int = Color.rgb(15, 23, 42)
    var penWidth: Float = 2.1f
    var onDrawInk: ((List<PointF>) -> Unit)? = null

    private var pageBitmap: Bitmap? = null
    private var paperWidth = 612f
    private var paperHeight = 792f
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var oldTouchX = 0f
    private var oldTouchY = 0f
    private var startPoint: PointF? = null
    private val draftInk = mutableListOf<PointF>()
    private var draftBox: RectF? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(15, 23, 42)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(15, 23, 42)
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val scaleGesture = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoom = (zoom * detector.scaleFactor).coerceIn(1f, 4f)
                restrictPan()
                invalidate()
                return true
            }
        })

    init { setBackgroundColor(Color.rgb(228, 233, 239)) }

    fun showPage(bitmap: Bitmap, pdfWidth: Float, pdfHeight: Float) {
        val previous = pageBitmap
        pageBitmap = bitmap
        if (previous !== bitmap) previous?.recycle()
        paperWidth = pdfWidth
        paperHeight = pdfHeight
        zoom = 1f
        panX = 0f
        panY = 0f
        invalidate()
    }

    fun zoomBy(multiplier: Float) {
        zoom = (zoom * multiplier).coerceIn(1f, 4f)
        restrictPan()
        invalidate()
    }

    fun focusOnSearchMatch(hit: PdfSearchMatch) {
        if (width == 0 || height == 0) return
        zoom = max(zoom, 1.65f)
        panX = (paperWidth / 2f - hit.x - hit.width / 2f) * scale()
        panY = (paperHeight / 2f - hit.y - hit.height / 2f) * scale()
        restrictPan()
        invalidate()
    }

    private fun fittedScale(): Float = min(width.toFloat() / paperWidth, height.toFloat() / paperHeight)
        .coerceAtLeast(0.001f)
    private fun scale(): Float = fittedScale() * zoom
    private fun pageLeft(): Float = (width - paperWidth * scale()) * 0.5f + panX
    private fun pageTop(): Float = (height - paperHeight * scale()) * 0.5f + panY
    private fun px(x: Float): Float = pageLeft() + x * scale()
    private fun py(y: Float): Float = pageTop() + y * scale()
    private fun pagePoint(x: Float, y: Float): PointF = PointF(
        ((x - pageLeft()) / scale()).coerceIn(0f, paperWidth),
        ((y - pageTop()) / scale()).coerceIn(0f, paperHeight)
    )
    private fun withinPaper(x: Float, y: Float): Boolean =
        x >= pageLeft() && x <= pageLeft() + paperWidth * scale() &&
        y >= pageTop() && y <= pageTop() + paperHeight * scale()

    private fun restrictPan() {
        val maxX = max(0f, (paperWidth * scale() - width) / 2f)
        val maxY = max(0f, (paperHeight * scale() - height) / 2f)
        panX = panX.coerceIn(-maxX, maxX)
        panY = panY.coerceIn(-maxY, maxY)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bitmap = pageBitmap
        if (bitmap == null) {
            paint.color = Color.rgb(71, 85, 105)
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 18f * resources.displayMetrics.scaledDensity
            canvas.drawText("Open a PDF to get started", width / 2f, height / 2f, paint)
            paint.textAlign = Paint.Align.LEFT
            return
        }
        val left = pageLeft()
        val top = pageTop()
        val right = left + paperWidth * scale()
        val bottom = top + paperHeight * scale()
        paint.color = Color.WHITE
        canvas.drawRect(left, top, right, bottom, paint)
        paint.color = Color.WHITE
        canvas.drawBitmap(bitmap, null, RectF(left, top, right, bottom), paint)

        canvas.save()
        canvas.clipRect(left, top, right, bottom)
        marks.forEach { drawMark(canvas, it) }
        searchHits.forEach { hit ->
            val selected = hit == activeSearchHit
            paint.color = if (selected) Color.argb(125, 255, 151, 33)
                else Color.argb(82, 255, 231, 84)
            canvas.drawRect(px(hit.x), py(hit.y), px(hit.x + hit.width),
                py(hit.y + hit.height), paint)
            if (selected) {
                ink.color = Color.rgb(234, 88, 12)
                ink.strokeWidth = 2.0f * resources.displayMetrics.density
                canvas.drawRect(px(hit.x), py(hit.y), px(hit.x + hit.width),
                    py(hit.y + hit.height), ink)
            }
        }
        draftBox?.let {
            paint.color = if (tool == EditorTool.HIGHLIGHT) Color.argb(90, 250, 204, 21) else Color.WHITE
            canvas.drawRect(px(it.left), py(it.top), px(it.right), py(it.bottom), paint)
            ink.color = Color.rgb(14, 116, 144)
            ink.strokeWidth = 1.4f * resources.displayMetrics.density
            canvas.drawRect(px(it.left), py(it.top), px(it.right), py(it.bottom), ink)
        }
        if (draftInk.size > 1) drawLine(canvas, draftInk, penWidth, penColor)
        canvas.restore()
    }

    private fun drawLine(canvas: Canvas, pts: List<PointF>, widthPoints: Float, color: Int = Color.rgb(15, 23, 42)) {
        if (pts.isEmpty()) return
        val path = Path().apply {
            moveTo(px(pts[0].x), py(pts[0].y))
            pts.drop(1).forEach { lineTo(px(it.x), py(it.y)) }
        }
        ink.color = color
        ink.strokeWidth = max(1.4f, widthPoints * scale())
        canvas.drawPath(path, ink)
    }

    private fun drawMark(canvas: Canvas, mark: PdfMark) {
        when (mark) {
            is PdfMark.Text -> {
                textPaint.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
                textPaint.color = mark.color
                textPaint.textSize = mark.fontSize * scale()
                mark.text.split('\n').forEachIndexed { index, line ->
                    canvas.drawText(line, px(mark.x), py(mark.y + mark.fontSize * (1.1f + index * 1.4f)), textPaint)
                }
            }
            is PdfMark.Replacement -> {
                paint.color = Color.WHITE
                canvas.drawRect(px(mark.x), py(mark.y), px(mark.x + mark.width),
                    py(mark.y + mark.height), paint)
                textPaint.color = mark.color
                textPaint.textSize = mark.fontSize * scale()
                textPaint.typeface = mark.fontPath?.let { path ->
                    fontCache.getOrPut(path) {
                        try { android.graphics.Typeface.createFromFile(path) }
                        catch (_: Exception) { android.graphics.Typeface.DEFAULT }
                    }
                } ?: android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
                val oneLine = mark.newText.replace('\n', ' ').take(300)
                val limit = max(1f, (mark.width - 2f) * scale())
                val naturalWidth = textPaint.measureText(oneLine)
                if (naturalWidth > limit) textPaint.textSize *= limit / naturalWidth
                canvas.save()
                canvas.clipRect(px(mark.x), py(mark.y), px(mark.x + mark.width),
                    py(mark.y + mark.height))
                canvas.drawText(oneLine, px(mark.x + 1f), py(mark.baselineY), textPaint)
                canvas.restore()
            }
            is PdfMark.Whiteout -> {
                paint.color = Color.WHITE
                canvas.drawRect(px(mark.x), py(mark.y), px(mark.x + mark.width), py(mark.y + mark.height), paint)
            }
            is PdfMark.Highlight -> {
                paint.color = Color.argb(90, Color.red(mark.color), Color.green(mark.color), Color.blue(mark.color))
                canvas.drawRect(px(mark.x), py(mark.y), px(mark.x + mark.width), py(mark.y + mark.height), paint)
            }
            is PdfMark.Ink -> drawLine(canvas, mark.points, mark.strokeWidth, mark.color)
            is PdfMark.Signature -> mark.strokes.forEach { stroke ->
                drawLine(canvas, stroke.map { p ->
                    PointF(mark.x + p.x * mark.width, mark.y + p.y * mark.height)
                }, 2.6f)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (pageBitmap == null) return false
        if (tool == EditorTool.VIEW) {
            scaleGesture.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> { oldTouchX = event.x; oldTouchY = event.y; return true }
                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount == 1 && zoom > 1f && !scaleGesture.isInProgress) {
                        panX += event.x - oldTouchX
                        panY += event.y - oldTouchY
                        restrictPan()
                        invalidate()
                    }
                    oldTouchX = event.x
                    oldTouchY = event.y
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
            }
            return true
        }
        if (event.pointerCount > 1) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!withinPaper(event.x, event.y)) return true
                val p = pagePoint(event.x, event.y)
                startPoint = p
                if (tool == EditorTool.DRAW) { draftInk.clear(); draftInk.add(p) }
                if (tool == EditorTool.COVER || tool == EditorTool.HIGHLIGHT) draftBox = RectF(p.x, p.y, p.x, p.y)
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val p = pagePoint(event.x, event.y)
                if (startPoint != null) {
                    when (tool) {
                        EditorTool.DRAW -> draftInk.add(p)
                        EditorTool.COVER, EditorTool.HIGHLIGHT -> draftBox = RectF(
                            min(startPoint!!.x, p.x), min(startPoint!!.y, p.y),
                            max(startPoint!!.x, p.x), max(startPoint!!.y, p.y)
                        )
                        else -> Unit
                    }
                }
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val p = pagePoint(event.x, event.y)
                if (startPoint != null) {
                    when (tool) {
                        EditorTool.TEXT, EditorTool.SIGN -> onPlace?.invoke(p.x, p.y)
                        EditorTool.EDIT -> onSelectText?.invoke(p.x, p.y)
                        EditorTool.COVER -> draftBox?.let { box ->
                            if (box.width() > 2f && box.height() > 2f)
                                onCover?.invoke(box.left, box.top, box.width(), box.height())
                        }
                        EditorTool.HIGHLIGHT -> draftBox?.let { box ->
                            if (box.width() > 2f && box.height() > 2f)
                                onHighlight?.invoke(box.left, box.top, box.width(), box.height())
                        }
                        EditorTool.DRAW -> {
                            draftInk.add(p)
                            if (draftInk.size > 1) onDrawInk?.invoke(draftInk.toList())
                        }
                        else -> Unit
                    }
                }
                draftInk.clear()
                draftBox = null
                startPoint = null
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                draftInk.clear(); draftBox = null; startPoint = null
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
            }
        }
        return true
    }
}
