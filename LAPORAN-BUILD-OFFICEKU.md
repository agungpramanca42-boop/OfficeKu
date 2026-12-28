# Laporan Build OfficeKu — untuk QC Ziggy

Status: **APK belum dihasilkan di lingkungan Six.** Bukan klaim beres,
belum tes HP.

## Identitas

- Nama: OfficeKu, package `com.oryn.dokumenku`, minSdk 31, arm64-v8a
- Basis: Libreon commit c6ab78f, versi 1.1.2 (versionCode 15),
  GPL-3.0-or-later; mesin LibreOffice/Collabora MPL-2.0
- Patch Six: applicationId, nama OfficeKu, dependensi ML Kit Document
  Scanner 16.0.0, modul scan Compose + tombol "Scan dokumen" di Home
  (hasil dibuka di modul PDF, tersimpan di Download/OfficeKu), tema
  terang bersih + gelap hitam-putih (toggle tersimpan dari basis),
  ABI arm64 saja, Pictures/OfficeKu

## Engine prebuilt (bukan compile mesin dari nol)

- `third_party/lok/` diambil dari APK rilis resmi Libreon 1.1.2
  arm64-v8a; SHA-256 APK cocok dengan SHA256SUMS rilis:
  52ef3f7630aa4659486a4760575342af32e9711d284980442ed046abd1b4e943
- PDFium chromium/8100 arm64 sesuai `scripts/fetch-pdfium.sh`
- Provenance dicatat di OFFICEKU-NOTICE.md

## Blokir build lokal (persis)

Gradle 8.14.3 tidak bisa jalan di lingkungan ini: client terhubung ke
daemon lalu gagal "Could not receive a message from the daemon", bahkan
untuk `gradle help` di proyek kosong. Daemon hidup dan listening di
127.0.0.1, tapi tidak mencatat koneksi client. Sudah dicoba: --no-daemon,
--foreground, tanpa variabel proxy, JVM args disamakan, timeout client
diperpanjang, GRADLE_USER_HOME lokal. SDK 36 + build-tools 36 + NDK
28.2.13676358 + CMake 3.22.1 + JDK 17 sudah terpasang lokal.

Pembuka blokir: jalur CI yang sudah disetujui Oryn
("Setujui repo, siapkan secrets, jalankan CI") atau mesin build biasa
(self-hosted runner). Source ini siap dibangun di sana:
`./gradlew assembleArm64-v8aRelease` dengan signing/keystore.properties
di luar arsip sumber.

## Kunci tanda tangan — KOORDINASI WAJIB

Kunci lokal Six bersifat **provisional/QC-only**, BUKAN kunci final,
kecuali Ziggy/Oryn mengonfirmasinya sebagai kunci final. Sidik jari
SHA-256 sertifikat provisional:
2F:7F:F2:46:A8:79:08:EE:DC:86:C3:EB:D1:EA:02:C1:2C:C6:AC:B1:96:7B:9E:8B:97:5D:0E:FE:02:62:5A:08

Kunci final harus SATU dan sama antara build lokal dan jalur CI,
supaya tidak ada dua APK final beda kunci dan instal menimpa tetap
jalan. Keystore/password tidak ada di arsip sumber ini. Repo, secrets,
dan CI yang butuh akun GitHub + keystore final dikerjakan Oryn sendiri.

## Bukti yang ada / belum ada

- Ada: patch terverifikasi via git diff; engine resmi terverifikasi
  checksum; tes PDF PGRI sebelumnya (buka, anotasi teks/tanda tangan,
  simpan file baru, layout utuh, asli tidak berubah, hash
  34773e58...3316ec) — itu tes alur di luar aplikasi Android.
- Belum ada: APK OfficeKu, bukti edit-simpan .docx/.xlsx/.pptx dari
  aplikasi hasil build, bukti scan ML Kit di HP, tes HP. Semuanya
  lahir dari build CI/mesin biasa + matriks tes QC.

## Langkah tes sesudah QC lolos (sederhana)

1. Instal menimpa aja, jangan uninstall. Data/sesi tetap.
2. Buka OfficeKu, ganti tema terang/gelap, tutup-buka: pilihan tetap.
3. Buka file Word, ubah satu kata, simpan, buka lagi: perubahan ada.
   Ulangi untuk Excel dan PowerPoint.
4. Buka PGRI_SMPN6BKS_81.pdf, tambah teks/tanda tangan, simpan file
   baru, cek layout utuh dan file asli tidak berubah.
5. Ketuk "Scan dokumen", foto 2 halaman, hasil PDF ada di
   Download/OfficeKu dan terbuka di aplikasi. Scan pertama butuh
   internet untuk unduh model Play services.
6. Kalau gagal, screenshot layarnya dan kirim ke kami.
