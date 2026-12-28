# OfficeKu 1.5.0 — Mode Edit blok ala WPS (kapital bisa)

## Kenapa

Tes HP 1.4.0/1.4.1: edit langsung jalan dan ukuran tidak mengikuti zoom,
tapi Oryn bilang editnya "msih ga sesuai" dan mengirim video WPS sebagai
patokan UX. Minus WPS menurut Oryn: tidak bisa huruf kapital. Target:
perilaku seperti WPS, kapital bisa. Bukan merek/aset WPS yang ditiru,
hanya perilakunya.

## Perilaku yang ditiru

1. Tombol "Edit teks asli" (toolbar PDF) atau "Edit teks asli PDF" (Home)
   masuk **Mode Edit**: semua blok/baris teks tampil berkotak putus-putus
   biru di halaman. Dari Home langsung masuk mode ini, tanpa dialog Draw.
2. **Ketuk blok** memilih seluruh baris/blok (bukan satu kata). Baris
   paragraf yang berdekatan dan sejajar digabung jadi satu blok, maksimal
   8 baris; baris tabel/judul jauh tetap blok sendiri.
3. Menu blok: **Edit / Hapus / Format / A− A+** lalu **Terapkan**.
   Format: Tebal, Miring, Warna Hitam/Merah/Biru. A−/A+ mengubah ukuran
   font per 10% (50%–250%), persen tampil di menu.
4. **Edit di tempat**: kolom teks di atas blok dengan kursor dan keyboard,
   Done di keyboard atau menu menerapkan. Kapitalisasi otomatis mati dan
   autocorrect mati, jadi huruf yang diketik tidak diubah aplikasi.
5. **Seret blok**: tahan blok terpilih lalu seret untuk memindahkannya;
   garis bantu merah muncul saat blok menempel ke margin halaman, tengah
   halaman, atau tepi blok lain (toleransi snap 4 pt). Posisi dihitung
   dalam poin halaman PDF, zoom layar tidak mengubah hasil simpan.
6. **Kapital wajib tersimpan**: teks ditulis persis seperti diketik,
   termasuk saat font subset asli tidak punya glyph kapital baru dan
   Helvetica pengganti dipakai.
7. Mesin bawah tetap edit objek teks langsung (PdfBox-Android): glyph
   blok dihapus sungguhan dari content stream, pengganti digambar di
   posisi/baseline/ukuran/warna blok (plus perubahan Format/ukuran/geser
   yang dipilih), berapa pun halaman, tanpa Draw. Simpan default file
   baru di Download/OfficeKu, asli tidak ditimpa, Undo tetap.
8. Multi-baris: blok paragraf bisa diedit dengan baris baru (Enter),
   pengganti digambar per baris dengan jarak baris blok aslinya.

## Yang berubah (file)

- `session/PdfTextBlocks.kt` (baru): pengelompokan baris→blok, cari blok
  dari ketukan, snap garis bantu, `prepare()` yang tidak menyentuh
  kapital. Logika murni poin halaman, tanpa zoom.
- `session/PdfSession.kt`: `textBlocks(page)` dari teks + persegi run
  PDFium; `replaceTextDirect(..., options)`; penanda Home masuk Mode Edit.
- `session/PdfDirectTextEdit.kt`: `EditOptions` (geser dx/dy, faktor
  ukuran, tebal/miring, warna), Hapus blok (teks kosong = glyph dihapus,
  tidak ada yang digambar), pengganti multi-baris, kapital persis.
- `ui/viewers/pdf/PdfViewerState.kt`: state Mode Edit, blok terpilih,
  draft teks/geser/ukuran/format, `tapBlock/dragBlock/commitBlock`.
- `ui/viewers/pdf/PdfPageItem.kt`: kotak putus-putus, blok terpilih,
  garis bantu, editor di tempat, pratinjau geser/format, seret tahan.
- `ui/viewers/pdf/PdfViewer.kt`: tombol Edit teks asli jadi saklar Mode
  Edit, banner petunjuk + Selesai, menu blok Edit/Hapus/Format/A−/A+.
- `ui/HomeScreen.kt` + `tabs/TabManager.kt`: dari Home langsung Mode Edit.
- `app/build.gradle.kts`: versi 1.5.0 (21). Package
  `com.oryn.dokumenku` dan signing dari secrets tidak berubah.
- Tes baru `PdfTextBlocksTest`: pengelompokan paragraf, baris tabel
  terpisah, batas 8 baris, ketuk memilih blok utuh, snap, kapital utuh.

Tidak disentuh: scan, ikon, tema terang/gelap, anotasi/Fill/Sign,
Alat PDF, Ganti teks kata (tekan lama di luar Mode Edit), Draw cadangan
di Alat PDF > Lanjutan.

## Bukti di luar HP (salinan saja, hash asli tidak berubah)

Algoritma/API sama (PDFBox desktop 2.0.27) pada salinan Rapor 24 halaman:

- Kapital + tebal + ukuran 150% + geser 40/20 pt: "AFRIZAL" →
  "AFRIZAL XYZABC", 7 glyph terhapus, ekstraksi memuat teks kapital
  persis, tetap 24 halaman.
- Hapus: "AFRIZAL" dihapus, kemunculan pertama hilang dari ekstraksi
  halaman 1 (kemunculan lain di tabel tetap), tetap 24 halaman.
- Multi-baris: "BARIS SATU" / "BARIS DUA" dua baris kapital terekstrak.
- Hash Rapor asli sebelum/sesudah sama (`39a10871…fd6d2`).

Unit test jalan di CI (Gradle lokal terblokir di lingkungan Six).

## Batasan jujur

- Pengelompokan blok dari teks hasil ekstraksi: PDF dengan urutan teks
  acak/tabel rumit bisa menghasilkan blok yang tidak persis seperti
  tampilan; blok tetap bisa diedit per baris.
- Tidak ada reflow: teks pengganti lebih panjang bisa menimpa sebelahnya;
  baris baru digambar ke bawah dan bisa menimpa baris berikutnya.
- Font subset hanya glyph yang sudah ada; kapital/huruf baru di luar
  subset memakai Helvetica (tebal/miring disesuaikan). Memaksa
  Tebal/Miring/warna juga memakai Helvetica.
- Seret blok presisi poin halaman; di zoom kecil gerakan jari besar
  artinya geser besar, snap membantu menempel.
- Ketuk blok lain membuang draft yang belum diterapkan.
- Halaman berputar/password/scan: edit langsung menolak dengan pesan
  bahasa Indonesia, dokumen tidak berubah (seperti 1.4.0).
