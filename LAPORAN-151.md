# OfficeKu 1.5.1 — Perbaikan tes HP 1.5.0

Versi 1.5.1 (versionCode 22), naik dari 1.5.0 (21). Package tetap
`com.oryn.dokumenku`, signing dari secrets tidak berubah.

## Bug dari tes HP Oryn (1.5.0)

Kotak putus-putus, ketuk blok, menu, edit di tempat, kapital jalan. Tapi:

1. Pengelompokan salah di baris tanda tangan: nama kepala sekolah, wali
   kelas, dua NIP beda kolom jauh digabung satu blok lebar; edit menimpa
   kolom sebelah.
2. Sesudah Done: "Teks di posisi itu berubah dari yang dipilih, jadi tidak
   diganti supaya tidak salah sasaran. Pilih lagi kata-katanya." Edit tidak
   diterapkan, dua kali.
3. Menu blok kepotong kanan, Terapkan tidak penuh.
4. Banner Mode Edit menutupi halaman.

## Sebab + perbaikan

1. **Kolom tanda tangan.** Satu baris hasil ekstraksi PDFium memuat 2–3
   kolom jauh (jarak antar-kolom di Rapor 77–135 pt, jarak antar-kata
   ±3–4 pt); union rect baris itu jadi blok selebar halaman.
   `PdfSession.textBlocks()` sekarang memecah baris jadi kata, lalu
   `PdfTextBlocks.splitColumns()` memecah per kolom pada jarak horizontal
   > 28 pt (diskala tinggi baris). Baris tanda tangan Rapor jadi blok
   terpisah: "Orang Tua Murid" | "Kepala Sekolah" | "Wali Kelas",
   "IDA NURSANTI, S.Pd.I" | "SRI HARTATI, S.Pd", dua NIP sendiri-sendiri.
2. **Done ditolak.** Cek teks basi membandingkan teks pilihan (PDFium) dan
   teks di posisi itu (PdfBox) dengan containment persis; dua ekstraktor
   beda spasi/urutan kolom/tanda baca, jadi edit sah ditolak.
   `PdfTextBlocks.selectionMatches()` sekarang toleran dan bebas urutan:
   diterima bila ≥60% token pilihan ditemukan (atau token panjang seperti
   NIP cocok setelah spasi dibuang), ditolak bila teksnya benar-benar beda
   supaya tidak salah sasaran. Posisi tetap dipin rect pilihan.
3. **Menu kepotong.** Baris menu tunggal yang bisa scroll dipusatkan lebih
   lebar dari layar. Sekarang menu blok selebar layar, dua baris:
   Edit/Hapus/Format/A−/%/A+ di atas, Batal + Terapkan di bawah kanan,
   selalu utuh terlihat.
4. **Banner menutupi halaman.** Banner Mode Edit dan menu blok pindah dari
   overlay ke layout di atas halaman (ruang dicadangkan), halaman tidak
   tertutup lagi.

Regresi compile yang diingat: import `Button` di `AppRoot.kt` ditambah,
`out += operands` diganti `out.addAll(operands)` eksplisit di
`PdfDirectTextEdit.kt`.

## Tidak disentuh

Kapital, edit objek langsung (glyph dihapus sungguhan), simpan file baru
ke `Download/OfficeKu`, asli tidak ditimpa, scan, ikon, tema,
anotasi/Fill/Sign, Alat PDF, Draw cadangan di Lanjutan.

## Bukti di luar HP

- Kata + jarak kolom Rapor asli (salinan, hash asli tidak berubah)
  disimulasikan: baris tanda tangan terpecah per kolom seperti di atas.
- Logika Kotlin baru (`splitColumns`, `selectionMatches`) dikompilasi dan
  dijalankan standalone: lolos, termasuk penolakan teks yang benar-benar
  beda. Unit test baru di `PdfTextBlocksTest` jalan di CI (Gradle lokal
  terblokir di lingkungan Six).
- Belum ada APK lokal, belum tes HP. APK lahir dari CI, Ziggy QC dulu.

## Batasan jujur

- Ambang kolom 28 pt: kolom yang jaraknya < 28 pt masih satu blok;
  paragraf rata kanan-kiri dengan jarak kata sangat lebar bisa terpecah.
- Cek teks toleran menerima ≥60% token; rect tetap penentu posisi, tapi
  blok yang isinya berubah sebagian besar tetap ditolak.
- Banner/menu sekarang mengambil ruang vertikal; halaman sedikit lebih
  pendek saat Mode Edit.
