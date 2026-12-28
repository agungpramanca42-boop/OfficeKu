# OfficeKu 1.4.1 — perbaikan UX edit teks asli

Ronde sesudah tes HP/video Oryn di 1.4.0: edit langsung jalan berulang di PDF
24 halaman, ukuran benar tidak mengikuti zoom (44%, 77%, 235%, zoom out 31%).
Inti bug lolos; ronde ini hanya UX + render. Belum ada APK lokal/tes HP untuk
1.4.1 — APK dari CI, Ziggy QC dulu sebelum ke Oryn/Say.

Versi 1.4.1 (versionCode 20), package tetap `com.oryn.dokumenku`, signing dari
secrets tidak berubah. Instal menimpa saja, jangan uninstall: data/sesi tetap.

## Yang berubah

1. Tombol "Edit teks asli" tidak lagi membuka dialog PDF berat/Draw:
   - Di toolbar PDF: langsung mode pilih kata/blok, muncul banner petunjuk
     "tekan lama kata/blok yang mau diubah, lalu ketuk Ganti teks". Banner hilang
     begitu kata terpilih, atau ditutup tombol Tutup.
   - Di Home ("Edit teks asli PDF"): pilih PDF langsung terbuka di mode PDF
     dengan pesan petunjuk yang sama, tanpa dialog peringatan/rentang.
   - Draw disembunyikan di lanjutan: Alat PDF → bagian "Lanjutan" →
     "Coba Draw (lanjutan/cadangan)", dengan peringatan mesinnya pernah berhenti
     di PDF padat. Dialog Draw lama hanya terjangkau dari situ.
2. Dialog "Ganti teks" diperbarui, tidak basi lagi: huruf teks terpilih dihapus
   sungguhan dari PDF, diganti di posisi dan ukuran aslinya, berapa pun
   halamannya, tanpa Draw, simpan file baru di Download/OfficeKu. Catatan font
   pengganti bila huruf baru tidak ada di font asli tetap disebut.
3. Tekan lama di zoom kecil: toleransi sentuh sekarang mengikuti skala layar
   (`PdfLayoutMath.selectTolerancePt`): radius sentuh ±36 px di layar berapa pun
   zoom-nya (dibatasi 6–40 pt), menggantikan radius tetap 6 pt yang di zoom
   kecil cuma beberapa piksel dan melewatkan kata yang terlihat. Drag seleksi
   memakai toleransi yang sama bila lebih besar. Kalau memang tidak ada teks,
   pesannya bahasa Indonesia: "Tidak ada teks yang bisa dipilih di sini…"
   (sebelumnya "No selectable text here"). Unit test baru di
   `PdfLayoutMathTest.selectToleranceKeepsFingerRadiusOnScreen`.
4. Ghosting teks dobel sesaat saat scroll/zoom: render dasar dan render detail
   sekarang ditandai lebar/revisi render-nya dan hanya digambar bila cocok
   persis dengan zoom/revisi saat ini; detail juga tidak digambar selama pinch
   menskalakan viewport secara visual. Sebelumnya bitmap lama yang masih
   menunggu re-render digambar teregang ke ukuran halaman baru di bawah lapisan
   detail tajam, sehingga teks terlihat dobel sesaat. Konsekuensi jujur: sesaat
   halaman bisa tampak putih/blur lebih lama sampai render baru selesai,
   terutama zoom jauh; itu lebih baik daripada teks dobel, tapi belum terbukti
   di HP — kalau ghosting masih ada, kemungkinan sisa di lapisan gesture/LazyColumn
   dan perlu video + persen zoom untuk diagnosis lanjut.

Tidak disentuh: edit langsung (PdfBox), scan, ikon, tema, anotasi/Fill/Sign,
Alat PDF (nomor halaman/watermark/ambil teks), simpan file baru, asli tidak
ditimpa.

## Verifikasi sisi Six (bukan APK/HP)

- Cek statis: tidak ada lagi string basi dialog Ganti teks / "No selectable
  text here" di sumber; dialog Draw hanya dirujuk dari AppRoot (jalur Alat PDF
  lanjutan); kurung seimbang di file yang diubah.
- Logika toleransi diuji unit test (jalan di CI; Gradle lokal terblokir).
- Arsip bersih dari signing/keystore/local.properties dan sampel Rapor/PGRI.

## Tes ulang sesudah CI + QC Ziggy

1. Instal menimpa, jangan uninstall. Cek versi 1.4.1, data/sesi tetap.
2. Buka PDF Rapor 24 halaman, ketuk "Edit teks asli" di toolbar: harus muncul
   banner petunjuk tekan lama, BUKAN dialog PDF berat/Draw. Tekan lama kata,
   ketuk "Ganti teks": dialog menyebut huruf dihapus sungguhan, ukuran asli,
   file baru. Ganti kata, simpan file baru, asli tidak berubah.
3. Dari Home ketuk "Edit teks asli PDF", pilih PDF Rapor yang sama: langsung
   terbuka di mode PDF + pesan petunjuk, tanpa dialog.
4. Zoom out kecil (mis. 31%), tekan lama kata yang terlihat beberapa kali di
   kata berbeda: kata harus terpilih, bukan pesan tidak ada teks. Coba juga
   tekan lama di area kosong: pesan bahasa Indonesia.
5. Scroll cepat dan pinch zoom in/out berulang: teks tidak dobel/ghosting
   sesaat. Kalau masih, video + sebut persen zoom-nya.
6. Alat PDF: cek bagian Lanjutan ada "Coba Draw (lanjutan/cadangan)" dan
   nomor halaman/watermark/ambil teks tetap jalan.
7. Regresi: Scan, Word/Excel/PowerPoint edit-simpan, anotasi/Fill/Sign, tema
   terang/gelap, ikon OfficeKu.

## CI/Ziggy verifikasi

Build release signing secrets bukan debug, unit test guard + metrik zoom +
toleransi seleksi lolos, instal menimpa data tetap, alur tombol edit langsung
tanpa dialog Draw, dialog Ganti teks baru, tekan lama zoom kecil, scroll/zoom
tanpa ghosting, scan/anotasi/tema jalan.
