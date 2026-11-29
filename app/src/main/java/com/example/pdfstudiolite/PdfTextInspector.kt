package com.example.pdfstudiolite

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/** Bounding boxes in PDF points, with the origin at the top-left of an unrotated page. */
data class PdfTextHit(
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val baselineY: Float,
    val fontName: String,
    val fontSize: Float
)

data class PdfSearchMatch(
    val page: Int,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
)

/**
 * Selectable-text geometry from PDFBox. Search uses individual glyph positions so that
 * multiple matches on the same page can be highlighted independently. This is not OCR.
 * Complex text shaping, page rotations and unusual font metrics remain best-effort.
 */
object PdfTextInspector {
    private data class PositionedGlyph(val start: Int, val end: Int, val position: TextPosition)
    private data class Run(val content: String, val glyphs: List<PositionedGlyph>)

    private fun makeRun(positions: List<TextPosition>): Run {
        val content = StringBuilder()
        val glyphs = ArrayList<PositionedGlyph>()
        for (position in positions) {
            if (position.dir != 0f) continue
            val value = position.unicode ?: continue
            if (value.isEmpty()) continue
            val start = content.length
            content.append(value)
            glyphs.add(PositionedGlyph(start, content.length, position))
        }
        return Run(content.toString(), glyphs)
    }

    private fun rectangle(glyphs: List<PositionedGlyph>, start: Int, end: Int): PdfTextHit? {
        val chosen = glyphs.filter { it.start < end && it.end > start }
        if (chosen.isEmpty()) return null
        val first = chosen.first().position
        val size = max(6f, first.fontSizeInPt.toFloat())
        val baseline = first.yDirAdj
        // PDFBox's YDirAdj is approximately the TEXT BASELINE, not the upper edge.
        // The previous implementation treated it as the top and drew text a line too low.
        val ascent = chosen.maxOf { max(it.position.heightDir, size * 0.82f) }
        val top = max(0f, baseline - ascent - 1.0f)
        val bottom = baseline + max(2f, size * 0.22f)
        val left = chosen.minOf { it.position.xDirAdj }
        val right = chosen.maxOf { it.position.xDirAdj + max(0.2f, it.position.widthDirAdj) }
        val fontName = try { first.font.name ?: "Unknown" } catch (_: Exception) { "Unknown" }
        return PdfTextHit("", left, top, max(1f, right - left), max(2f, bottom - top),
            baseline, fontName, size)
    }

    /** Returns individually tappable words/segments instead of whole lines. */
    fun inspectPage(file: File, zeroBasedPage: Int): List<PdfTextHit> = PDDocument.load(file).use { pdf ->
        if (zeroBasedPage !in 0 until pdf.numberOfPages) return@use emptyList()
        val hits = mutableListOf<PdfTextHit>()
        val stripper = object : PDFTextStripper() {
            @Throws(IOException::class)
            override fun writeString(text: String?, positions: MutableList<TextPosition>?) {
                if (positions.isNullOrEmpty()) return
                val run = makeRun(positions)
                Regex("\\S+").findAll(run.content).forEach { match ->
                    rectangle(run.glyphs, match.range.first, match.range.last + 1)?.let { rect ->
                        hits.add(rect.copy(text = match.value))
                    }
                }
            }
        }
        stripper.sortByPosition = true
        stripper.startPage = zeroBasedPage + 1
        stripper.endPage = zeroBasedPage + 1
        stripper.getText(pdf)
        hits
    }

    /** Finds each separate occurrence, returning the exact rectangle for that occurrence. */
    fun search(file: File, query: String): List<PdfSearchMatch> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return PDDocument.load(file).use { pdf ->
            val matches = mutableListOf<PdfSearchMatch>()
            // Limit extraordinary search result sets to avoid overwhelming the UI.
            for (page in 0 until pdf.numberOfPages) {
                if (matches.size >= 2000) break
                val pageMatches = mutableListOf<PdfSearchMatch>()
                val stripper = object : PDFTextStripper() {
                    @Throws(IOException::class)
                    override fun writeString(text: String?, positions: MutableList<TextPosition>?) {
                        if (positions.isNullOrEmpty()) return
                        val run = makeRun(positions)
                        var from = 0
                        while (from < run.content.length && pageMatches.size < 2000) {
                            val start = run.content.indexOf(trimmed, from, ignoreCase = true)
                            if (start < 0) break
                            rectangle(run.glyphs, start, start + trimmed.length)?.let { rect ->
                                pageMatches.add(PdfSearchMatch(page, rect.x, rect.y, rect.width, rect.height))
                            }
                            from = start + max(1, trimmed.length)
                        }
                    }
                }
                stripper.sortByPosition = true
                stripper.startPage = page + 1
                stripper.endPage = page + 1
                stripper.getText(pdf)
                matches.addAll(pageMatches.take(2000 - matches.size))
            }
            matches
        }
    }
}
