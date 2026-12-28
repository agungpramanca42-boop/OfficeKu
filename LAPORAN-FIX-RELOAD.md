# OfficeKu 1.2.1 — perbaikan crash Edit teks asli + ikon OfficeKu

Untuk QC Ziggy. Belum ada APK lokal dan belum tes HP; APK lahir dari CI,
Ziggy QC dulu sebelum ke Oryn/Say.

- Nama: OfficeKu
- Versi: 1.2.1 (versionCode 17), naik dari 1.2.0 (16)
- Package tetap `com.oryn.dokumenku`, signing dari secrets tidak berubah.
- Instal menimpa saja, jangan uninstall: data/sesi tetap.

## Bug dari tes HP Oryn

Membuka Edit teks asli pada PDF 24 halaman, 604 kB: layar hitam, pesan
Inggris "The Office engine stopped unexpectedly", tombol Reload, dan
"reload trus". Scan dokumen bekerja ("Scan 28 Des 2026 08.03.25.pdf",
292 kB, muncul di Recent) dan tidak disentuh di ronde ini. Ikon aplikasi
masih rubah Libreon.

## Analisis sebab (sampel asli sudah diperiksa)

Sampel crash asli diterima dari Oryn via Ziggy
(`Rapor_9A_Halaman_3.pdf`, hanya untuk tes perbaikan; dikerjakan di
salinan, hash asli sebelum/sesudah sama:
`39a10871…fd6d2`). Isinya:

- 24 halaman A4, 604.012 byte, PDF 1.7, tidak terkunci, tanpa form,
  JavaScript, anotasi, gambar, transparansi, pattern, atau shading.
- Dibuat LibreOffice Writer 24.2, PDF bertag (tagged, ada StructTree).
- Padat teks: ±15.989 kata, 3.137 objek, ±2.256 operasi teks (Tj/TJ).
- Font tertanam subset: LiberationMono-BoldItalic (TrueType) dan
  GilliusADF-Regular/Bold (Type 1).

Reproduksi di luar HP: LibreOffice desktop mengimpor salinannya sebagai
dokumen Draw dan mengekspor lagi 24 halaman dengan sukses (±3 detik).
Jadi file-nya TIDAK rusak dan bukan ukuran file sebabnya. Kelas masalahnya:
PDF banyak halaman yang padat teks/objek — Draw mengubah semua halaman
jadi bentuk yang bisa diedit sekaligus, dan di HP proses mesin
(`:office`, LibreOffice/Collabora + WebView) berhenti saat impor/render
24 halaman itu, sedangkan layar gagal lama hanya menawarkan Reload tanpa
batas sehingga loop. Batas persisnya (memori proses vs waktu vs render
tile) tidak bisa dibuktikan dari luar HP; yang pasti impor utuh 24
halaman kelas ini yang harus dicegah, dan kegagalan impor apa pun harus
berakhir di pesan bahasa Indonesia + jalan keluar, bukan loop.

Perbaikan ini menangani kelas itu: cek halaman sebelum Draw, PDF
>10 halaman hanya diedit per rentang (maks. 10 halaman, diambil jadi
salinan privat), fallback mode anotasi selalu ada, dan layar crash
bahasa Indonesia dengan "Coba lagi" maksimal 2x. Apakah rentang
10 halaman dari file ini aman di HP Oryn harus dibuktikan di tes ulang;
kalau masih berhenti, turunkan batas rentang (mis. 5 halaman) — dialog
sudah memungkinkan rentang lebih kecil dan layar crash tetap memberi
jalan keluar.

## Yang diubah

1. Cek sebelum Draw (`doc/PdfTextEditGuard.kt`, `TabManager.assessPdfTextEdit`):
   jumlah halaman/ukuran dibaca dengan mesin PDFium yang ringan. PDF
   >10 halaman (atau >15 MB) tidak dibuka utuh di Draw; dialog bahasa
   Indonesia menawarkan edit per rentang halaman (maks. 10, rentang
   diambil jadi salinan privat via `extractPages`) atau mode anotasi.
   PDF terkunci password/rusak memberi pesan bahasa Indonesia.
2. Pertahanan berlapis di `TabManager`: `openPdfTextEdit(uri, pageRange)`
   menolak PDF berat tanpa rentang; jalur `load()` (tab lama yang
   dipulihkan) juga menolak menyerahkan PDF berat utuh ke Draw. Tab
   rentang bernama "… hal-1-10.pdf" dan membuka lagi dengan rentang sama.
3. Layar crash mesin (`OfficeView`): bukan layar hitam lagi, pesan bahasa
   Indonesia, "Coba lagi" maksimal 2x lalu mati, jalan keluar jelas:
   Buka mode anotasi (ringan), Kembali ke Home, Tutup tab ini. Detail
   teknis asli tetap ditampilkan kecil untuk screenshot/QC. Layar gagal
   muat di `AppRoot` juga bahasa Indonesia dengan jalan keluar sama.
