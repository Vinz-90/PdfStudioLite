# PDF Studio for Android — v0.4 beta source

An Android PDF reader and visual annotator written in Kotlin with Android `PdfRenderer` and PdfBox-Android. The project includes a GitHub Actions workflow that **can build** a debug APK. No compiled APK is included in this source archive; source compilation and real-device testing remain to be done.

## Features

- Open local PDF documents with Android's document picker, page navigation, pinch zoom and panning.
- Add text, handwritten ink, highlights, visual covers and handwritten signatures.
- Tap searchable individual words to visually replace them in their original on-page position. Best-effort font detection with optional open-license font download (no PDF upload).
- Search for matching text and highlight each found occurrence on-screen, with Previous / Next / close controls. The active hit is outlined and brought into view.
- Use a fixed, non-scrolling 5-mode toolbar; other tools are in the Tools menu.
- Sign with a new handwritten signature or reuse any saved template. Store up to 12 templates in app-private preferences; delete them via Tools.
- Save a PDF copy that includes edits, print the edited PDF, or **Share** an automatically exported copy with edits (no prior save required).
- Open blank PDFs and fill basic text AcroForm fields.

## Building your APK

Read [BUILD_APK.md](BUILD_APK.md). The workflow is at `.github/workflows/android.yml` and produces an artifact named `PDF-Studio-Android-APK` containing `app-debug.apk` after a successful GitHub Actions run.

This is **not** an official Adobe product. Build requirements: Android SDK 35, Java 17, Gradle 8.11.1; project uses Android Gradle Plugin 8.9.2, Kotlin 2.1.20. Minimum supported Android is 6.0 (API 23).

## Warning about PDF text and privacy

**Edit text and Cover are visual overlays, not true deletion/redaction.** The original words remain under the added white rectangle, and may remain searchable and extractable. Do not use them to remove passwords, financial records, ID numbers or other sensitive text. The app does not implement OCR for scanned pages, a full PDF content-stream text editor, or certified digital signatures. Font mapping and text geometry may be imperfect in complex files. Search highlighters are UI-only and are not included in the export.

PDF files stay on the device unless you choose to share them. Optionally downloaded fonts use an external network connection only with your consent. Handwritten signature templates are stored privately on the device and can be deleted from Tools.

## Source map

- `MainActivity.kt` — UI, PDF opening, editing, searching, signatures, save/print/share.
- `PdfPageView.kt` — page preview, gestures, editable marks, temporary search highlights.
- `PdfTextInspector.kt` — searchable word and match geometry.
- `PdfMark.kt` — editable overlay models.
- `PdfExporter.kt` — exports all edits into a PDF copy.
- `SignatureLibrary.kt` — locally saved signatures.
- `FontMatchAssistant.kt` — best-effort font suggestions and consented downloads.
- `PdfPrinter.kt` — Android printing.
- `app/src/main/res/xml/shared_file_paths.xml` — narrowed secure share cache path.
- `.github/workflows/android.yml` — automated debug APK build.

See [WHAT_IS_NEW_v0.4.md](WHAT_IS_NEW_v0.4.md) for a full feature description and manual testing checklist.
