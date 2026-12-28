// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.offlineoffice.app.doc.PdfTextEditGuard
import dev.offlineoffice.app.tabs.TabManager
import kotlinx.coroutines.launch

/**
 * OfficeKu "Edit teks asli" entry. Main path since 1.4.0 is direct per-page text
 * editing in PDF mode (long-press a word, "Ganti teks"): glyphs are edited in the PDF
 * itself, any page count, no Draw import. Draw import stopped the Office engine on
 * Oryn's phone for the dense tagged Rapor PDF even at a 1-3 page range, so Draw is
 * only a backup here, behind this warning, for PDFs where it is proven to open.
 */
@Composable
fun PdfTextEditEntryDialog(
    tabs: TabManager,
    uri: Uri,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    onOpenAnnotation: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var assessment by remember(uri) { mutableStateOf<PdfTextEditGuard.Assessment?>(null) }
    var checkError by remember(uri) { mutableStateOf<String?>(null) }
    var fromText by remember(uri) { mutableStateOf("1") }
    var toText by remember(uri) { mutableStateOf("") }
    var opening by remember(uri) { mutableStateOf(false) }

    LaunchedEffect(uri) {
        runCatching { tabs.assessPdfTextEdit(uri) }
            .onSuccess { result ->
                assessment = result
                val suggested = PdfTextEditGuard.suggestedRange(result.pageCount)
                fromText = suggested.first.toString()
                toText = suggested.last.toString()
            }
            .onFailure { checkError = it.message ?: "PDF ini tidak bisa dibaca." }
    }

    fun open(range: IntRange?) {
        if (opening) return
        opening = true
        scope.launch {
            runCatching { tabs.openPdfTextEdit(uri, range) }
                .onSuccess {
                    if (range != null) {
                        onMessage(
                            "Membuka halaman ${range.first}-${range.last} untuk edit teks asli. " +
                                "Hasil simpan jadi salinan baru berisi halaman itu saja di Download/OfficeKu.",
                        )
                    }
                    onDismiss()
                }
                .onFailure {
                    opening = false
                    onMessage("Gagal membuka mode edit teks asli: ${it.message}")
                }
        }
    }

    val current = assessment
    when {
        checkError != null -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Edit teks asli tidak bisa dibuka") },
            text = { Text(checkError!!) },
            confirmButton = {
                TextButton(onClick = { onDismiss(); onOpenAnnotation() }) { Text("Buka mode anotasi") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
        )
        current == null -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Edit teks asli PDF") },
            text = {
                Row {
                    CircularProgressIndicator()
                    Spacer(Modifier.width(16.dp))
                    Text("Memeriksa jumlah halaman PDF dulu, supaya mesinnya tidak berhenti di tengah…")
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
        )
        current.level == PdfTextEditGuard.Level.TOO_HEAVY -> {
            val range = PdfTextEditGuard.parseRange(fromText, toText, current.pageCount)
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("PDF ini berat untuk edit teks asli") },
                text = {
                    Column {
                        Text(PdfTextEditGuard.tooHeavyMessage(current))
                        Spacer(Modifier.height(12.dp))
                        Text("Halaman yang mau diedit (maksimal ${PdfTextEditGuard.MAX_PAGES} halaman):")
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = fromText,
                                onValueChange = { fromText = it.filter(Char::isDigit).take(5) },
                                label = { Text("Dari") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(12.dp))
                            OutlinedTextField(
                                value = toText,
                                onValueChange = { toText = it.filter(Char::isDigit).take(5) },
                                label = { Text("Sampai") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (range == null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Rentangnya belum pas: isi 1 sampai ${current.pageCount}, " +
                                    "maksimal ${PdfTextEditGuard.MAX_PAGES} halaman sekali edit.",
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Cara utama sekarang edit langsung per halaman di mode PDF: " +
                                "tekan lama kata-katanya lalu ketuk \"Ganti teks\". Itu jalan " +
                                "buat PDF berapa pun halamannya, tanpa mesin Draw. " +
                                "Draw di bawah ini cuma cadangan: di PDF padat seperti rapor, " +
                                "mesinnya pernah berhenti walau cuma 1-3 halaman. " +
                                "Hasil simpan Draw jadi salinan baru berisi halaman pilihan " +
                                "itu saja di Download/OfficeKu, layout bisa bergeser, " +
                                "file asli tidak diubah.",
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { onDismiss(); onOpenAnnotation() }) {
                        Text("Edit langsung di mode PDF")
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { range?.let(::open) }, enabled = range != null && !opening) {
                            Text(if (opening) "Membuka…" else "Tetap coba Draw (cadangan)")
                        }
                        TextButton(onClick = onDismiss) { Text("Batal") }
                    }
                },
            )
        }
        else -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Edit teks asli PDF?") },
            text = {
                Text(
                    "Cara utama: edit langsung per halaman di mode PDF (tekan lama kata, " +
                        "ketuk \"Ganti teks\"), jalan buat PDF berapa pun halamannya.\n\n" +
                        "Draw di sini cuma cadangan buat ubah layout bebas. Teks asli di PDF " +
                        "ini (${current.pageCount} halaman, ${current.sizeMb} MB) akan dibuka " +
                        "di Draw (bukan cuma tambah teks di atasnya).\n\n" +
                        (if (current.level == PdfTextEditGuard.Level.SLOW) {
                            "PDF ini lumayan banyak halamannya, membukanya bisa agak lama. " +
                                "Kalau mesinnya berhenti, jangan Reload berkali-kali: kembali " +
                                "lalu edit per rentang halaman atau pakai mode anotasi.\n\n"
                        } else {
                            ""
                        }) +
                        "Perhatian: tampilan/layout bisa bergeser, misalnya font atau jarak " +
                        "tulisan berubah, terutama di PDF poster/desain.\n\n" +
                        "Hasilnya selalu disimpan sebagai salinan baru di folder " +
                        "Download/OfficeKu. File aslinya tidak akan diubah.",
                )
            },
            confirmButton = {
                TextButton(onClick = { onDismiss(); onOpenAnnotation() }) {
                    Text("Edit langsung di mode PDF")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { open(null) }, enabled = !opening) {
                        Text(if (opening) "Membuka…" else "Tetap coba Draw (cadangan)")
                    }
                    TextButton(onClick = onDismiss) { Text("Batal") }
                }
            },
        )
    }
}
