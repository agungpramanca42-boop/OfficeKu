# OfficeKu 1.4.0 — Edit teks langsung per halaman (jalur utama), Draw jadi cadangan

## Kenapa

Tes HP Oryn di 1.3.0: PDF Rapor 24 halaman (604 kB) masih menghentikan mesin
("The Office engine stopped unexpectedly", Coba lagi 1/2) sesudah jalur rentang
1-3 halaman. Oryn bertanya kenapa WPS bisa edit PDF berapa pun halaman.
Jawaban jujurnya: WPS mengedit objek teks PDF langsung per halaman, sedangkan
OfficeKu 1.2-1.3 mengimpor PDF utuh ke LibreOffice Draw — itu yang berhenti.

Bug kedua 1.3.0: "Ganti teks" ringan jalan di Rapor 24 halaman, tapi ukuran
teks pengganti mengikuti zoom layar ("bisa cuma jadi kecil, kalau zoom out
trus ganti teks jadi gede, kayak menyesuaikan zoomny wkwk").

## Diagnosis ulang (bukti, bukan tebakan)

Sampel diperiksa di salinan, hash asli sebelum/sesudah sama
(`39a10871…fd6d2` Rapor, `34773e58…3316ec` PGRI):

- Rapor: 24 halaman A4, 604.012 byte, PDF 1.7 tagged buatan LibreOffice
  Writer 24.2, font subset LiberationMono-BoldItalic (TrueType) +
  GilliusADF-Regular/Bold (Type 1, encoding Builtin), teks padat
  (±94 blok teks/halaman, tiap sel tabel satu operasi BT/Tm/Tj sendiri).
- PGRI pembanding: 1 halaman poster Canva 5,4 MB, tidak tagged, font CID
  TrueType, teks di dalam Form XObject.
- LibreOffice desktop 24.2.7 (Draw import) mengimpor semuanya sukses:
  Rapor 1 halaman 2 dtk, 1 halaman tanpa tagged-structure 2 dtk (hasil
  identik ukurannya), 3 halaman 1 dtk, utuh 24 halaman 3 dtk, PGRI 5 dtk.
  Jadi file tidak rusak, ukuran bukan sebab, dan tagged-structure saja
  tidak menghentikan Draw desktop.
- Di HP, yang berhenti adalah proses mesin `:office` (LibreOffice/Collabora
  + WebView) saat impor Draw kelas PDF ini — bahkan rentang 1-3 halaman
  hasil ekstrak PDFium. Batas persisnya (bug pdfimport Android untuk font
  Type 1 subset / memori proses / render) tidak bisa dibuktikan dari luar
  HP, dan menurunkan batas halaman lagi tidak menyentuh sebabnya: 1 halaman
  Rapor cuma ±450 karakter. Kesimpulan: Draw tidak bisa jadi jalur utama
  untuk kelas PDF ini; jangan turunkan batas membabi buta.

## Jalur utama baru: edit objek teks PDF langsung

`PdfDirectTextEdit.kt` (PdfBox-Android 2.0.27.0, Apache-2.0, AAR
3.254.019 byte, tanpa izin di manifest-nya; lihat OFFICEKU-NOTICE.md):

1. Tekan lama kata/blok di mode PDF biasa → "Ganti teks" → ketik pengganti.
2. Karakter terpilih dicari dari posisi teks PDF sendiri, lalu glyph-nya
   **dihapus sungguhan dari content stream** halaman itu (termasuk di dalam
   Form XObject, kasus PGRI) — bukan ditutup cover; teks lama tidak lagi
   terekstrak. Operasi teks yang sebagian terpilih dipangkas per glyph.
3. Pengganti digambar di posisi/baseline yang sama, ukuran + skala
   horizontal + warna isi dari operasi teks aslinya, font asli bila bisa
   meng-encode teks baru, kalau tidak Helvetica varian tebal/miring yang
   cocok. Semua dari koordinat PDF, zoom layar tidak ikut campur.
4. Halaman lain tidak disentuh. Simpan tetap default file baru
   (Download/OfficeKu), asli tidak pernah ditimpa, Undo tetap ada.
5. Kalau edit langsung tidak aman (password, halaman berputar, teks tidak
   ketemu/scan, glyph tidak bisa dihapus): pesan bahasa Indonesia, dokumen
   tidak berubah, lalu fallback tutup-tulis lama dengan pesan jujur bahwa
   teks lama masih tertutup di file.
6. Struktur tagged dibuang di salinan hasil edit (penunjuknya ke marked
   content yang sudah dihapus); isi visual/teks tetap.

Draw sekarang cadangan saja: dialog "Edit teks asli" mengarahkan ke edit
langsung sebagai tombol utama, "Tetap coba Draw (cadangan)" di belakang
peringatan, rentang maks 3 halaman + cek kepadatan tetap berlaku.

## Bug zoom

`PdfEditMetrics`: ukuran/baseline pengganti dihitung hanya dari persegi
seleksi dalam poin halaman PDF. Unit test `PdfEditMetricsTest`: kata yang
sama dipilih pada zoom 0,5/1/2,5/5 dan pan berbeda menghasilkan persegi
halaman, ukuran font, dan baseline yang identik. Jalur tutup-tulis lama
juga memakai metrik yang sama.

## Bukti di luar HP (algoritma sama, PDFBox desktop 2.0.27)

- Rapor hal. 1: "AFRIZAL" → "AFRIZALBARU": 7 glyph terhapus (operasi
  dipangkas), font asli GilliusADF dipakai, ekstraksi sesudahnya hanya
  memuat teks baru di sel itu (kemunculan lain di header artifact utuh),
  tetap 24 halaman.
- Rapor hal. 24: "ZHULFAIZ" → "ZHULFAIZBARU": 8 glyph terhapus; teks
  halaman 1, 2, 12, 23 identik sebelum/sesudah; asli tidak berubah.
- PGRI 1 halaman: "Hebat" → "HebatKu": 5 glyph terhapus dari Form
  XObject, font asli Poppins-BoldItalic 80 pt, ekstraksi "Guru HebatKu".
- File hasil edit Rapor ±98 kB (PDFBox menulis ulang penuh, objek tak
  terpakai dibuang). Ini bukan APK dan bukan tes HP.

## Batasan jujur

- Tidak ada reflow: pengganti lebih panjang bisa menimpa teks sebelahnya;
  teks sesudahnya tidak bergeser.
- Font subset asli hanya bisa menulis huruf yang sudah ada di subset-nya;
  huruf baru di luar itu memakai Helvetica pengganti (bentuk bisa beda).
- Seleksi multi-baris: pengganti digambar di baris pertama.
- Form XObject yang dipakai berulang di banyak tempat: mengeditnya
  mengubah semua kemunculannya.
- Halaman berputar dan PDF berpassword ditolak edit langsung (fallback
  tutup-tulis / mode anotasi).
- Tanda tangan digital bisa tidak valid lagi di salinan hasil edit.
- Unit test belum dijalankan Gradle di sini (daemon terblokir); CI yang
  menjalankan. APK lahir dari CI, Ziggy QC dulu sebelum ke Oryn/Say.
