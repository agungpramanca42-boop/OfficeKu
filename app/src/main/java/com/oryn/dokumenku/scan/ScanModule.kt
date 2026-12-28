package com.oryn.dokumenku.scan

import android.app.Activity
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Modul scan OfficeKu untuk kerangka Kotlin + Jetpack Compose basis fork
 * Libreon (package com.oryn.dokumenku, minSdk 31 / Android 12).
 *
 * Cara pasang di layar Compose:
 *
 *   val startScan = rememberDocumentScanner(
 *       saveJpegPages = pilihanJpegUser,
 *       onSuccess = { hasil -> /* tampilkan hasil.pdfUri di daftar file */ },
 *       onCancelled = { /* kembali, tanpa pesan error */ },
 *       onError = { pesan -> /* tampilkan pesan bahasa manusia di layar */ },
 *   )
 *   Button(onClick = startScan) { Text("Scan dokumen") }
 *
 * Kalau UI perlu tahu status sibuk untuk mematikan tombol sementara, pakai
 * rememberDocumentScannerState(...) yang mengembalikan DocumentScanner
 * berisi start dan isBusy.
 *
 * Hasil utama PDF. JPEG per halaman hanya diminta dan disimpan kalau user
 * memilihnya, karena meminta dua format sekaligus menambah waktu proses.
 * Batas halaman jelas: maksimal 50 halaman per scan.
 * Hasil akhir disalin ke Download/OfficeKu dengan nama terbaca manusia,
 * contoh "Scan 28 Des 2026 06.15.30.pdf", jadi kelihatan di pengelola file dan
 * tidak hilang kalau aplikasi dicopot.
 */

data class ScanResult(
    val pdfUri: Uri,
    val jpegUris: List<Uri>,
    val pageCount: Int,
    /** JPEG pilihan yang gagal disimpan; PDF utama tetap berhasil. */
    val jpegFailureCount: Int = 0,
)

private const val PAGE_LIMIT = 50
private const val FOLDER_NAME = "OfficeKu"

/** Pegangan modul scan untuk UI: fungsi mulai dan status sibuknya. */
class DocumentScanner internal constructor(
    val start: () -> Unit,
    val isBusy: Boolean,
)

/**
 * Cakupan simpan yang tidak ikut batal kalau layar Compose ditutup di tengah
 * proses, supaya file hasil scan tidak tertinggal setengah jadi berstatus
 * pending di MediaStore.
 */
private val scanSaveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Uraikan bungkus ContextWrapper sampai ketemu Activity-nya. */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun rememberDocumentScanner(
    saveJpegPages: Boolean = false,
    onSuccess: (ScanResult) -> Unit,
    onCancelled: () -> Unit,
    onError: (String) -> Unit,
): () -> Unit = rememberDocumentScannerState(
    saveJpegPages = saveJpegPages,
    onSuccess = onSuccess,
    onCancelled = onCancelled,
    onError = onError,
).start

