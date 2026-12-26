# BlinkScroll

Utilitas auto-scroll Android berbasis Kotlin, Jetpack Compose (Material 3), CameraX, dan MediaPipe Face Landmarker.

## Build Otomatis (GitHub Actions)

Workflow `.github/workflows/build-apk.yml` akan otomatis:
1. Mengunduh model `face_landmarker.task` ke `app/src/main/assets/` jika belum tersedia.
2. Menyiapkan Gradle wrapper 8.9 (jika belum ada di repository).
3. Menjalankan `./gradlew assembleDebug`.
4. Mengunggah `app-debug.apk` sebagai artifact (`blinkscroll-debug-apk`).

## Push ke GitHub

```bash
git remote add origin https://github.com/<USERNAME>/<REPO>.git
git push -u origin main
```
