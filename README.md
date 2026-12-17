# SRF SCANNER PRO V1.0 (Debug APK)

Proyek Android murni (Kotlin + CameraX + ML Kit Barcode + TextToSpeech `id-ID`) untuk **build otomatis via GitHub Actions**.

## Fitur Utama
- Tema Putih & Biru SRF (`#163788`).
- Filter Marketplace Scan Kirim (`Shopee`, `TikTok`, `Lazada`) dengan konfirmasi perubahan.
- Penyimpanan terisolasi: `srf_settings_prefs` (pengaturan) terpisah dari `srf_queue_db` (antrean/cache).
- Suara Scan Kirim normal: cukup menyebut nama ekspedisi saja (`je en te`, `je en`, `es pe eks`, `leks`) tanpa kata "ok" atau "berhasil".

## Cara Build APK di GitHub Actions
1. Ekstrak folder ini lalu upload/push ke repository GitHub baru (misal `srf-scanner-pro`).
2. Buka tab **Actions** di GitHub.
3. Jalankan workflow **Build SRF SCANNER PRO Debug APK**.
4. Download hasil build `SRF-SCANNER-PRO-V1-debug-apk` (`app-debug.apk`).
