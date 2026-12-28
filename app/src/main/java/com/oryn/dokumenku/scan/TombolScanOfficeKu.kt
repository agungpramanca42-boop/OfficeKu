package com.oryn.dokumenku.scan

import android.net.Uri
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/** Tombol scan siap pasang di layar Compose basis fork. */
@Composable
fun TombolScanOfficeKu(
    simpanJpegPerHalaman: Boolean,
    onHasilScan: (pdfUri: Uri, jumlahHalaman: Int) -> Unit,
    onPesan: (String) -> Unit,
) {
    val scanner = rememberDocumentScannerState(
        saveJpegPages = simpanJpegPerHalaman,
        onSuccess = { hasil ->
            onHasilScan(hasil.pdfUri, hasil.pageCount)
            if (hasil.jpegFailureCount > 0) {
                onPesan(
                    "PDF hasil scan tersimpan. " +
                        "${hasil.jpegFailureCount} gambar halaman gagal disimpan."
                )
            }
        },
        onCancelled = {},
        onError = { pesanError -> onPesan(pesanError) },
    )
    Button(onClick = scanner.start, enabled = !scanner.isBusy) {
        Text(if (scanner.isBusy) "Memindai..." else "Scan dokumen")
    }
}
