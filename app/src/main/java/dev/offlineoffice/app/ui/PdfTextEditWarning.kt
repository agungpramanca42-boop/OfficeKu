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
 * OfficeKu "Edit teks asli" entry: checks the PDF's page count/size first (light PDFium
 * engine), then warns in Indonesian that the layout may shift and saving always makes a
 * new copy. A heavy PDF (many pages — the 24-page case that stopped the Office engine
 * with a black screen in 1.2.0) is never opened whole in Draw: the user picks a page
 * range of at most [PdfTextEditGuard.MAX_PAGES] pages, or falls back to annotation mode.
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
                            "Hasil simpan jadi salinan baru berisi halaman pilihan itu saja " +
                                "di Download/OfficeKu. Layout bisa bergeser, file asli tidak diubah. " +
                                "Buat ganti satu-dua kata saja, mode anotasi punya \"Ganti teks\" " +
                                "yang ringan: tekan lama kata-katanya lalu ketuk Ganti teks.",
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { range?.let(::open) }, enabled = range != null && !opening) {
                        Text(if (opening) "Membuka…" else "Edit halaman ini saja")
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { onDismiss(); onOpenAnnotation() }) { Text("Mode anotasi") }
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
                    "Teks asli di PDF ini (${current.pageCount} halaman, ${current.sizeMb} MB) " +
                        "akan bisa diubah langsung (bukan cuma tambah teks di atasnya).\n\n" +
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
                TextButton(onClick = { open(null) }, enabled = !opening) {
                    Text(if (opening) "Membuka…" else "Lanjut edit teks asli")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { onDismiss(); onOpenAnnotation() }) { Text("Mode anotasi") }
                    TextButton(onClick = onDismiss) { Text("Batal") }
                }
            },
        )
    }
}
