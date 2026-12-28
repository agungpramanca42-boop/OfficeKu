# OfficeKu — Edit teks asli PDF (untuk QC Ziggy)

Permintaan Oryn via Ziggy: "yahh, aku mauny text asli bisa diedit" — teks
asli PDF harus bisa diedit, bukan cuma Fill/Add text (anotasi di atas halaman).

## Yang berubah

- Mode baru **"Edit teks asli"**: PDF dibuka di mesin LibreOffice Draw
  (DocumentKind.PDF_TEXT_EDIT, engine Office), teks aslinya bisa diubah
  langsung. Mode anotasi lama (Annotate/Fill/Sign) tetap ada dan tidak berubah.
- Pintu masuk: tombol "Edit teks asli PDF" di Home (pilih PDF) dan tombol
  "Edit teks asli" di toolbar modul PDF, di samping Fill/Sign.
- Sebelum masuk selalu ada peringatan Bahasa Indonesia: layout bisa
  bergeser (font/jarak), hasil disimpan sebagai salinan baru di
  `Download/OfficeKu`, file asli tidak diubah.
- Simpan selalu salinan baru `<nama>-edit-teks-<waktu>.pdf` di
  `Download/OfficeKu` lewat MediaStore. Tab bekerja di salinan privat
  (GrantType.PRIVATE_COPY) jadi jalur simpan biasa tidak bisa menimpa file
  asli. Tulis hasil lewat ekspor PDF Draw, bukan save format Draw.
- Nama OfficeKu, package `com.oryn.dokumenku`, tema terang/gelap
  hitam-putih, modul scan ML Kit, dan signing dari secrets tidak berubah.
  Versi naik ke 1.2.0 (versionCode 16).

## Instal menimpa / data

Instal menimpa aja, jangan uninstall: package dan kunci tanda tangan sama,
data/sesi tetap. File asli PDF tidak pernah ditimpa mode ini.

## Bukti di luar HP (bukan tes HP, bukan APK)

Sampel PGRI_SMPN6BKS_81.pdf dikerjakan di salinan: diimpor LibreOffice
Draw, teks aslinya terbaca sebagai teks yang bisa diedit, satu kata diubah
("Hebat" -> "HebatKu"), diekspor lagi jadi PDF 1 halaman ukuran sama
(1152 x 768 pt), teks hasil terbaca "Guru HebatKu". Hash file asli sebelum
dan sesudah sama (34773e58...3316ec). Ini bukti jalur mesinnya, bukan bukti
APK Android; build lokal Gradle masih terblokir di lingkungan Six, jadi APK
lahir dari CI dan di-QC Ziggy sebelum ke Oryn.

## Batasan jujur

- Layout bisa bergeser: font yang tidak ada di HP diganti font lain, jarak
  dan posisi tulisan bisa berubah, terutama PDF poster/desain seperti
  sampel PGRI. Cek hasil salinan sebelum dipakai.
- PDF hasil scan/gambar tidak punya teks asli, jadi tidak ada teks yang
  bisa diedit di mode ini (pakai mode anotasi/scan).
- PDF terkunci kata sandi / bertanda tangan digital: tanda tangan bisa
  tidak valid lagi di salinan hasil edit; file asli tetap utuh.

## Yang harus diverifikasi CI/Ziggy

1. CI build assembleArm64-v8aRelease lolos, signing dari secrets, bukan debug.
2. APK terinstal menimpa versi sebelumnya, data/sesi tetap.
3. "Edit teks asli" dari Home dan dari toolbar PDF membuka Draw, peringatan
   layout tampil, teks asli bisa diubah, simpan menghasilkan salinan baru di
   Download/OfficeKu dan file asli tidak berubah (cek hash/isi).
4. Mode anotasi lama, scan ML Kit, tema gelap/terang tetap jalan.
