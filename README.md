# PDF Studio for Android — beta source

A native, **privacy-first Android PDF reader and editor** built in Kotlin with Android `PdfRenderer` and PdfBox-Android. The source includes a GitHub Actions workflow to produce a **debug APK** that can be installed on a phone for testing.

**Important:** This distribution contains source code. No APK has been compiled or device-tested in the authoring environment. For the build, see [`BUILD_APK.md`](BUILD_APK.md). This is not an Adobe product or a complete replacement for Adobe Acrobat.

## Features in the beta (v0.3 prototype)

| Task | User interface | Notes |
|---|---|---|
| Read PDFs | Open; Previous / Next; pinch or +/- zoom | Uses Android file picker. One page at a time |
| Add text | Text → enter text & size → tap location | Color chosen in More; exported text is an image overlay |
| Sign | Sign → draw with finger → tap location | Visual handwritten signature only |
| Inspect existing fonts | Edit text → tap horizontal searchable text | Read source PDF font name & approximate point size |
| Replace existing text visually | Edit text → tap text → type replacement → Apply | Original text is still present underneath, **not true redaction** |
| Find and download open fonts | Edit text → Get matched font → confirm download | Downloads permitted Google Fonts TTF and license to private app storage; may be substitute, not exact font |
| Print current PDF | More → Print document | Includes current unsaved markup, invokes Android printing system |
| Ink annotations | Pen → draw with finger | Color and width controls in More |
| Highlight | Highlight → drag over area | Transparent overlay in exported PDF |
| Cover content | Cover → drag | **Not** secure redaction; original content can remain extractable |
| Undo / redo | Undo; Redo | Markup on the current page |
| Search existing text | More → Search document text | Searchable text PDFs; does not run OCR |
| Jump to a page | More → Go to page | 1-based page entry |
| Fill text form fields | More → Fill text form fields | Supports text AcroForm fields only; save to apply |
| Start a document | More → New blank PDF | One blank A4 page |
| Save / share | Save as; More → Share last saved PDF | Exports a new document; original is unchanged |

## How to build and test on your phone

See **[BUILD_APK.md](BUILD_APK.md)** for two approaches:

- **GitHub Actions:** Upload the source to a GitHub repository and run the included *Build Android test APK* workflow. Download the `PDF-Studio-Android-APK` artifact from the successful workflow run, extract it, then install `app-debug.apk` on your phone.
- **Android Studio:** Open the project, sync Gradle, then build `:app:assembleDebug`. The APK appears in `app/build/outputs/apk/debug/app-debug.apk`.

Build requirements: Java 17, Gradle 8.11.1, Android Gradle Plugin 8.9.2, Kotlin 2.1.20, and Android SDK Platform 35. Minimum Android version: **6.0 (API 23)**.

## Architecture

- `MainActivity.kt`: document picker, editing tools, saved output, searching and text form fields
- `PdfPageView.kt`: page preview, pinch-to-zoom, panning, overlay drawing and touch interactions
- `PdfMark.kt`: model for markups (text, ink, highlighting, whiteout, signature)
- `SignaturePad.kt`: normalized freehand signature capture
- `PdfTextInspector.kt`: extracts words, bounding boxes and fonts from horizontal searchable PDF text
- `FontMatchAssistant.kt`: local heuristic matcher and opt-in secure Google Fonts download plus license
- `PdfPrinter.kt`: Android system print job including current unsaved edits
- `PdfExporter.kt`: overlays markups on original PDF pages and writes text form fields
- `.github/workflows/build-android-apk.yml`: Android SDK setup, Gradle build, and downloadable debug APK artifact

The app requests **internet permission** only to fetch fonts at your request; it does not upload PDFs. No broad storage permission is requested. It imports files through Android's Storage Access Framework, keeps temporary working copies in app-private cache and writes edited files only where the user chooses.

## Known gaps and restrictions

This beta does **not** provide true in-place PDF text editing, accurate AI/vision-based font recognition, OCR, scanned text extraction, page deletion/reordering, full form control support, secure cryptographic signing, or secure redaction. Font matching is based on PDF metadata and simple aliases, **not a neural AI agent**. Only some open-license families have matching files; proprietary fonts cannot be downloaded without license. Fonts are drawn into the PDF as image overlays, and are not extractable as editable text. Some password-protected, rotated, cropped, damaged or unusually complex PDFs might fail to open or might misalign markups. Large files can use substantial memory. Text added as overlay is rasterized and not selectable as original PDF text.

Do **not** use Cover to hide confidential data, or a handwritten image signature as a substitute for a verified certificate-backed digital signature.

## Attribution

PdfBox-Android is maintained by Tom Roush and distributed under Apache License 2.0. Dependency: `com.tom-roush:pdfbox-android:2.0.27.0`. See the [upstream project](https://github.com/TomRoush/PdfBox-Android) for license and notices. This project is a custom sample implementation and is not affiliated with Adobe.
