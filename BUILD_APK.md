# Build and install PDF Studio v0.4 Android beta

## From your existing GitHub repository

1. Extract `PDF_Studio_Android_v0.4_Source.zip` on your computer. **Open the `PdfStudioLite` folder inside it.** Upload its *contents* into the **root** of your existing repository (the same place you have `app/`, `build.gradle.kts`, `settings.gradle.kts`). Preserve directories and replace old copies when GitHub asks. Do **not** upload the outer `PdfStudioLite` folder as a nested folder. Ensure the new `SignatureLibrary.kt`, `PdfTextInspector.kt`, `MainActivity.kt`, and `shared_file_paths.xml` have been uploaded.
2. Ensure `.github/workflows/android.yml` is updated to the version in this project. If you also have an obsolete `.github/workflows/build-android-apk.yml`, remove the duplicate to avoid two workflow runs.
3. Commit the new files to `main`. The workflow will run automatically, or go to **Actions → Build Android test APK → Run workflow**.
4. Open the new run. **If green/successful**, scroll to **Artifacts → PDF-Studio-Android-APK**, download and unzip it.
5. Install `app-debug.apk` on an Android emulator (drag the file onto the emulator), or install it on a phone and permit installation from the selected file manager when Android prompts. This is a **test debug build**, not a Play Store release.

**Important:** The debug APK may not install over an older copy signed with a *different* signing key (for example one built in Android Studio and another built on GitHub). In that case, uninstall the old app first **after saving all edited PDFs and noting saved signatures**. Uninstalling removes local app data, including reusable signature templates.

## Using Android Studio

Open `PdfStudioLite/` as a project, sync Gradle, select a device or emulator, and choose **Build → Build APK(s)** or run the `app` configuration. Android Studio needs Android SDK 35 and Java 17. The generated debug APK is normally `app/build/outputs/apk/debug/app-debug.apk`.

## If the build fails

Open the failed GitHub Actions run → `Build debug APK` job → expand the **first red step** and copy the actual error lines. Screenshots of the final failure lines also help. Don't change Java/Gradle versions arbitrarily; use the provided workflow until the first error is diagnosed.

## Recommended v0.4 phone tests

Refer to `WHAT_IS_NEW_v0.4.md` for the detailed manual testing checklist: in-place replacement, multi-occurrence search highlighting, fixed toolbar, export/share of unsaved edits, reusable signature creation/selection/deletion and printing.
