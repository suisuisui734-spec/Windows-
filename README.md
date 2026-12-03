# WinCore — Mobile PC Container & x86 Win32 Emulator

WinCore adalah aplikasi emulator PC Android (terinspirasi Winlator) yang dilengkapi mesin **CPU x86-32 (IA-32)**, **Loader PE32**, dan **Runtime Win32 API (KERNEL32, USER32, GDI32, WINMM, MSVCRT)** untuk menjalankan biner `.exe` Win32/GDI langsung di perangkat mobile, lengkap dengan manajemen kontainer Wine/Box64/DXVK, penganalisis header PE, editor kontrol sentuh virtual, dan profiler perangkat keras real-time.

## Build APK Otomatis via GitHub Actions

Repository ini sudah menyertakan workflow `.github/workflows/build-apk.yml`:

1. Push proyek ini ke branch `main` atau `master` di GitHub (atau buka tab **Actions -> Build WinCore Android APK -> Run workflow**).
2. GitHub Actions akan otomatis menjalankan `testDebugUnitTest` dan `assembleDebug`.
3. Unduh file `.apk` siap pasang dari bagian **Artifacts -> `WinCore-debug-apk`** pada hasil workflow.

### Build Release APK (Opsional)
Jika ingin menghasilkan Release APK bertanda tangan sendiri, tambahkan 3 GitHub Repository Secrets berikut:
- `KEYSTORE_BASE64`: Isi file `.jks` (alias `upload`) dalam format Base64.
- `STORE_PASSWORD`: Password keystore.
- `KEY_PASSWORD`: Password key alias `upload`.

## Build Lokal
```bash
chmod +x gradlew
./gradlew assembleDebug
```
APK hasil build berada di `app/build/outputs/apk/debug/app-debug.apk`.
