# NIDAN (निदान) — Android Kotlin / Jetpack Compose Starter

This project bundle was generated from your **NIDAN Wireframe Studio** review with your chosen accent (`Solar #FFD60A`) and full `WIREFRAME_DECISIONS.md`.

## Build the real APK in 2 minutes (GitHub Actions)
1. Unzip this folder and push it to a private GitHub repository:
   ```bash
   git init && git add . && git commit -m "chore: initial NIDAN Android project"
   gh repo create nidan-android --private --source=. --remote=origin --push
   ```
2. Open the **Actions** tab on GitHub — `Build NIDAN APK` runs automatically.
3. Download **`nidan-debug-apk`** from the workflow run artifacts.
4. Install on your Android phone via USB debugging:
   ```bash
   adb install app-debug.apk
   ```

## Or build locally in Android Studio
1. Open this unzipped folder in **Android Studio**.
2. Wait for Gradle Sync, plug in your phone with **USB Debugging** enabled, and press **Run**.
