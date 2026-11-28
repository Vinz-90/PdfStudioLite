# Build a testable Android APK

**This project is source code, not a compiled APK.** The supplied workflow can build a debug APK using GitHub Actions; Android Studio works too. No paid cloud build service is required for public repositories, although GitHub usage limits/availability may apply.

## Option A — GitHub Actions (no Android Studio)

1. Sign into https://github.com and create a new repository.
2. Upload the *contents* of this `PdfStudioLite` folder into the repository root. Preserve the `.github/workflows/build-android-apk.yml` file and the `app/` directory. A Git-capable file manager or computer may be needed to upload nested folders.
3. Open **Actions → Build Android test APK → Run workflow** on GitHub (or push source to your `main` branch).
4. After the workflow **succeeds**, open the run and download the **PDF-Studio-Android-APK** artifact. Extract the archive; the APK inside is `app-debug.apk`.
5. On your Android phone, open the APK and allow installation from that source when Android asks. On some phones this is under **Settings → Apps → Special app access → Install unknown apps**. Disable that permission again afterward if you prefer.

**Important:** The Android test APK is unsigned with a production publishing key. The Gradle debug build uses an automatically generated **debug signing key**, suitable only for personal testing. Never distribute a debug APK as a production release.

## Option B — Android Studio

1. Install Android Studio and Android SDK Platform 35 on a computer.
2. Open the project directory; use Java 17.
3. Sync dependencies and run `:app:assembleDebug`. Required: Android Gradle Plugin 8.9.2, Gradle 8.11.1, Kotlin 2.1.20.
4. Install `app/build/outputs/apk/debug/app-debug.apk` on your Android phone.

The repository does not bundle a Gradle wrapper JAR; the GitHub workflow installs the correct Gradle version automatically.

## Smoke test on phone

1. Tap **More → New blank PDF**. Add Text and place it. Draw with Pen, add Highlight, and Sign.
2. Tap **Save as** and save a new PDF using Android's file picker.
3. Open the saved PDF and check the placement of each mark; test sharing via **More → Share last saved PDF** immediately after saving.
4. Open an existing searchable PDF. Use **More → Search document text** and **More → Go to page**.
5. Try a PDF containing *text* AcroForm fields using **More → Fill text form fields**. Other form controls are not supported.

## Limitations

- This is an **untested beta**, not feature-parity with Adobe Acrobat. It has not been compiled or run by the author in this environment.
- Handwritten image signatures are **not** certificate-backed digital signatures. The app does not verify signatory identity.
- Cover/whiteout is **not secure redaction**: covered content remains inside the PDF and may be extractable. Do not use to redact secrets.
- Added text is rasterized and not searchable; existing text cannot be selected and rewritten in place.
- Password-protected PDFs, malformed PDFs, complex crop/rotation settings, special fonts, and some AcroForms may fail or render inaccurately.
- Search scans original selectable PDF text, not scans/OCR and not freshly added text.
- Form filling is limited to PDF AcroForm text fields. New values become visible after saving and reopening.
- Works entirely on-device, with no document uploads and no internet permission. The build process requires internet access to download dependencies.

## Safety and privacy

The app uses the Android document picker and stores temporary working copies in its private cache. It does not request broad file storage or internet permissions. Documents are not uploaded by this app. For legally binding use or sensitive redaction, use a vetted and audited solution instead.
