// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * OfficeKu "Edit teks asli": shown before a PDF is opened in the LibreOffice Draw engine.
 * Original text becomes editable there, but Draw re-lays the page out, so the user is told
 * plainly (in Indonesian) that the layout may shift and that saving always makes a new copy.
 */
@Composable
fun PdfTextEditWarningDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit teks asli PDF?") },
        text = {
            Text(
                "Teks asli di PDF ini akan bisa diubah langsung (bukan cuma tambah teks di atasnya).\n\n" +
                    "Perhatian: tampilan/layout bisa bergeser, misalnya font atau jarak tulisan berubah, " +
                    "terutama di PDF poster/desain.\n\n" +
                    "Hasilnya selalu disimpan sebagai salinan baru di folder Download/OfficeKu. " +
                    "File aslinya tidak akan diubah.",
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Lanjut edit teks asli") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
    )
}
