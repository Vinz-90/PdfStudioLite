# PDF Studio for Android — v0.5 beta source

A native offline-capable PDF reader and visual editor written in Kotlin. This Android Studio / GitHub Actions project includes source code, **not** a prebuilt APK.

## Features

Open, read, zoom, navigate, search/highlight individual PDF matches, add editable/drag-and-drop text, visually replace original searchable text, move replacement text independently of the source cover, fill PDF text form fields, highlight, cover, draw, save/share an edited copy, Android print dialog, saved/reusable hand-drawn signatures, plus optional permissioned downloads of open-license font substitutes.

The main bottom tool dock is fixed, with no sideways scrolling. The header reads **PDF Studio v0.5** so you can check which APK is actually installed.

**This is not a true content-stream editor or secure redactor.** The text under a white cover still exists in the PDF. Signatures are visual drawings, not cryptographically verified digital signatures. Scanned text requires OCR (not included). Exact font/layout matching varies per PDF.

## Get an APK

The `.github/workflows/android.yml` builds a debug APK in GitHub Actions. On your repository: upload the **contents** of this project's `PdfStudioLite` folder to the repository root (not an extra nested folder); commit to `main`; go to **Actions → Build Android test APK → latest run → Artifacts → PDF-Studio-Android-APK**. Extract `app-debug.apk`. See `BUILD_APK.md` for detailed notes.

To verify you upgraded successfully, launch the APK and confirm **PDF Studio v0.5** appears in its header. If an older app is still open, check the package/version in Android Settings.

See `WHAT_IS_NEW_v0.5.md` for test steps.
