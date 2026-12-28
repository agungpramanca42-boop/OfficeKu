# OfficeKu 1.3.0 — perbaikan crash rentang + Alat PDF

## Crash Edit teks asli (Rapor 24 halaman, 604 kB)

- 1.2.1: dialog rentang muncul, Oryn pilih 10 halaman, mesin tetap berhenti.
  Layar crash bahasa Indonesia + Coba lagi (2/2) + jalan keluar bekerja (tidak loop).
- Pemeriksaan sampel (salinan saja, hash asli tidak berubah): 24 halaman A4,
  604.012 byte, PDF 1.7 tagged buatan LibreOffice Writer 24.2, tanpa form/JS/
  anotasi/gambar. Isi: 15.989 karakter dalam 2.256 blok teks (±94 blok/halaman),
  3.137 objek, font subset LiberationMono-BoldItalic + GilliusADF Type 1.
- LibreOffice Draw desktop mengimpor subset 1/3/10 halaman dan mengekspor lagi
  dengan sukses (2-3 detik), jadi file tidak rusak; yang mentok adalah proses
  mesin (`:office`, LibreOffice/Collabora + WebView) di HP saat ±940 bentuk teks
  (10 halaman) harus diimpor/digambar sekaligus. Batas persis (memori vs waktu
  vs render) tidak bisa dibuktikan dari luar HP.
- Perbaikan: batas rentang Draw turun 10 -> **3 halaman**, peringatan mulai
  2 halaman, plus cek kepadatan teks (maks 6.000 karakter sekali impor;
  rentang 10 halaman Rapor ±6.550 karakter sekarang ditolak, 3 halaman ±2.000
  lolos). Rentang yang terlalu padat ditolak dengan pesan Indonesia.
- Jalur alternatif ringan **"Ganti teks"**: tekan lama kata, ketuk Ganti teks,
  teks terpilih ditutup dan diganti tulisan baru via PDFium tanpa mesin Draw.
  Batasan jujur: teks lama masih ada di dalam file tertutup cover (masih bisa
  diekstrak), font bisa beda. Edit teks asli penuh tetap Draw per 1-3 halaman.
- Simpan selalu diarahkan sebagai file baru; asli tidak ditimpa.

## Alat PDF (seperti PDF Studio, tanpa paywall/login)

Lihat tabel lengkap di ringkasan. Ronde ini ditambah: Ganti teks ringan,
nomor halaman, watermark teks, ambil semua teks (.txt ke Download/OfficeKu).
Sudah ada sebelumnya: gabung (insert PDF), pisah/ekstrak halaman, putar,
hapus, urutkan/pindah, ubah ukuran halaman, simpan halaman sebagai gambar,
isi formulir AcroForm, tanda tangan, anotasi (gambar/bentuk/catatan),
highlight/underline/strikeout, tambah teks/centang/silang, cari teks,
pilih+salin teks, hitung kata, undo, scan dokumen, edit teks asli Draw.
Menyusul: kompres PDF, proteksi/hapus password, OCR PDF scan, ekstrak gambar
asli, header/footer, redaksi permanen, perbandingan dokumen, tanda tangan
digital bersertifikat, edit objek gambar — alasannya di ringkasan.
