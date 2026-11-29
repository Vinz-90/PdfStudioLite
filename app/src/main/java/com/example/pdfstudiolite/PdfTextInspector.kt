package com.example.pdfstudiolite

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.io.IOException
import kotlin.math.max

/** Best-effort, searchable text geometry. Raster/scanned PDFs require a separate OCR engine. */
data class PdfTextHit(
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val fontName: String,
    val fontSize: Float
)

object PdfTextInspector {
    fun inspectPage(file: File, zeroBasedPage: Int): List<PdfTextHit> = PDDocument.load(file).use { pdf ->
        if (zeroBasedPage !in 0 until pdf.numberOfPages) return@use emptyList()
        // PDFBox coordinates are reported top-left and adjusted for the text direction.
        // Rotated/vertical text may not be positioned correctly by this basic editor.
        val result = ArrayList<PdfTextHit>()
        val strip = object : PDFTextStripper() {
            @Throws(IOException::class)
            override fun writeString(text: String?, positions: MutableList<TextPosition>?) {
                if (positions.isNullOrEmpty()) return
                val content = (text ?: "").trim()
                if (content.isEmpty()) return
                val first = positions.first()
                if (first.dir != 0f) return // v0.3 only supports horizontal text
                val x = positions.minOf { it.xDirAdj }
                val y = positions.minOf { it.yDirAdj }
                val endX = positions.maxOf { it.xDirAdj + it.widthDirAdj }
                val endY = positions.maxOf { it.yDirAdj + max(it.heightDir, 1f) }
                val fontName = try { first.font.name ?: "Unknown font" } catch (_: Exception) { "Unknown font" }
                val size = max(6f, first.fontSizeInPt)
                result.add(PdfTextHit(content, x, y, max(1f, endX - x),
                    max(size, endY - y), fontName, size))
            }
        }
        strip.sortByPosition = true
        strip.startPage = zeroBasedPage + 1
        strip.endPage = zeroBasedPage + 1
        strip.getText(pdf)
        result
    }
}
