# PDF Studio 0.3 — font assistant + print

New prototype tools:

- **Edit text**: extract horizontal searchable text using PDFBox, tap a line or phrase and type replacement. PDF font metadata supplies a font family name and approximate point size.
- **Get matched font**: suggestion based on detected name; you explicitly approve a download of a TTF and its license from Google Fonts official GitHub repository. If exact font isn't in the open library, a visible substitute is proposed.
- **Print document**: prepares a PDF with all unsaved edits, then invokes the Android system print dialog.

**Important limitations:** This is an on-device, rule-based font matching assistant, **not a cloud AI model**. Scanned pages require OCR (not included). Font replacement draws a visible white box plus new text over the existing content; the old text **remains extractable**. Never use this to redact sensitive information. Complex fonts, rotations, layouts and line wrapping can misalign. No compiled APK is included; build with GitHub Actions.

**Upgrade in your existing GitHub repository:** extract this ZIP, upload the *contents* of `PdfStudioLite` to the repository root, confirm that new `.kt` files appear under `app/src/main/java/com/example/pdfstudiolite/`, and commit. The included workflow uses `android-actions/setup-android@v4` and builds the `PDF-Studio-Android-APK` artifact. Then test Text and Print on the emulator.
