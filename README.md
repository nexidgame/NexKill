# Nex Kill

Aplikasi Android untuk paksa berhenti (force stop) aplikasi pengguna dan sistem, dengan tampilan sisa RAM.

- Package: `com.nex.kill`
- Android 11 – 16 (minSdk 30, targetSdk 36)
- Build: GitHub Actions `.github/workflows/build.yml` (APK release, R8 + shrink resources)
- Mode: root (`am force-stop`) bila ada, selain itu layanan aksesibilitas menekan tombol *Paksa berhenti* di Info aplikasi.
