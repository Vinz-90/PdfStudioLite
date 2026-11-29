# PDF Studio v0.4 beta — What changed

This is an **uncompiled source beta**. GitHub Actions (or Android Studio) must build the APK; it still needs a real emulator/device regression test.

## Fixes and features

1. **Text replacement location:** Existing word selection now works on individual word geometry instead of whole text runs. Text is drawn on the original PDF text baseline, clipped to the original word box, and fitted to that box when longer. Re-editing the same word replaces its previous overlay instead of stacking an additional copy. The on-screen preview and exported copy use the same baseline/box.
2. **Interactive find:** Tools → Find opens a search. All returned occurrences on the current page are highlighted; the active one has an orange outline. A fixed search bar shows `1 / N`, ‹ previous, › next and × close. Switching between matches navigates across pages and zooms/pans to the selected occurrence. Search highlighting is a view-only overlay and is not saved into the PDF.
3. **Toolbar redesign:** No horizontal scroller. Header: Open, Save, Share. Main five-button toolbar: View, Edit, Text, Sign, Tools. Tools has drawing, highlighting, cover, search, undo/redo, zoom, print, form fields, and other advanced actions.
4. **Share edited PDF:** Share now makes a fresh exported PDF including all current annotations, text replacements, signatures and form values, even without previously pressing Save. The file is shared through Android's content URI with temporary read permission; there is no broad storage permission or direct `file://` URI.
5. **Reusable signatures:** Draw new or select a previously saved handwritten signature. The “save to reuse” checkbox is on by default. Up to 12 saved signature templates are kept in app-private preferences; Tools → Saved signatures allows deletion. Saving a signature template is optional. These are not cryptographically certified digital signatures.
6. **Version:** `0.4-beta` / `versionCode 4` (upgrade installs over `com.example.pdfstudiolite` when signed with the same signing key).

## Important limitations

- Existing text is **hidden visually**, not deleted from the original PDF content stream. Do not use Edit or Cover to redact sensitive information; the original text may still be extracted or found by another viewer.
- Font matching is best-effort. Long replacement strings are shrunk to fit the original box. Some fonts, rotations, shapes, multi-line spans, scans, and complex PDF layouts are unsupported or may not align exactly.
- PDF search requires a searchable text layer; search in this beta works within PDFBox text segments and may miss phrases split across chunks or layout boundaries. At most 2000 occurrences are shown.
- Reusable handwritten signatures are stored locally and are not certificate-backed electronic signatures.
- Shared PDF exports remain temporarily in private app cache; Android may remove cached files later. Save as for permanent archival.

## Manual regression checklist after building

- Open a one-page and a multiple-page searchable PDF.
- Edit a short word and verify the original is **not visibly duplicated** in the preview or exported PDF; re-edit it and verify no second overlay is stacked.
- Search a repeated word (several times on one page and on multiple pages), navigate 1/N using both arrows, close and verify search highlight disappears without adding a permanent annotation.
- Use View, Edit, Text, Sign, Tools on a narrow phone in portrait and landscape; check none requires sideways toolbar scrolling.
- Place a signature, use Sign to select the saved template, place it again on another page/document; delete a template and verify it no longer appears in the library.
- Make an unsaved text edit plus signature, tap Share, open the shared PDF in another viewer and check all visual edits appear. Save as then reopen a copy.
- Print the edited PDF. Check that printing uses the same exported edits.

## Building

Upload the *contents* of `PdfStudioLite/` to the root of your existing GitHub repository, including `.github/workflows/android.yml`. The workflow runs on push to main and produces the `PDF-Studio-Android-APK` artifact on success. See `BUILD_APK.md`.