@Composable
fun rememberDocumentScannerState(
    saveJpegPages: Boolean = false,
    onSuccess: (ScanResult) -> Unit,
    onCancelled: () -> Unit,
    onError: (String) -> Unit,
): DocumentScanner {
    val context = LocalContext.current
    val currentOnSuccess by rememberUpdatedState(onSuccess)
    val currentOnCancelled by rememberUpdatedState(onCancelled)
    val currentOnError by rememberUpdatedState(onError)
    val currentSaveJpegPages by rememberUpdatedState(saveJpegPages)
    var scanInProgress by remember { mutableStateOf(false) }
    var disposed by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose { disposed = true }
    }

    fun canCallback(): Boolean {
        if (disposed) return false
        val activity = context.findActivity() ?: return true
        return !activity.isFinishing && !activity.isDestroyed
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        when (result.resultCode) {
            Activity.RESULT_CANCELED -> {
                scanInProgress = false
                if (canCallback()) currentOnCancelled()
            }
            Activity.RESULT_OK -> {
                val scanResult = result.data?.let {
                    GmsDocumentScanningResult.fromActivityResultIntent(it)
                }
                if (scanResult == null) {
                    scanInProgress = false
                    if (canCallback()) {
                        currentOnError("Hasil scan tidak terbaca. Coba scan lagi ya.")
                    }
                } else {
                    val appContext = context.applicationContext
                    scanSaveScope.launch {
                        try {
                            val saved = saveScanResult(appContext, scanResult)
                            withContext(Dispatchers.Main) {
                                scanInProgress = false
                                if (canCallback()) currentOnSuccess(saved)
                            }
                        } catch (e: CancellationException) {
                            // Pembatalan bukan error simpan; jangan laporkan ke user.
                            // Reset status sibuk dibungkus NonCancellable supaya
                            // tetap jalan walau coroutine-nya sudah batal.
                            withContext(NonCancellable + Dispatchers.Main) {
                                scanInProgress = false
                            }
                            throw e
                        } catch (e: IOException) {
                            withContext(Dispatchers.Main) {
                                scanInProgress = false
                                if (canCallback()) {
                                    currentOnError(
                                        "Hasil scan gagal disimpan ke folder Download/OfficeKu. " +
                                            "Periksa ruang penyimpanan HP, lalu coba lagi.",
                                    )
                                }
                            }
                        } catch (e: RuntimeException) {
                            withContext(Dispatchers.Main) {
                                scanInProgress = false
                                if (canCallback()) {
                                    currentOnError(
                                        "Hasil scan gagal disimpan ke folder Download/OfficeKu. " +
                                            "Periksa ruang penyimpanan HP, lalu coba lagi.",
                                    )
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                scanInProgress = false
                if (canCallback()) currentOnError("Scan belum selesai. Coba lagi ya.")
            }
        }
    }

    // Sengaja tidak di-remember: lambda ini membaca status sibuk dan callback
    // terbaru setiap kali tombol ditekan.
    val start: () -> Unit = {
            val activity = context.findActivity()
            if (scanInProgress) {
                // Tombol ditekan dua kali: alur scan yang jalan jangan didobel.
            } else if (activity == null) {
                // Jalur gagal wajib tetap memberi pesan, jangan diam saja.
                currentOnError("Layar scan gagal dibuka. Coba lagi sebentar lagi ya.")
            } else {
                scanInProgress = true
                val optionsBuilder = GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setPageLimit(PAGE_LIMIT)
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                if (currentSaveJpegPages) {
                    optionsBuilder.setResultFormats(
                        GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                        GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
                    )
                } else {
                    optionsBuilder.setResultFormats(
                        GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
                    )
                }
                GmsDocumentScanning.getClient(optionsBuilder.build())
                    .getStartScanIntent(activity)
                    .addOnSuccessListener { intentSender ->
                        try {
                            launcher.launch(
                                IntentSenderRequest.Builder(intentSender).build(),
                            )
                        } catch (e: RuntimeException) {
                            scanInProgress = false
                            if (canCallback()) currentOnError(
                                "Layar scan gagal dibuka. Coba lagi sebentar lagi ya.",
                            )
                        }
                    }
                    .addOnFailureListener {
                        scanInProgress = false
                        if (canCallback()) currentOnError(
                            "Fitur scan masih disiapkan Google Play services. " +
                                "Scan pertama butuh internet untuk mengunduh modelnya, " +
                                "jadi pastikan internet menyala, tunggu sebentar, lalu coba lagi.",
                        )
                    }
            }
    }
    return DocumentScanner(start = start, isBusy = scanInProgress)
}

private fun saveScanResult(
    context: Context,
    scanResult: GmsDocumentScanningResult,
): ScanResult {
    val baseName = "Scan " + SimpleDateFormat(
        "d MMM yyyy HH.mm.ss",
        Locale("id", "ID"),
    ).format(Date())

    val pdf = scanResult.pdf
    val pdfSource = pdf?.uri
        ?: throw IOException("Scan result has no PDF")
    val savedPdf = copyToDownloads(
        context.contentResolver,
        pdfSource,
        "$baseName.pdf",
        "application/pdf",
    )

    val savedJpegs = mutableListOf<Uri>()
    var jpegFailureCount = 0
    val pages = scanResult.pages.orEmpty()
    pages.forEachIndexed { index, page ->
        page.imageUri?.let { imageUri ->
            try {
                savedJpegs += copyToDownloads(
                    context.contentResolver,
                    imageUri,
                    "$baseName halaman ${index + 1}.jpg",
                    "image/jpeg",
                )
            } catch (e: IOException) {
                // JPEG hanya pilihan; kegagalannya jangan menggagalkan PDF utama.
                jpegFailureCount++
            } catch (e: RuntimeException) {
                jpegFailureCount++
            }
        }
    }

    val pageCount = when {
        pdf.pageCount > 0 -> pdf.pageCount
        pages.isNotEmpty() -> pages.size
        else -> 1
    }
    return ScanResult(savedPdf, savedJpegs, pageCount, jpegFailureCount)
}

/** Salin URI sementara ML Kit ke Download/OfficeKu lewat MediaStore. */
private fun copyToDownloads(
    resolver: ContentResolver,
    source: Uri,
    displayName: String,
    mimeType: String,
): Uri {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
        put(
            MediaStore.MediaColumns.RELATIVE_PATH,
            Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER_NAME,
        )
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val collection = MediaStore.Downloads.getContentUri(
        MediaStore.VOLUME_EXTERNAL_PRIMARY,
    )
    val destination = resolver.insert(collection, values)
        ?: throw IOException("MediaStore insert returned null")
    try {
        val input = resolver.openInputStream(source)
            ?: throw IOException("Input stream is null")
        val output = resolver.openOutputStream(destination)
            ?: throw IOException("Output stream is null")
        input.use { ins -> output.use { outs -> ins.copyTo(outs) } }
        val done = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        resolver.update(destination, done, null, null)
        return destination
    } catch (e: IOException) {
        resolver.delete(destination, null, null)
        throw e
    } catch (e: RuntimeException) {
        resolver.delete(destination, null, null)
        throw IOException(e)
    }
}
