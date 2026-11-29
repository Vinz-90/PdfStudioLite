# PDF Studio v0.5 — Editable overlays + fixed dock (beta)

This package updates **v0.4 source**. It is **not** a compiled or tested APK.

## What's corrected

- Added a fixed bottom five-action dock: **View**, **Select**, **+ Text**, **Sign**, **More**, without `HorizontalScrollView`. The top header displays `PDF Studio v0.5` to identify the installed version.
- Placed text is now selectable: choose **Select**, tap the text to edit its wording or font size or remove it, and **drag** the selected text to move it. The selected object has a blue outline.
- Text replacements can also be tapped, modified, deleted, or dragged. Moving replacement text **does not move the covering box** for original text.
- Placed signature marks can be dragged or deleted without affecting saved signature templates.
- Undo and Redo restore full annotation states, including edits and moves.
- Added a best-effort **More → Align source cover** action when the PDF's unusual text geometry leaves parts of the original visible. This changes the cover box, not replacement text. It may also cover nearby content, so use Undo if needed.
- Retained search highlights with Next/Previous, sharing edited copies, printing, handwritten signatures, and optional open-license font downloading.

## Limitations / security

- **This is visual replacement, not true removal of PDF text streams.** Covered text may still be recoverable when copied, searched, or extracted from the PDF. Never use for redaction of sensitive data.
- Scanned PDFs still need OCR to locate original text. Non-horizontal or unusual PDF glyphs may require manual correction; exact font reproduction is not guaranteed.
- The tool edits the in-memory annotations over the original PDF. Save or Share to export a new copy. Previously exported files are not automatically updated.
- No APK was compiled or tested in this environment. Compile in GitHub Actions and test on an emulator with your sample PDF.

## Simple test

1. Confirm the top bar shows **PDF Studio v0.5**. If not, install the newly generated APK.
2. Open a PDF and select **+ Text**, enter `HELLO`, then tap the page.
3. Tap the resulting text; edit to `HELLO AGAIN` and apply. Drag it somewhere else.
4. Choose **Select**, tap an original word to replace it, then tap or drag the replacement. Verify original is covered and exported PDF still shows the edit.
5. If the original is still visible, select the replacement and try **More → Align source cover**. Provide the problem PDF if further geometry correction is needed.
6. Save or Share; open the exported PDF in an independent reader.