4. Satu pintu masuk bersama (`PdfTextEditEntryDialog`) dipakai Home dan
   toolbar PDF, jadi cek halaman/rentang berlaku di kedua tempat.
5. Ikon OfficeKu: dokumen putih + huruf K di ubin teal tua, menggantikan
   rubah Libreon — adaptive foreground + monochrome semua density
   (`art/officeku_make_icons.py`), background `#0F4C5C`, logo dalam
   aplikasi `officeku_logo.png` (Home/About), easter-egg rubah dan banner
   donasi upstream dihapus, teks About menyebut basis Libreon/LibreOffice
   (kredit lisensi tetap). Package/signing tidak berubah. minSdk 31
   memakai adaptive icon; tidak ada ikon legacy PNG terpisah di basis ini.
6. Scan tidak disentuh. Mode anotasi, tema, simpan salinan baru ke
   `Download/OfficeKu`, dan file asli tidak ditimpa: tetap.

## Batasan jujur

- Guard halaman bukan jaminan: PDF ≤10 halaman dengan isi/font/struktur
  tertentu tetap bisa menghentikan mesin. Karena itu layar crash +
  fallback anotasi/rentang adalah bagian wajib perbaikan ini, bukan
  pelengkap.
- Hasil simpan mode rentang hanya berisi halaman rentang itu, bukan PDF
  utuh 24 halaman. Itu dinyatakan di dialog dan pesan sukses.
- Jumlah "Coba lagi" dihitung per tab selama aplikasi hidup; sesudah 2x
  hanya jalan keluar yang tersisa (sengaja, anti loop).
- Belum terverifikasi di HP dan belum ada APK dari perubahan ini.

## Verifikasi di sisi Six (bukan APK/HP)

- Cek statis referensi + kurung seimbang di semua file yang diubah.
- Unit test baru `PdfTextEditGuardTest` (24 halaman/604 kB = TOO_HEAVY
  meski kecil; 1 halaman poster = OK; rentang valid/invalid). Belum
  dijalankan Gradle di lingkungan ini (daemon Gradle terblokir), CI yang
  menjalankannya.
- PDF sintetis 24 halaman dibuat di luar HP; logika guard yang sama
  mengklasifikasikannya TOO_HEAVY dan rentang 1–10/11–20/21–24 valid.
- Sampel asli Rapor 24 halaman/604 kB diperiksa di salinan (hash asli
  tidak berubah) dan impor Draw di desktop berhasil; lihat analisis di
  atas. Subset 10 halaman dari salinan juga terbentuk normal.

## Cara tes ulang (sesudah CI + QC Ziggy lolos)

1. Instal menimpa saja, jangan uninstall. Data/sesi tetap. Cek ikon di
   layar utama/launcher: dokumen + huruf K, bukan rubah lagi. Nama tetap
   OfficeKu.
2. Buka PDF Rapor 24 halaman 604 kB yang kemarin crash, ketuk "Edit teks asli".
   Harus muncul dialog bahasa Indonesia soal 24 halaman + pilihan rentang
   (terisi 1–10) dan Mode anotasi — bukan layar hitam.
3. Ketuk "Edit halaman ini saja": halaman 1–10 terbuka di Draw, ubah satu
   kata teks asli, Save. Cek salinan baru "… hal-1-10-edit-teks-….pdf" di
   `Download/OfficeKu`, dan file asli tidak berubah.
4. Ulangi rentang 11–20 dan 21–24 bila perlu.
5. Dari dialog yang sama, coba "Mode anotasi": PDF terbuka ringan,
   Fill/Add text jalan.
6. Kalau mesin tetap berhenti di rentang mana pun: layar harus bahasa
   Indonesia (bukan hitam), "Coba lagi" maksimal 2x, lalu pakai Buka mode
   anotasi/Kembali/Tutup tab. Screenshot layarnya dan kirim ke kami,
   sebut rentang halamannya.
7. Tes yang kemarin jalan tetap jalan: Scan dokumen (hasil PDF di
   `Download/OfficeKu` dan Recent), buka Word/Excel/PowerPoint
   edit-simpan, PDF PGRI edit teks asli 1 halaman, tema terang/gelap.

## CI/Ziggy harus verifikasi

Build release signing dari secrets (bukan debug), unit test guard lolos,
instal menimpa data tetap, ikon OfficeKu tampil, dialog rentang untuk PDF
24 halaman, edit+Save rentang jadi salinan baru tanpa mengubah asli,
layar crash bahasa Indonesia + Reload tidak loop (simulasikan bila bisa),
scan/anotasi/tema tetap jalan, memakai sampel Rapor 24 halaman ini.
