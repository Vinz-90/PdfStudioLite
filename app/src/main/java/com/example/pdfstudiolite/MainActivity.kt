package com.example.pdfstudiolite

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.graphics.pdf.PdfRenderer
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.text.PDFTextStripper
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/** Offline PDF reader/editor MVP. No storage permission or network access is required. */
class MainActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val edits = mutableListOf<PdfMark>()
    private val undone = mutableListOf<PdfMark>()
    private val formValues = linkedMapOf<String, String>()
    private var lastSavedUri: Uri? = null
    private var renderer: PdfRenderer? = null
    private var rendererFd: ParcelFileDescriptor? = null
    private var originalFile: File? = null
    private var fileName = "document.pdf"
    private var pageIndex = 0
    private var pageCount = 0
    private var pagePdfWidth = 612f
    private var pagePdfHeight = 792f
    private var pendingText: Pair<String, Float>? = null
    private var textHits: List<PdfTextHit> = emptyList()
    private var textHitsPage: Int = -1
    private var pendingSignature: List<List<PointF>>? = null
    private lateinit var pageView: PdfPageView
    private lateinit var statusText: TextView
    private lateinit var pageText: TextView
    private lateinit var previousButton: Button
    private lateinit var nextButton: Button
    private lateinit var saveButton: Button
    private val toolButtons = mutableMapOf<EditorTool, Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        buildInterface()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun showMessage(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun newButton(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { action() }
        minimumHeight = dp(44)
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
        }
        setContentView(root)
        // The padding keeps controls clear of system bars on edge-to-edge Android versions.
        root.setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setBackgroundColor(Color.rgb(8, 47, 73))
        }
        val heading = TextView(this).apply {
            text = "PDF Studio"
            textSize = 20f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        header.addView(heading, LinearLayout.LayoutParams(0, dp(48), 1f))
        val menu = newButton("More") { showMoreMenu() }
        val open = newButton("Open") { openPdfPicker() }
        saveButton = newButton("Save as") { savePdfPicker() }
        header.addView(menu)
        header.addView(open)
        header.addView(saveButton)
        root.addView(header)

        val scroller = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(Color.rgb(239, 246, 249))
        }
        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        fun tool(label: String, mode: EditorTool, action: () -> Unit) {
            val button = newButton(label, action)
            toolButtons[mode] = button
            tools.addView(button)
        }
        tool("View", EditorTool.VIEW) { setTool(EditorTool.VIEW, "Drag to pan or pinch to zoom") }
        tool("Text", EditorTool.TEXT) { askForText() }
        tool("Edit text", EditorTool.EDIT) { prepareTextEdit() }
        tool("Sign", EditorTool.SIGN) { captureSignature() }
        tool("Cover", EditorTool.COVER) {
            if (ensureOpen()) setTool(EditorTool.COVER, "Drag over text to hide it visually (not secure redaction)")
        }
        tool("Highlight", EditorTool.HIGHLIGHT) {
            if (ensureOpen()) setTool(EditorTool.HIGHLIGHT, "Drag to mark a highlighted area")
        }
        tool("Pen", EditorTool.DRAW) {
            if (ensureOpen()) setTool(EditorTool.DRAW, "Draw with your finger; color and width are in More")
        }
        tools.addView(newButton("Undo") { undo() })
        tools.addView(newButton("Redo") { redo() })
        tools.addView(newButton("−") { pageView.zoomBy(1f / 1.25f) })
        tools.addView(newButton("+") { pageView.zoomBy(1.25f) })
        scroller.addView(tools)
        root.addView(scroller)

        statusText = TextView(this).apply {
            text = "Choose Open to select a PDF."
            textSize = 12f
            setTextColor(Color.rgb(51, 65, 85))
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        root.addView(statusText)

        pageView = PdfPageView(this).apply {
            onPlace = { x, y -> placeItem(x, y) }
            onSelectText = { x, y -> selectExistingText(x, y) }
            onCover = { x, y, w, h -> addEdit(PdfMark.Whiteout(pageIndex, x, y, w, h)) }
            onHighlight = { x, y, w, h -> addEdit(PdfMark.Highlight(pageIndex, x, y, w, h)) }
            onDrawInk = { points -> addEdit(PdfMark.Ink(pageIndex, points, penColor, penWidth)) }
        }
        root.addView(pageView, LinearLayout.LayoutParams(-1, 0, 1f))

        val pager = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), dp(2), dp(6), dp(2))
        }
        previousButton = newButton("‹ Previous") { selectPage(pageIndex - 1) }
        nextButton = newButton("Next ›") { selectPage(pageIndex + 1) }
        pageText = TextView(this).apply {
            gravity = Gravity.CENTER
            text = "0 / 0"
            setTextColor(Color.rgb(15, 23, 42))
        }
        pager.addView(previousButton)
        pager.addView(pageText, LinearLayout.LayoutParams(0, dp(48), 1f))
        pager.addView(nextButton)
        root.addView(pager)
        updateButtons()
    }

    private fun updateButtons() {
        previousButton.isEnabled = pageCount > 0 && pageIndex > 0
        nextButton.isEnabled = pageCount > 0 && pageIndex < pageCount - 1
        saveButton.isEnabled = pageCount > 0
        pageText.text = if (pageCount == 0) "0 / 0" else "${pageIndex + 1} / $pageCount"
        toolButtons.forEach { (mode, button) ->
            val active = mode == pageView.tool
            button.setTextColor(if (active) Color.rgb(14, 116, 144) else Color.rgb(30, 41, 59))
        }
    }

    private fun ensureOpen(): Boolean {
        if (originalFile != null && pageCount > 0) return true
        showMessage("Open a PDF first")
        return false
    }

    private fun setTool(mode: EditorTool, hint: String) {
        pageView.tool = mode
        statusText.text = hint
        updateButtons()
    }

    private fun openPdfPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "application/pdf"
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_OPEN)
    }

    private fun savePdfPicker() {
        if (!ensureOpen()) return
        val suggested = fileName.substringBeforeLast('.', fileName) + "_edited.pdf"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            type = "application/pdf"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_TITLE, suggested)
        }
        startActivityForResult(intent, REQUEST_SAVE)
    }

    @Deprecated("Activity results are used to keep this project dependency-light")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQUEST_OPEN -> loadPdf(uri)
            REQUEST_SAVE -> writePdf(uri)
        }
    }

    private fun getFileName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: "document.pdf"
        }
        return "document.pdf"
    }

    private fun loadPdf(uri: Uri) {
        val name = getFileName(uri)
        statusText.text = "Opening PDF…"
        io.execute {
            var copy: File? = null
            try {
                val incomingFile = File.createTempFile("pdfstudio_", ".pdf", cacheDir)
                copy = incomingFile
                contentResolver.openInputStream(uri)?.use { input ->
                    incomingFile.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Could not read the selected file")
                openCachedFile(incomingFile, name)
                copy = null // the successfully opened PDF now belongs to the activity
            } catch (ex: Exception) {
                copy?.delete()
                runOnUiThread {
                    statusText.text = "Unable to open PDF"
                    showMessage(ex.message ?: "Unsupported or password-protected PDF")
                }
            }
        }
    }

    /** All PdfRenderer work runs on the same worker, so files never close during rendering. */
    private fun openCachedFile(file: File, name: String) {
        val incomingFd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val opened = try { PdfRenderer(incomingFd) } catch (ex: Exception) {
            incomingFd.close()
            throw ex
        }
        val count = opened.pageCount
        if (count == 0) {
            opened.close()
            incomingFd.close()
            error("The PDF contains no pages")
        }
        val previousFile = originalFile
        renderer?.close()
        rendererFd?.close()
        renderer = opened
        rendererFd = incomingFd
        runOnUiThread {
            originalFile = file
            fileName = name
            pageIndex = 0
            pageCount = count
            edits.clear()
            undone.clear()
            formValues.clear()
            lastSavedUri = null
            pendingText = null
            pendingSignature = null
            textHits = emptyList()
            textHitsPage = -1
            setTool(EditorTool.VIEW, "$fileName • Pinch to zoom, or select a tool to edit")
            renderPage(0)
            if (previousFile != file) previousFile?.delete()
        }
    }

    private fun makeBlankPdf() {
        statusText.text = "Creating a blank PDF…"
        io.execute {
            var temp: File? = null
            try {
                val blankFile = File.createTempFile("pdfstudio_blank_", ".pdf", cacheDir)
                temp = blankFile
                PDDocument().use { document ->
                    document.addPage(PDPage(PDRectangle.A4))
                    document.save(blankFile)
                }
                openCachedFile(blankFile, "Untitled.pdf")
            } catch (ex: Exception) {
                temp?.delete()
                runOnUiThread { showMessage("Could not create PDF: ${ex.message}") }
            }
        }
    }

    private fun selectPage(next: Int) {
        if (next !in 0 until pageCount || next == pageIndex) return
        pageIndex = next
        textHitsPage = -1
        textHits = emptyList()
        if (pageView.tool == EditorTool.EDIT) setTool(EditorTool.VIEW, "Select Edit text to inspect this page")
        updateButtons()
        renderPage(next)
    }

    private fun renderPage(number: Int) {
        statusText.text = "${fileName} • Rendering page ${number + 1}…"
        io.execute {
            try {
                val pdf = renderer ?: return@execute
                val result = pdf.openPage(number).use { page ->
                    val w = page.width.toFloat()
                    val h = page.height.toFloat()
                    val factor = min(2.0f, min(2048f / max(1f, w), 2700f / max(1f, h)))
                        .coerceAtLeast(0.1f)
                    val bmp = Bitmap.createBitmap(max(1, (w * factor).toInt()),
                        max(1, (h * factor).toInt()), Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    Triple(bmp, w, h)
                }
                runOnUiThread {
                    if (number != pageIndex) {
                        result.first.recycle()
                    } else {
                        pagePdfWidth = result.second
                        pagePdfHeight = result.third
                        pageView.showPage(result.first, result.second, result.third)
                        refreshEdits()
                        statusText.text = "$fileName • ${edits.size} change(s) • Page ${pageIndex + 1}"
                        updateButtons()
                    }
                }
            } catch (ex: Exception) {
                runOnUiThread { showMessage("Error displaying page: ${ex.message}") }
            }
        }
    }

    private fun refreshEdits() { pageView.marks = edits.filter { it.page == pageIndex } }

    private fun addEdit(edit: PdfMark) {
        edits.add(edit)
        undone.clear()
        refreshEdits()
        statusText.text = "$fileName • ${edits.size} change(s) • Save as to export"
    }

    private fun undo() {
        val last = edits.indexOfLast { it.page == pageIndex }
        if (last >= 0) {
            undone.add(edits.removeAt(last))
            refreshEdits()
            statusText.text = "Undid last change on this page"
        } else showMessage("Nothing to undo on this page")
    }

    private fun redo() {
        val last = undone.indexOfLast { it.page == pageIndex }
        if (last >= 0) {
            edits.add(undone.removeAt(last))
            refreshEdits()
            statusText.text = "Restored the edit on this page"
        } else showMessage("Nothing to redo on this page")
    }

    private fun showMoreMenu() {
        val choices = arrayOf(
            "New blank PDF", "Search document text", "Go to page",
            "Fill text form fields", "Share last saved PDF", "Pen and text color",
            "Pen thickness", "Print document", "Font matching help", "About and limitations"
        )
        AlertDialog.Builder(this).setTitle("PDF Studio tools")
            .setItems(choices) { _, chosen ->
                when (chosen) {
                    0 -> makeBlankPdf()
                    1 -> showSearchDialog()
                    2 -> showGoToDialog()
                    3 -> showFormFields()
                    4 -> shareLastSaved()
                    5 -> chooseColor()
                    6 -> chooseThickness()
                    7 -> printCurrentDocument()
                    8 -> AlertDialog.Builder(this).setTitle("Font matching")
                        .setMessage("Select Edit text, tap text in a searchable PDF, and the font assistant " +
                            "will read its font name and suggest a legal open-source match. " +
                            "Choose Get matched font to download it from Google Fonts. " +
                            "Scanned pages need OCR. Edits are visual overlays, not secure removal.")
                        .setPositiveButton("OK", null).show()
                    9 -> AlertDialog.Builder(this).setTitle("About PDF Studio")
                        .setMessage("Offline PDF reading, notes, ink, highlights, handwriting, and text-form filling. " +
                            "Drawn signatures are not verified digital signatures. Cover is not secure redaction. " +
                            "Existing PDF text replacement is visual only and not secure redaction; " +
                            "text overlay and font matching are approximate. Some rotated, encrypted, or complex PDFs may be unsupported.")
                        .setPositiveButton("OK", null).show()
                }
            }.show()
    }

    private fun chooseColor() {
        val labels = arrayOf("Dark slate", "Blue", "Red", "Green", "Purple")
        val colors = intArrayOf(
            Color.rgb(15, 23, 42), Color.rgb(29, 78, 216),
            Color.rgb(185, 28, 28), Color.rgb(21, 128, 61), Color.rgb(126, 34, 206)
        )
        val current = colors.indexOf(pageView.penColor).coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle("Drawing / text color")
            .setSingleChoiceItems(labels, current) { dialog, which ->
                pageView.penColor = colors[which]
                statusText.text = "Color changed to ${labels[which]}"
                dialog.dismiss()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun chooseThickness() {
        val labels = arrayOf("Fine · 1.5 pt", "Standard · 2.1 pt", "Medium · 4 pt", "Bold · 7 pt")
        val values = floatArrayOf(1.5f, 2.1f, 4f, 7f)
        AlertDialog.Builder(this).setTitle("Pen thickness")
            .setSingleChoiceItems(labels, 1) { dialog, which ->
                pageView.penWidth = values[which]
                statusText.text = "Pen width: ${labels[which]}"
                dialog.dismiss()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showGoToDialog() {
        if (!ensureOpen()) return
        val entry = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("${pageIndex + 1}")
            selectAll()
        }
        AlertDialog.Builder(this).setTitle("Go to page (1–$pageCount)")
            .setView(entry).setPositiveButton("Go") { _, _ ->
                val number = entry.text.toString().toIntOrNull()
                if (number != null && number in 1..pageCount) selectPage(number - 1)
                else showMessage("Enter a page between 1 and $pageCount")
            }.setNegativeButton("Cancel", null).show()
    }

    private fun showSearchDialog() {
        if (!ensureOpen()) return
        val entry = EditText(this).apply {
            hint = "Word or phrase"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }
        AlertDialog.Builder(this).setTitle("Find text in PDF")
            .setView(entry).setPositiveButton("Search") { _, _ ->
                val query = entry.text.toString().trim()
                if (query.isNotEmpty()) searchPages(query)
            }.setNegativeButton("Cancel", null).show()
    }

    private fun searchPages(query: String) {
        val source = originalFile ?: return
        statusText.text = "Searching for: $query…"
        io.execute {
            try {
                val pages = mutableListOf<Int>()
                PDDocument.load(source).use { doc ->
                    val stripper = PDFTextStripper()
                    for (number in 1..doc.numberOfPages) {
                        stripper.startPage = number
                        stripper.endPage = number
                        if (stripper.getText(doc).contains(query, ignoreCase = true)) pages.add(number)
                    }
                }
                runOnUiThread {
                    statusText.text = "Found '$query' on ${pages.size} page(s)"
                    if (pages.isEmpty()) showMessage("No searchable text found. Scanned PDFs may need OCR.")
                    else AlertDialog.Builder(this).setTitle("Matches for '$query'")
                        .setItems(pages.map { "Page $it" }.toTypedArray()) { _, index ->
                            selectPage(pages[index] - 1)
                        }.setNegativeButton("Close", null).show()
                }
            } catch (ex: Exception) {
                runOnUiThread { showMessage("Search failed: ${ex.message}") }
            }
        }
    }

    private data class FormFieldInfo(val name: String, val value: String)

    private fun showFormFields() {
        val source = originalFile
        if (source == null || !ensureOpen()) return
        statusText.text = "Reading form fields…"
        io.execute {
            try {
                val fields = PDDocument.load(source).use { doc ->
                    val result = mutableListOf<FormFieldInfo>()
                    doc.documentCatalog.acroForm?.fieldTree?.forEach { field ->
                        if (field is PDTextField) {
                            val name = field.fullyQualifiedName
                            if (!name.isNullOrBlank()) result.add(FormFieldInfo(name, field.valueAsString))
                        }
                    }
                    result
                }
                runOnUiThread {
                    statusText.text = "${fields.size} editable text form field(s)"
                    if (fields.isEmpty()) showMessage("No supported text form fields in this PDF")
                    else AlertDialog.Builder(this).setTitle("Edit a PDF form field")
                        .setItems(fields.map { it.name }.toTypedArray()) { _, index ->
                            val selected = fields[index]
                            val input = EditText(this).apply {
                                setText(formValues[selected.name] ?: selected.value)
                                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                            }
                            AlertDialog.Builder(this).setTitle(selected.name)
                                .setView(input).setPositiveButton("Apply") { _, _ ->
                                    formValues[selected.name] = input.text.toString()
                                    statusText.text = "Form updated. Save as to export."
                                }.setNegativeButton("Cancel", null).show()
                        }.setNegativeButton("Close", null).show()
                }
            } catch (ex: Exception) {
                runOnUiThread { showMessage("Could not read form fields: ${ex.message}") }
            }
        }
    }

    private fun shareLastSaved() {
        val uri = lastSavedUri
        if (uri == null) {
            showMessage("Use Save as first, then Share")
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share PDF"))
    }

    /** The font assistant runs completely on-device until the user explicitly requests a font. */
    private fun prepareTextEdit() {
        val source = originalFile
        if (source == null || !ensureOpen()) return
        val selectedPage = pageIndex
        if (textHitsPage == selectedPage) {
            setTool(EditorTool.EDIT, "Tap any searchable text to replace it visually")
            return
        }
        statusText.text = "Inspecting selectable text and fonts…"
        io.execute {
            try {
                val found = PdfTextInspector.inspectPage(source, selectedPage)
                runOnUiThread {
                    if (pageIndex != selectedPage) return@runOnUiThread
                    textHitsPage = selectedPage
                    textHits = found
                    if (found.isEmpty()) {
                        statusText.text = "No editable text found (scans need OCR; rotated text unsupported)"
                        showMessage("No horizontal searchable text on this page")
                    } else setTool(EditorTool.EDIT, "${found.size} text segment(s): tap words to edit")
                }
            } catch (e: Exception) {
                runOnUiThread { showMessage("Text inspection failed: ${e.message}") }
            }
        }
    }

    private fun selectExistingText(x: Float, y: Float) {
        if (textHitsPage != pageIndex) { prepareTextEdit(); return }
        val hit = textHits.firstOrNull { candidate ->
            x >= candidate.x - 4f && x <= candidate.x + candidate.width + 4f &&
                y >= candidate.y - 4f && y <= candidate.y + candidate.height + 4f
        }
        if (hit == null) {
            showMessage("Tap directly on a word or text line")
            return
        }
        showExistingTextDialog(hit)
    }

    private fun showExistingTextDialog(hit: PdfTextHit, initial: String = hit.text) {
        val suggestion = FontMatchAssistant.suggest(hit.fontName)
        val cachedFont = FontMatchAssistant.cached(this, suggestion.suggested)
        val input = EditText(this).apply {
            setText(initial)
            selectAll()
            setSingleLine(false)
            minLines = 2
        }
        val details = TextView(this).apply {
            text = "Detected: ${hit.fontName} • ~${hit.fontSize.toInt()} pt\n" +
                "Suggested: ${suggestion.suggested} (${suggestion.description})\n" +
                (if (cachedFont != null) "Downloaded font ready" else "Font not installed; default fallback will be used") +
                "\nVisual replacement only. The original text is not removed."
            textSize = 13f
            setPadding(dp(4), dp(4), dp(4), dp(14))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
            addView(details)
            addView(input)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Edit existing text")
            .setView(panel)
            .setPositiveButton("Apply") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isEmpty()) { showMessage("Empty text isn't supported; use Cover instead"); return@setPositiveButton }
                addEdit(PdfMark.Replacement(pageIndex, hit.x, hit.y,
                    max(hit.width + 8f, text.length * hit.fontSize * 0.6f),
                    max(hit.height + 3f, hit.fontSize * 1.4f), hit.text,
                    text, hit.fontSize.coerceIn(6f, 72f), hit.fontName, cachedFont?.absolutePath))
                setTool(EditorTool.VIEW, "Text visually replaced. Save as to export")
            }
            .setNeutralButton("Get matched font", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            val typed = input.text.toString()
            dialog.dismiss()
            confirmFontDownload(hit, typed, suggestion)
        }
    }

    private fun confirmFontDownload(hit: PdfTextHit, initial: String, match: FontMatch) {
        if (FontMatchAssistant.cached(this, match.suggested) != null) {
            showExistingTextDialog(hit, initial)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Download ${match.suggested}?")
            .setMessage("${match.description}. A font file and its license will be downloaded " +
                "from the official Google Fonts repository. Your PDF is NOT uploaded. " +
                "Download only if you accept the font license.")
            .setPositiveButton("Download") { _, _ ->
                statusText.text = "Downloading open-source font…"
                io.execute {
                    try {
                        FontMatchAssistant.downloadOpenFont(applicationContext, match.suggested)
                        runOnUiThread {
                            statusText.text = "${match.suggested} installed. Tap Apply to replace text"
                            showExistingTextDialog(hit, initial)
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            showMessage("Font unavailable: ${e.message}")
                            showExistingTextDialog(hit, initial)
                        }
                    }
                }
            }
            .setNegativeButton("Use substitute", null)
            .show()
    }

    private fun printCurrentDocument() {
        val source = originalFile ?: return
        if (!ensureOpen()) return
        val snapshots = edits.toList()
        val formSnapshot = formValues.toMap()
        statusText.text = "Preparing PDF for Android printing…"
        io.execute {
            var temp: File? = null
            try {
                temp = File.createTempFile("pdfstudio_print_", ".pdf", cacheDir)
                temp.outputStream().use { out ->
                    PdfExporter.save(source, out, snapshots, formSnapshot)
                }
                val ready = requireNotNull(temp)
                runOnUiThread {
                    try {
                        PdfPrinter.print(this, ready, fileName, pageCount)
                        statusText.text = "Android print dialog opened"
                    } catch (e: Exception) {
                        ready.delete()
                        showMessage("Unable to print: ${e.message}")
                    }
                }
                temp = null
            } catch (e: Exception) {
                temp?.delete()
                runOnUiThread { showMessage("Cannot prepare print file: ${e.message}") }
            }
        }
    }

    private fun askForText() {
        if (!ensureOpen()) return
        val textInput = EditText(this).apply {
            hint = "Enter text to add"
            minLines = 2
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val sizeInput = EditText(this).apply {
            hint = "Font size in points"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("18")
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(2))
            addView(textInput)
            addView(sizeInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Add text")
            .setView(form)
            .setPositiveButton("Place on page") { _, _ ->
                val value = textInput.text.toString().trim()
                if (value.isEmpty()) { showMessage("Please type some text"); return@setPositiveButton }
                val size = (sizeInput.text.toString().toFloatOrNull() ?: 18f).coerceIn(8f, 48f)
                pendingText = value to size
                setTool(EditorTool.TEXT, "Tap the PDF where your new text should appear")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun captureSignature() {
        if (!ensureOpen()) return
        val pad = SignaturePad(this)
        val frame = LinearLayout(this).apply {
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(pad, LinearLayout.LayoutParams(-1, dp(190)))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Draw your signature")
            .setMessage("Sign with your finger, then tap Place")
            .setView(frame)
            .setPositiveButton("Place") { _, _ ->
                val strokes = pad.signature()
                if (strokes.isEmpty()) { showMessage("Draw a signature first"); return@setPositiveButton }
                pendingSignature = strokes
                setTool(EditorTool.SIGN, "Tap the PDF where the signature should appear")
            }
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Clear", null)
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { pad.reset() }
    }

    private fun placeItem(x: Float, y: Float) {
        when (pageView.tool) {
            EditorTool.TEXT -> pendingText?.let { (text, size) ->
                addEdit(PdfMark.Text(pageIndex, x, y, text, size, pageView.penColor))
                pendingText = null
                setTool(EditorTool.VIEW, "Text added. Tap Save as to export the PDF")
            }
            EditorTool.SIGN -> pendingSignature?.let { strokes ->
                val w = min(pagePdfWidth * 0.42f, 250f)
                val h = w * 0.40f
                addEdit(PdfMark.Signature(pageIndex, x.coerceAtMost(max(0f, pagePdfWidth - w)),
                    y.coerceAtMost(max(0f, pagePdfHeight - h)), w, h, strokes))
                pendingSignature = null
                setTool(EditorTool.VIEW, "Signature placed. Tap Save as to export the PDF")
            }
            else -> Unit
        }
    }

    private fun writePdf(uri: Uri) {
        val source = originalFile ?: return
        val snapshot = edits.toList()
        val formsSnapshot = formValues.toMap()
        statusText.text = "Saving PDF…"
        io.execute {
            try {
                contentResolver.openOutputStream(uri, "w")?.use { output ->
                    PdfExporter.save(source, output, snapshot, formsSnapshot)
                } ?: error("Could not write to the selected destination")
                runOnUiThread {
                    lastSavedUri = uri
                    statusText.text = "Saved ${snapshot.size} markup(s), ${formsSnapshot.size} field(s)"
                    showMessage("Saved PDF successfully")
                }
            } catch (ex: Exception) {
                runOnUiThread {
                    statusText.text = "Saving failed"
                    showMessage(ex.message ?: "Could not save the PDF")
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        io.execute {
            try { renderer?.close() } catch (_: Exception) { }
            try { rendererFd?.close() } catch (_: Exception) { }
            try { originalFile?.delete() } catch (_: Exception) { }
        }
        io.shutdown()
    }

    companion object {
        private const val REQUEST_OPEN = 2001
        private const val REQUEST_SAVE = 2002
    }
}
