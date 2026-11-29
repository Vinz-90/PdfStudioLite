package com.example.pdfstudiolite

import android.graphics.Color
import android.graphics.PointF

/** Coordinates are PDF points, measured from the top-left of the visible page. */
sealed interface PdfMark {
    val page: Int

    data class Text(
        override val page: Int,
        val x: Float,
        val y: Float,
        val text: String,
        val fontSize: Float,
        val color: Int = Color.rgb(15, 23, 42)
    ) : PdfMark

    /** Visual text replacement. Original text is still present in the PDF data.
     * Never use for private information/redaction. */
    data class Replacement(
        override val page: Int,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val baselineY: Float,
        val oldText: String,
        val newText: String,
        val fontSize: Float,
        val fontName: String,
        val fontPath: String? = null,
        val color: Int = Color.rgb(15, 23, 42),
        /** Movable edited text location; original source cover always remains at x/y. */
        val textX: Float = x,
        val textY: Float = y
    ) : PdfMark

    /** Covers content visually; this is NOT secure redaction. */
    data class Whiteout(
        override val page: Int,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float
    ) : PdfMark

    data class Highlight(
        override val page: Int,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val color: Int = Color.rgb(250, 204, 21)
    ) : PdfMark

    data class Ink(
        override val page: Int,
        val points: List<PointF>,
        val color: Int = Color.rgb(15, 23, 42),
        val strokeWidth: Float = 2.1f
    ) : PdfMark

    /** Each signature point uses normalized coordinates in the [0, 1] range. */
    data class Signature(
        override val page: Int,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val strokes: List<List<PointF>>
    ) : PdfMark
}

enum class EditorTool { VIEW, TEXT, SIGN, COVER, DRAW, HIGHLIGHT, EDIT }
