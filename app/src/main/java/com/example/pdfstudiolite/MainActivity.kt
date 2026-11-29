package com.example.pdfstudiolite

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.graphics.drawable.GradientDrawable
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
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.abs

/** Offline PDF reader/editor MVP. No storage permission or network access is required. */
class MainActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val edits = mutableListOf<PdfMark>()
    // Whole-document edit history is needed to undo moving or modifying existing marks.
    private val undoHistory = ArrayDeque<List<PdfMark>>()
    private val redoHistory = ArrayDeque<List<PdfMark>>()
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
    private var searchMatches: List<PdfSearchMatch> = emptyList()
    private var searchIndex = -1
    private var searchQuery = ""
    private lateinit var searchBar: LinearLayout
    private lateinit var searchLabel: TextView
    private lateinit var pageView: PdfPageView
    private lateinit var statusText: TextView
    private lateinit var pageText: TextView
    private lateinit var previousButton: Button
    private lateinit var nextButton: Button
    private lateinit var saveButton: Button
    private lateinit var shareButton: Button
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
        minimumWidth = 0
        minWidth = 0
        setPadding(dp(6), 0, dp(6), 0)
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

        // Fixed-width compact top app bar and five evenly spaced edit modes.
        // No sideways-scrolling toolbar or invisible actions off-screen.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setBackgroundColor(Color.rgb(8, 47, 73))
        }
        val heading = TextView(this).apply {
            text = "PDF Studio v0.5"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        header.addView(heading, LinearLayout.LayoutParams(0, dp(46), 1f))
        fun topAction(button: Button) {
            button.textSize = 12f
            header.addView(button, LinearLayout.LayoutParams(dp(65), dp(42)))
        }
        topAction(newButton("Open") { openPdfPicker() })
        saveButton = newButton("Save") { savePdfPicker() }
        topAction(saveButton)
        shareButton = newButton("Share") { sharePdfWithEdits() }
        topAction(shareButton)
        root.addView(header)

        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(5), dp(4), dp(5))
            setBackgroundColor(Color.rgb(239, 246, 249))
        }
        fun tool(label: String, mode: EditorTool, action: () -> Unit) {
            val button = newButton(label, action).apply { textSize = 12f }
            toolButtons[mode] = button
            tools.addView(button, LinearLayout.LayoutParams(0, dp(44), 1f))
        }
        tool("View", EditorTool.VIEW) { setTool(EditorTool.VIEW, "Pinch to zoom or drag to pan") }
        tool("Select", EditorTool.EDIT) { prepareTextEdit() }
        tool("+ Text", EditorTool.TEXT) { askForText() }
        tool("Sign", EditorTool.SIGN) { captureSignature() }
        val toolsMore = newButton("More", ::showMoreMenu).apply { textSize = 12f }
        tools.addView(toolsMore, LinearLayout.LayoutParams(0, dp(44), 1f))
        // The dock is anchored BELOW the document; no horizontal scroll is used.
        statusText = TextView(this).apply {
            text = "Choose Open to select a PDF."
            textSize = 12f
            setTextColor(Color.rgb(51, 65, 85))
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        root.addView(statusText)

        searchBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(dp(8), dp(3), dp(8), dp(3))
            setBackgroundColor(Color.rgb(255, 247, 237))
        }
        searchLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.rgb(124, 45, 18))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        searchBar.addView(searchLabel, LinearLayout.LayoutParams(0, dp(42), 1f))
        fun searchButton(label: String, action: () -> Unit) {
            val button = newButton(label, action).apply { textSize = 16f }
            searchBar.addView(button, LinearLayout.LayoutParams(dp(42), dp(42)))
        }
        searchButton("‹") { moveSearch(-1) }
        searchButton("›") { moveSearch(1) }
        searchButton("×") { clearSearch() }
        root.addView(searchBar)

        pageView = PdfPageView(this).apply {
            onPlace = { x, y -> placeItem(x, y) }
            onSelectText = { x, y -> selectExistingText(x, y) }
            onSelectMark = { mark -> showMarkEditor(mark) }
            onMoveMark = { old, moved -> updateMark(old, moved, "Text moved. Tap to edit or drag again.") }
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
        root.addView(tools)
        updateButtons()
    }

    private fun updateButtons() {
        previousButton.isEnabled = pageCount > 0 && pageIndex > 0
        nextButton.isEnabled = pageCount > 0 && pageIndex < pageCount - 1
        saveButton.isEnabled = pageCount > 0
        shareButton.isEnabled = pageCount > 0
        pageText.text = if (pageCount == 0) "0 / 0" else "${pageIndex + 1} / $pageCount"
        toolButtons.forEach { (mode, button) ->
            val active = mode == pageView.tool
            button.setTextColor(if (active) Color.WHITE else Color.rgb(30, 41, 59))
            button.background = GradientDrawable().apply {
                setColor(if (active) Color.rgb(14, 116, 144) else Color.rgb(239, 246, 249))
                cornerRadius = dp(13).toFloat()
            }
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
            undoHistory.clear()
            redoHistory.clear()
            formValues.clear()
            lastSavedUri = null
            pendingText = null
            pendingSignature = null
            textHits = emptyList()
            textHitsPage = -1
            clearSearch()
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
        pageView.selectedMark = null
        // Select mode can operate on added text even when a page has no selectable original text.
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
                        updateSearchHighlights(focus = true)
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

    private fun saveUndoState() {
        if (undoHistory.size >= 60) undoHistory.removeFirst()
        undoHistory.addLast(edits.toList())
        redoHistory.clear()
    }

    private fun addEdit(edit: PdfMark) {
        saveUndoState()
        // Selecting the same source word twice must update it, never stack overlays.
        if (edit is PdfMark.Replacement) edits.removeAll { previous ->
            previous is PdfMark.Replacement && previous.page == edit.page &&
                abs(previous.x - edit.x) < 2f && abs(previous.y - edit.y) < 2f
        }
        edits.add(edit)
        refreshEdits()
        statusText.text = "$fileName • ${edits.size} change(s) • Save or Share to export"
    }

    private fun updateMark(old: PdfMark, modified: PdfMark, message: String) {
        val index = edits.indexOfFirst { it === old }
        if (index < 0 || old == modified) return
        saveUndoState()
        edits[index] = modified
        refreshEdits()
        pageView.selectedMark = modified
        statusText.text = message
    }

    private fun deleteMark(mark: PdfMark) {
        val index = edits.indexOfFirst { it === mark }
        if (index < 0) return
        saveUndoState()
        edits.removeAt(index)
        pageView.selectedMark = null
        refreshEdits()
        statusText.text = "Annotation deleted. Save or Share to export."
    }

    private fun undo() {
        if (undoHistory.isEmpty()) {
            showMessage("Nothing to undo")
            return
        }
        redoHistory.addLast(edits.toList())
        val previous = undoHistory.removeLast()
        edits.clear()
        edits.addAll(previous)
        pageView.selectedMark = null
        refreshEdits()
        statusText.text = "Undid last change"
    }

    private fun redo() {
        if (redoHistory.isEmpty()) {
            showMessage("Nothing to redo")
            return
        }
        undoHistory.addLast(edits.toList())
        val next = redoHistory.removeLast()
        edits.clear()
        edits.addAll(next)
        pageView.selectedMark = null
        refreshEdits()
        statusText.text = "Restored change"
    }

    /** All placed/modified marks can be selected again without creating another overlay. */
    private fun showMarkEditor(mark: PdfMark) {
        if (mark !is PdfMark.Text && mark !is PdfMark.Replacement) {
            if (mark is PdfMark.Signature) {
                AlertDialog.Builder(this).setTitle("Placed signature")
                    .setMessage("Drag the signature to move it, or delete this placement. Saved signature templates remain available.")
                    .setPositiveButton("OK", null)
                    .setNeutralButton("Delete") { _, _ -> deleteMark(mark) }
                    .show()
            }
            return
        }
        val currentText = if (mark is PdfMark.Text) mark.text else (mark as PdfMark.Replacement).newText
        val currentSize = if (mark is PdfMark.Text) mark.fontSize else (mark as PdfMark.Replacement).fontSize
        val input = EditText(this).apply {
            setText(currentText)
            selectAll()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val size = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(currentSize.toInt().toString())
            hint = "Font size (pt)"
        }
        val instructions = TextView(this).apply {
            text = "Change text and tap Apply. To move, close this dialog and drag the selected text directly on the PDF. " +
                (if (mark is PdfMark.Replacement) "The original text stays visually covered at its original location." else "")
            textSize = 13f
            setPadding(dp(3), dp(4), dp(3), dp(12))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(instructions)
            addView(input)
            addView(size)
        }
        AlertDialog.Builder(this)
            .setTitle(if (mark is PdfMark.Text) "Edit added text" else "Edit replacement text")
            .setView(panel)
            .setPositiveButton("Apply") { _, _ ->
                val content = input.text.toString().trim()
                if (content.isBlank()) { showMessage("Use Remove to delete this text"); return@setPositiveButton }
                val textSize = (size.text.toString().toFloatOrNull() ?: currentSize).coerceIn(5f, 96f)
                val updated = when (mark) {
                    is PdfMark.Text -> mark.copy(text = content, fontSize = textSize)
                    is PdfMark.Replacement -> mark.copy(newText = content.replace('\n', ' '), fontSize = textSize)
                    else -> mark
                }
                updateMark(mark, updated, "Text updated. Drag it to move or tap to edit again.")
            }
            .setNeutralButton("Remove") { _, _ -> deleteMark(mark) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showMoreMenu() {
        val choices = arrayOf(
            "Find text on page", "Draw with pen", "Highlight area", "Cover area (visual)",
            "Undo", "Redo", "Zoom in", "Zoom out", "Print PDF",
            "New blank PDF", "Go to page", "Fill text form fields",
            "Pen and text color", "Pen thickness", "Saved signatures",
            "Font matching help", "Align source cover (if text duplicates)", "About and limitations"
        )
        AlertDialog.Builder(this).setTitle("PDF Studio tools")
            .setItems(choices) { _, chosen ->
                when (chosen) {
                    0 -> showSearchDialog()
                    1 -> if (ensureOpen()) setTool(EditorTool.DRAW, "Draw on the PDF; set pen color/width in Tools")
                    2 -> if (ensureOpen()) setTool(EditorTool.HIGHLIGHT, "Drag over text to highlight it")
                    3 -> if (ensureOpen()) setTool(EditorTool.COVER, "Drag to cover visually; NOT secure redaction")
                    4 -> undo()
                    5 -> redo()
                    6 -> pageView.zoomBy(1.25f)
                    7 -> pageView.zoomBy(1f / 1.25f)
                    8 -> printCurrentDocument()
                    9 -> makeBlankPdf()
                    10 -> showGoToDialog()
                    11 -> showFormFields()
                    12 -> chooseColor()
                    13 -> chooseThickness()
                    14 -> manageSavedSignatures()
                    15 -> AlertDialog.Builder(this).setTitle("Font matching")
                        .setMessage("Choose Select, then tap a word in a searchable PDF and the font assistant " +
                            "will read font metadata and suggest a legal open-source match. " +
                            "A font is downloaded only with your consent. " +
                            "Scanned pages need OCR. Editing is a visual replacement, not secure removal.")
                        .setPositiveButton("OK", null).show()
                    16 -> alignSelectedSourceCover()
                    17 -> AlertDialog.Builder(this).setTitle("About PDF Studio")
                        .setMessage("PDF Studio v0.5: Select/drag editable annotations, visual text replacement, highlighting, drawing, handwritten signatures, printing, " +
                            "and exporting a shareable PDF with edits. Search results are temporary and are not exported. " +
                            "Original text remains in the PDF beneath visual replacements, so this is NOT secure " +
                            "redaction or true text-stream editing. Exact font geometry varies by PDF. " +
                            "Drawn signatures are not verified digital signatures. Scanned and rotated PDFs may be unsupported.")
                        .setPositiveButton("OK", null).show()
                }
            }.show()
    }

    /** Some PDF encodings report slightly inaccurate word geometry.
     * These controls move/extend only the source whiteout; replacement text is unaffected.
     */
    private fun alignSelectedSourceCover() {
        val replacement = pageView.selectedMark as? PdfMark.Replacement
        if (replacement == null) {
            showMessage("Select a replaced word first, then choose More → Align source cover")
            return
        }
        val options = arrayOf(
            "Extend white cover upward by 6 pt", "Extend white cover downward by 6 pt",
            "Move white cover up by 3 pt", "Move white cover down by 3 pt",
            "Widen white cover to the right by 6 pt", "Move white cover left by 3 pt"
        )
        AlertDialog.Builder(this).setTitle("Adjust original text cover")
            .setMessage("Use these controls only if an original word is still visible. Changes can hide nearby text. Undo reverses each adjustment.")
            .setItems(options) { _, choice ->
                val modified = when (choice) {
                    0 -> replacement.copy(
                        y = max(0f, replacement.y - 6f),
                        height = replacement.height + min(6f, replacement.y))
                    1 -> replacement.copy(height = replacement.height + 6f)
                    2 -> replacement.copy(y = max(0f, replacement.y - 3f))
                    3 -> replacement.copy(y = min(pagePdfHeight - 1f, replacement.y + 3f))
                    4 -> replacement.copy(width = replacement.width + 6f)
                    else -> replacement.copy(x = max(0f, replacement.x - 3f))
                }
                updateMark(replacement, modified, "Source cover adjusted. Check the preview; Undo if needed.")
            }
            .setNegativeButton("Cancel", null).show()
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
            setText(searchQuery)
            selectAll()
        }
        AlertDialog.Builder(this).setTitle("Find text in PDF")
            .setView(entry).setPositiveButton("Find") { _, _ ->
                val query = entry.text.toString().trim()
                if (query.isNotEmpty()) searchPages(query)
                else clearSearch()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun searchPages(query: String) {
        val source = originalFile ?: return
        statusText.text = "Finding every occurrence of '$query'…"
        io.execute {
            try {
                val found = PdfTextInspector.search(source, query)
                runOnUiThread {
                    if (originalFile != source) return@runOnUiThread
                    searchQuery = query
                    searchMatches = found
                    searchIndex = if (found.isNotEmpty()) 0 else -1
                    searchBar.visibility = if (found.isNotEmpty()) View.VISIBLE else View.GONE
                    searchLabel.text = if (found.isEmpty()) "No matches" else "'$query' · 1 / ${found.size}"
                    if (found.isEmpty()) {
                        pageView.searchHits = emptyList()
                        pageView.activeSearchHit = null
                        statusText.text = "No searchable matches for '$query'"
                        showMessage("No matches. Scanned pages need OCR.")
                    } else {
                        statusText.text = "Found ${found.size} occurrence(s). Use ‹ and › to move one by one."
                        jumpToSearchHit()
                    }
                }
            } catch (ex: Exception) {
                runOnUiThread { showMessage("Search failed: ${ex.message}") }
            }
        }
    }

    private fun moveSearch(direction: Int) {
        if (searchMatches.isEmpty()) return
        searchIndex = (searchIndex + direction + searchMatches.size) % searchMatches.size
        jumpToSearchHit()
    }

    private fun jumpToSearchHit() {
        val hit = searchMatches.getOrNull(searchIndex) ?: return
        searchLabel.text = "'$searchQuery' · ${searchIndex + 1} / ${searchMatches.size}"
        if (hit.page != pageIndex) selectPage(hit.page)
        else updateSearchHighlights(focus = true)
    }

    private fun updateSearchHighlights(focus: Boolean = false) {
        pageView.searchHits = searchMatches.filter { it.page == pageIndex }
        val chosen = searchMatches.getOrNull(searchIndex)?.takeIf { it.page == pageIndex }
        pageView.activeSearchHit = chosen
        if (focus && chosen != null) pageView.focusOnSearchMatch(chosen)
    }

    private fun clearSearch() {
        searchMatches = emptyList()
        searchIndex = -1
        searchQuery = ""
        if (::searchBar.isInitialized) searchBar.visibility = View.GONE
        if (::pageView.isInitialized) {
            pageView.searchHits = emptyList()
            pageView.activeSearchHit = null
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

    /** Always export a NEW copy with every current mark and form edit included. */
    private fun sharePdfWithEdits() {
        val source = originalFile ?: return
        if (!ensureOpen()) return
        val currentMarks = edits.toList()
        val currentForms = formValues.toMap()
        val shareStem = fileName.substringBeforeLast('.', fileName)
            .replace(Regex("[^A-Za-z0-9_-]"), "_").take(30).ifBlank { "document" }
        statusText.text = "Preparing edited PDF to share…"
        io.execute {
            try {
                val directory = File(cacheDir, "shared").apply { mkdirs() }
                val exported = File.createTempFile("${shareStem}_edited_", ".pdf", directory)
                try {
                    exported.outputStream().use { out ->
                        PdfExporter.save(source, out, currentMarks, currentForms)
                    }
                } catch (ex: Exception) {
                    exported.delete()
                    throw ex
                }
                val sharedUri = FileProvider.getUriForFile(
                    this, "$packageName.sharedfiles", exported)
                runOnUiThread {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, sharedUri)
                        clipData = ClipData.newUri(contentResolver, "Edited PDF", sharedUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    try {
                        startActivity(Intent.createChooser(intent, "Share edited PDF"))
                        statusText.text = "Sharing a PDF copy with ${currentMarks.size} edit(s) included"
                    } catch (ex: Exception) {
                        showMessage("Unable to share PDF: ${ex.message}")
                    }
                }
            } catch (ex: Exception) {
                runOnUiThread { showMessage("Export for sharing failed: ${ex.message}") }
            }
        }
    }

    /** The font assistant runs completely on-device until the user explicitly requests a font. */
    private fun prepareTextEdit() {
        val source = originalFile
        if (source == null || !ensureOpen()) return
        val selectedPage = pageIndex
        setTool(EditorTool.EDIT, "Tap to edit an annotation; drag it to move. Tap original PDF text to replace.")
        if (textHitsPage == selectedPage) {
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
                        statusText.text = "Select placed text to edit or drag. Original scanned text needs OCR."
                    } else statusText.text = "${found.size} original words found. Tap to replace; drag existing annotations."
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
        val sourceOverlay = edits.filterIsInstance<PdfMark.Replacement>().lastOrNull { edit ->
            edit.page == pageIndex && abs(edit.x - max(0f, hit.x - 1f)) < 2f &&
                abs(edit.y - max(0f, hit.y - 1f)) < 2f
        }
        if (sourceOverlay != null) {
            pageView.selectedMark = sourceOverlay
            showMarkEditor(sourceOverlay)
        } else showExistingTextDialog(hit)
    }

    private fun existingReplacement(hit: PdfTextHit): String? =
        edits.filterIsInstance<PdfMark.Replacement>().lastOrNull { edit ->
            edit.page == pageIndex && abs(edit.x - max(0f, hit.x - 1f)) < 2f &&
                abs(edit.y - max(0f, hit.y - 1f)) < 2f
        }?.newText

    private fun showExistingTextDialog(hit: PdfTextHit, initial: String = existingReplacement(hit) ?: hit.text) {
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
                val text = input.text.toString().trim().replace('\n', ' ')
                if (text.isEmpty()) { showMessage("Empty text isn't supported; use Cover instead"); return@setPositiveButton }
                val replacement = PdfMark.Replacement(pageIndex,
                    max(0f, hit.x - 1f), max(0f, hit.y - 1f),
                    hit.width + 2f, hit.height + 2f, hit.baselineY,
                    hit.text, text, hit.fontSize.coerceIn(6f, 72f), hit.fontName,
                    cachedFont?.absolutePath)
                addEdit(replacement)
                setTool(EditorTool.EDIT, "Tap replacement to change it; drag to move the new text")
                pageView.selectedMark = replacement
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
        val saved = SignatureLibrary.list(this)
        if (saved.isEmpty()) {
            drawNewSignature()
            return
        }
        val options = saved.map { "Use ${it.name}" } + "Draw a new signature"
        AlertDialog.Builder(this)
            .setTitle("Choose signature")
            .setItems(options.toTypedArray()) { _, which ->
                if (which == saved.size) drawNewSignature()
                else {
                    pendingSignature = saved[which].strokes
                    setTool(EditorTool.SIGN, "Tap anywhere on the PDF to place ${saved[which].name}")
                }
            }
            .setNeutralButton("Manage saved") { _, _ -> manageSavedSignatures() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun drawNewSignature() {
        val pad = SignaturePad(this)
        val remember = CheckBox(this).apply {
            text = "Save to reuse in other PDFs (only on this device)"
            isChecked = true
        }
        val frame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(pad, LinearLayout.LayoutParams(-1, dp(190)))
            addView(remember)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Draw new signature")
            .setMessage("Sign with your finger, then tap Place")
            .setView(frame)
            .setPositiveButton("Place") { _, _ ->
                val strokes = pad.signature()
                if (strokes.isEmpty()) { showMessage("Draw a signature first"); return@setPositiveButton }
                if (remember.isChecked) {
                    try { SignatureLibrary.add(this, strokes) }
                    catch (ex: Exception) { showMessage(ex.message ?: "Could not store signature") }
                }
                pendingSignature = strokes
                setTool(EditorTool.SIGN, "Tap the PDF to place the signature")
            }
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Clear", null)
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { pad.reset() }
    }

    private fun manageSavedSignatures() {
        val saved = SignatureLibrary.list(this)
        if (saved.isEmpty()) { showMessage("No saved signatures yet. Use Sign → Draw new."); return }
        AlertDialog.Builder(this).setTitle("Delete a saved signature")
            .setItems(saved.map { it.name }.toTypedArray()) { _, index ->
                AlertDialog.Builder(this).setTitle("Delete ${saved[index].name}?")
                    .setMessage("Only the stored template will be deleted. Signatures already placed in PDFs remain.")
                    .setPositiveButton("Delete") { _, _ ->
                        SignatureLibrary.remove(this, index)
                        showMessage("Saved signature deleted")
                    }.setNegativeButton("Keep", null).show()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun placeItem(x: Float, y: Float) {
        when (pageView.tool) {
            EditorTool.TEXT -> pendingText?.let { (text, size) ->
                val placed = PdfMark.Text(pageIndex, x, y, text, size, pageView.penColor)
                addEdit(placed)
                pendingText = null
                setTool(EditorTool.EDIT, "Text selected: tap to modify or drag to move")
                pageView.selectedMark = placed
            }
            EditorTool.SIGN -> pendingSignature?.let { strokes ->
                val w = min(pagePdfWidth * 0.42f, 250f)
                val h = w * 0.40f
                val placed = PdfMark.Signature(pageIndex, x.coerceAtMost(max(0f, pagePdfWidth - w)),
                    y.coerceAtMost(max(0f, pagePdfHeight - h)), w, h, strokes)
                addEdit(placed)
                pendingSignature = null
                setTool(EditorTool.EDIT, "Signature selected: drag to move; tap to delete placement")
                pageView.selectedMark = placed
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
