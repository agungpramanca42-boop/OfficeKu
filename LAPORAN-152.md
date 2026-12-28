# OfficeKu 1.5.2 — pilihan blok, seret, bold, perataan

Versi 1.5.2 (versionCode 23), package `com.oryn.dokumenku`, signing dari secrets tidak berubah.
Sumber + siap CI; belum ada APK lokal (Gradle daemon terblokir di lingkungan Six) dan belum tes HP.
APK dari CI, Ziggy QC dulu sebelum ke Oryn/Say.

## Sebab + perbaikan (tes HP 1.5.1 Oryn)

1. **Pilihan tidak kelihatan.** Blok terpilih digambar penutup putih + garis tipis, teksnya hilang.
   Sekarang garis tegas biru 2,5dp + isian biru muda + 8 pegangan seret (sudut/tengah sisi),
   menetap selama terpilih/edit. Penutup putih hanya saat pratinjau perubahan/edit.
2. **Blok tidak bisa dipindah.** Seret hanya lewat tahan-lama, kalah scroll LazyColumn.
   Sekarang lapisan seret langsung di atas blok terpilih (tanpa tahan lama, min 36dp),
   mengonsumsi gerakan sebelum scroll halaman; garis bantu snap tetap; dx/dy masuk
   EditOptions PdfBox, glyph lama dihapus, hasil simpan benar-benar pindah.
   Kotak sentuh tetap di rect asli supaya delta seret tidak termakan layout bergerak.
3. **Hasil otomatis bold.** Nama wali kelas Rapor font aslinya GilliusADF-Bold 10pt, tapi
   subset itu tidak bisa encode banyak huruf baru (tidak ada B/b/angka), jadi edit jatuh ke
   Helvetica-Bold skala horizontal 110% — jauh lebih tebal/lebar dari aslinya.
   Sekarang font sekeluarga di halaman yang sama menang atas Helvetica
   (`PdfFontChoice`): font asli bila bisa encode dan gaya tidak dipaksa, lalu sekeluarga
   bobot yang diinginkan, lalu sekeluarga bobot lain (GilliusADF-Regular, cocok baris NIP),
   terakhir Helvetica bobot yang diinginkan tanpa regangan horizontal.
   Gaya cocok diambil dari op pertama yang tumpang-tindih, bukan op tetangga terakhir.
4. **Toggle bold tidak berpengaruh.** State Format mulai "tidak diketahui" (null), jadi ketukan
   pertama Tebal menyalakan bold. Sekarang ketebalan/miring asli per blok dideteksi dari nama
   font PDF (`PdfDirectTextEdit.pageCharStyles`, mayoritas karakter di blok), toggle mulai dari
   bobot asli, dan hanya perubahan dari bobot asli yang dipaksa ke mesin. Mati = font Regular
   sekeluarga, nyala = Bold sekeluarga.
5. **Tidak lurus NIP.** Asal pengganti sekarang origin glyph terlihat pertama (x=417,40 di
   Rapor, persis tepi kiri angka NIP di bawahnya) + baseline glyph itu, bukan rect pilihan/
   spasi awal.

## Bukti di luar HP (salinan Rapor, hash asli tidak berubah)

Harness PDFBox desktop 2.0.27 meniru logika 1.5.2, edit nama wali kelas halaman 1:
- Tanpa Format, "SRI HARTATI BARU, S.Pd" (B tidak ada di subset Bold): terpilih
  GilliusADF-Regular, xMin 417,40 = xMin angka NIP 417,40, baseline sama, 24 halaman,
  NIP utuh, teks lama terhapus.
- Bold mati: GilliusADF-Regular. Bold nyala: GilliusADF-Bold. Keduanya xMin 417,40.
- Seret +30/+20pt: hasil di xMin 447,40, y bergeser 20pt, tersimpan di posisi baru.
- Unit test baru `PdfFontChoiceTest` jalan di CI.

## Batasan jujur

- Nama wali kelas aslinya memang font Bold; tanpa Format hasil memakai Regular sekeluarga
  bila subset Bold tidak bisa menulis teks baru (sesuai permintaan tidak bold/lurus NIP).
  Bila teks baru bisa ditulis subset Bold, font asli Bold dipertahankan persis.
- Seret langsung hanya di blok terpilih; scroll halaman dari area blok terpilih jadi seret blok.
- Deteksi bobot per blok menambah satu lintasan PdfBox per halaman saat Mode Edit;
  gagal deteksi = bobot tidak diketahui, perilaku toggle lama.
- Tidak ada reflow; font sekeluarga pun subset, huruf di luar subset jatuh ke Helvetica.

## Tes ulang (sesudah CI + QC Ziggy)

1. Instal menimpa, jangan uninstall. Cek 1.5.2, data/sesi tetap.
2. Rapor 24 halaman, Edit teks asli, ketuk nama wali kelas: garis biru tegas + pegangan
   kelihatan, teks tetap terbaca.
3. Edit nama tanpa menyentuh Format, Done: hasil tidak bold, tepi kiri lurus angka NIP bawahnya.
4. Format Tebal: centang awal mengikuti bobot asli; matikan -> hasil Regular; nyalakan -> Bold.
5. Seret blok terpilih langsung (tanpa tahan lama): garis bantu muncul, Terapkan, simpan file
   baru di Download/OfficeKu, blok benar-benar pindah, posisi lama kosong, asli utuh.
6. Regresi: Scan, Word/Excel/PowerPoint, PGRI, anotasi/Fill/Sign, Alat PDF, tema, kapital, Hapus.
