// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.ui.viewers.pdf

import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.offlineoffice.app.session.PdfSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * OfficeKu "Alat PDF" (PDF Studio-like tools, no paywall/login): page numbers, watermark
 * text, extract text to a .txt copy in Download/OfficeKu, and document info. Page tools
 * edit the open document and make Save default to a new file, so the original is untouched
 * unless the user explicitly overwrites it. Merge/split/rotate/delete/reorder/extract
 * pages and save-as-images already live in the Pages sheet; form fill, sign, annotate and
 * highlight already live in the toolbar.
 */
@Composable
fun PdfToolsDialog(session: PdfSession, onDismiss: () -> Unit, onMessage: (String) -> Unit, onAdvancedDraw: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var watermark by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun run(label: String, block: suspend () -> Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            val ok = runCatching { block() }.getOrDefault(false)
            busy = false
            onMessage(
                if (ok) "$label selesai. Simpan sebagai file baru supaya file asli tidak berubah."
                else "$label gagal. File asli tidak berubah.",
            )
            if (ok) onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Alat PDF") },
        text = {
            Column {
                Text(
                    "Dokumen ini ${session.pageSizes.size} halaman. " +
                        "Gabung/pisah/putar/hapus/urutkan halaman ada di tombol halaman (kotak-kotak) " +
                        "di toolbar; isi formulir, tanda tangan, dan anotasi juga di toolbar.",
                )
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { run("Nomor halaman") { session.addPageNumbers() } }, enabled = !busy) {
                    Text("Tambah nomor halaman")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = watermark,
                    onValueChange = { watermark = it.take(40) },
                    label = { Text("Teks watermark") },
                    singleLine = true,
                )
                TextButton(
                    onClick = { run("Watermark") { session.addWatermark(watermark) } },
                    enabled = !busy && watermark.isNotBlank(),
                ) { Text("Tambah watermark") }
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = {
                        if (busy) return@TextButton
                        busy = true
                        scope.launch {
                            val name = runCatching {
                                val text = session.allText()
                                check(text.isNotBlank()) { "tidak ada teks" }
                                val base = session.documentName.substringBeforeLast('.').ifBlank { "dokumen" }
                                val fileName = "$base-teks.txt"
                                withContext(Dispatchers.IO) {
                                    val resolver = context.contentResolver
                                    val values = ContentValues().apply {
                                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                                        put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                                        put(
                                            MediaStore.MediaColumns.RELATIVE_PATH,
                                            Environment.DIRECTORY_DOWNLOADS + "/OfficeKu",
                                        )
                                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                                    }
                                    val collection =
                                        MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                                    val uri = resolver.insert(collection, values)
                                        ?: error("gagal membuat file")
                                    try {
                                        resolver.openOutputStream(uri)?.use {
                                            it.write(text.toByteArray(Charsets.UTF_8))
                                        } ?: error("gagal membuka file")
                                        resolver.update(
                                            uri,
                                            ContentValues().apply {
                                                put(MediaStore.MediaColumns.IS_PENDING, 0)
                                            },
                                            null, null,
                                        )
                                    } catch (e: Exception) {
                                        resolver.delete(uri, null, null)
                                        throw e
                                    }
                                }
                                fileName
                            }.getOrNull()
                            busy = false
                            onMessage(
                                if (name != null) "Teks tersimpan sebagai $name di Download/OfficeKu."
                                else "Tidak ada teks yang bisa diambil (PDF ini mungkin hasil scan/gambar).",
                            )
                            if (name != null) onDismiss()
                        }
                    },
                    enabled = !busy,
                ) { Text("Ambil semua teks (.txt)") }
                if (onAdvancedDraw != null) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Lanjutan: edit layout bebas pakai mesin Draw. Ini cadangan saja, " +
                            "mesinnya pernah berhenti di PDF padat. Untuk ganti kata, " +
                            "tekan lama kata lalu \"Ganti teks\" jauh lebih ringan.",
                    )
                    TextButton(onClick = { onDismiss(); onAdvancedDraw() }, enabled = !busy) {
                        Text("Coba Draw (lanjutan/cadangan)")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
    )
}

/** Dialog for the lightweight "Ganti teks" replacement of a text selection. */
@Composable
fun ReplaceTextDialog(
    original: String,
    onDismiss: () -> Unit,
    onReplace: (String) -> Unit,
) {
    var text by remember(original) { mutableStateOf(original.trim()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ganti teks") },
        text = {
            Column {
                Text(
                    "Huruf teks terpilih dihapus sungguhan dari PDF dan diganti tulisan " +
                        "baru di posisi dan ukuran aslinya, berapa pun halamannya, tanpa " +
                        "mesin Draw. Simpan sebagai file baru di Download/OfficeKu supaya " +
                        "file asli tidak berubah. Font bisa sedikit beda kalau huruf baru " +
                        "tidak ada di font aslinya.",
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(500) },
                    label = { Text("Teks baru") },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onReplace(text) }, enabled = text.isNotBlank()) { Text("Ganti") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}
