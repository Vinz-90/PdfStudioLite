package com.example.pdfstudiolite

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import java.io.File
import java.io.OutputStream
import kotlin.math.ceil
import kotlin.math.max

/** Appends edits to the original PDF. It never securely redacts underlying content. */
object PdfExporter {
    fun save(
        source: File,
        destination: OutputStream,
        allMarks: List<PdfMark>,
        filledFields: Map<String, String> = emptyMap()
    ) {
        PDDocument.load(source).use { document ->
            if (filledFields.isNotEmpty()) {
                val form = document.documentCatalog.acroForm
                if (form != null) {
                    for (field in form.fieldTree) {
                        if (field is PDTextField) {
                            val name = field.fullyQualifiedName
                            if (name != null && filledFields.containsKey(name)) {
                                field.value = filledFields.getValue(name)
                            }
                        }
                    }
                }
            }
            val byPage = allMarks.groupBy { it.page }
            for ((number, items) in byPage) {
                if (number !in 0 until document.numberOfPages) continue
                val page = document.getPage(number)
                val crop = page.cropBox
                val offsetX = crop.lowerLeftX
                val top = crop.lowerLeftY + crop.height
                PDPageContentStream(
                    document, page, PDPageContentStream.AppendMode.APPEND, true, true
                ).use { cs ->
                    for (item in items) {
                        when (item) {
                            is PdfMark.Whiteout -> {
                                cs.setNonStrokingColor(255, 255, 255)
                                cs.addRect(offsetX + item.x, top - item.y - item.height, item.width, item.height)
                                cs.fill()
                            }
                            is PdfMark.Highlight -> {
                                cs.saveGraphicsState()
                                val transparent = PDExtendedGraphicsState()
                                transparent.setNonStrokingAlphaConstant(0.34f)
                                cs.setGraphicsStateParameters(transparent)
                                cs.setNonStrokingColor(Color.red(item.color), Color.green(item.color), Color.blue(item.color))
                                cs.addRect(offsetX + item.x, top - item.y - item.height, item.width, item.height)
                                cs.fill()
                                cs.restoreGraphicsState()
                            }
                            is PdfMark.Text -> stampText(document, cs, item, offsetX, top)
                            is PdfMark.Replacement -> {
                                // This covers the original characters but does not remove them.
                                cs.setNonStrokingColor(255, 255, 255)
                                cs.addRect(offsetX + item.x, top - item.y - item.height,
                                    item.width, item.height)
                                cs.fill()
                                stampReplacement(document, cs, item, offsetX, top)
                            }
                            is PdfMark.Ink -> {
                                cs.setStrokingColor(Color.red(item.color), Color.green(item.color), Color.blue(item.color))
                                cs.setLineWidth(item.strokeWidth)
                                stroke(cs, item.points.map { (offsetX + it.x) to (top - it.y) })
                            }
                            is PdfMark.Signature -> {
                                cs.setStrokingColor(15, 23, 42)
                                cs.setLineWidth(2.6f)
                                item.strokes.forEach { points ->
                                    stroke(cs, points.map { p ->
                                        (offsetX + item.x + p.x * item.width) to
                                            (top - item.y - p.y * item.height)
                                    })
                                }
                            }
                        }
                    }
                }
            }
            document.save(destination)
        }
    }

    private fun stroke(cs: PDPageContentStream, coords: List<Pair<Float, Float>>) {
        if (coords.size < 2) return
        cs.moveTo(coords[0].first, coords[0].second)
        coords.drop(1).forEach { cs.lineTo(it.first, it.second) }
        cs.stroke()
    }

    /**
     * Draws the edited word INSIDE the erased original rectangle, on the original baseline.
     * Unlike the old stampText path this cannot accidentally move it to the next line.
     * If the replacement is too long, shrink it to fit instead of covering adjacent words.
     */
    private fun stampReplacement(
        document: PDDocument,
        cs: PDPageContentStream,
        mark: PdfMark.Replacement,
        offsetX: Float,
        top: Float
    ) {
        val ratio = 3f
        val widthPixels = ceil(mark.width * ratio).toInt().coerceIn(1, 12000)
        val heightPixels = ceil(mark.height * ratio).toInt().coerceIn(1, 12000)
        val bmp = Bitmap.createBitmap(widthPixels, heightPixels, Bitmap.Config.ARGB_8888)
        try {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mark.color
                typeface = mark.fontPath?.let { path ->
                    try { Typeface.createFromFile(path) } catch (_: Exception) { null }
                } ?: Typeface.create("sans-serif", Typeface.NORMAL)
                textSize = mark.fontSize * ratio
            }
            val singleLine = mark.newText.replace('\n', ' ').take(300)
            // Match the on-screen preview: fit to line height, then fit width.
            paint.textSize = kotlin.math.min(paint.textSize, mark.height * ratio * 0.83f)
            val maxWidth = max(1f, (mark.width - 2f) * ratio)
            val natural = paint.measureText(singleLine)
            if (natural > maxWidth) paint.textSize *= maxWidth / natural
            val canvas = Canvas(bmp)
            val baseline = kotlin.math.min(mark.height - 0.7f, mark.height * 0.80f) * ratio
            canvas.drawText(singleLine, ratio, baseline, paint)
            val image = LosslessFactory.createFromImage(document, bmp)
            cs.drawImage(image, offsetX + mark.textX, top - mark.textY - mark.height,
                mark.width, mark.height)
        } finally {
            bmp.recycle()
        }
    }

    /** Android font stamping supports Unicode glyphs, but stamped text is rasterized. */
    private fun stampText(
        document: PDDocument,
        cs: PDPageContentStream,
        mark: PdfMark.Text,
        offsetX: Float,
        top: Float,
        fontPath: String? = null
    ) {
        val lines = mark.text.split('\n')
        val ratio = 2.5f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mark.color
            typeface = fontPath?.let { path ->
                try { Typeface.createFromFile(path) } catch (_: Exception) { null }
            } ?: Typeface.create("sans-serif", Typeface.NORMAL)
            textSize = mark.fontSize * ratio
        }
        val width = max(1f, lines.maxOfOrNull { paint.measureText(it) / ratio } ?: 1f) + 2f
        val height = mark.fontSize * 1.4f * max(1, lines.size)
        val bitmapWidth = ceil(width * ratio).toInt().coerceIn(1, 12000)
        val bitmapHeight = ceil(height * ratio).toInt().coerceIn(1, 12000)
        val bmp = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            lines.forEachIndexed { i, line ->
                canvas.drawText(line, 0f, (mark.fontSize * (1.1f + i * 1.4f)) * ratio, paint)
            }
            val image = LosslessFactory.createFromImage(document, bmp)
            cs.drawImage(image, offsetX + mark.x, top - mark.y - height, width, height)
        } finally {
            bmp.recycle()
        }
    }
}
