// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.ui.viewers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import dev.offlineoffice.app.session.DocumentSession
import dev.offlineoffice.app.session.OfficeSession
import dev.offlineoffice.app.session.PdfSession
import dev.offlineoffice.app.session.TextSession
import dev.offlineoffice.app.ui.viewers.pdf.PdfViewer

/** Shows the viewer/editor for a loaded session. Keyed so each tab keeps its own UI state. */
@Composable
fun DocumentHost(
    session: DocumentSession,
    onSave: () -> Unit,
    onReload: () -> Unit,
    /** OfficeKu: open this PDF in Draw ("Edit teks asli") instead of annotation mode. */
    onEditPdfText: () -> Unit = {},
    /** OfficeKu crash exits for the Office engine screen (no Reload loop). */
    reloadAttempts: Int = 0,
    onGoHome: () -> Unit = {},
    onCloseTab: () -> Unit = {},
    onOpenAnnotation: (() -> Unit)? = null,
) {
    key(session) {
        when (session) {
            is PdfSession -> PdfViewer(session, onEditPdfText)
            is TextSession -> TextEditorView(session)
            is OfficeSession -> OfficeView(
                session, onSave, onReload,
                reloadAttempts = reloadAttempts,
                onGoHome = onGoHome,
                onCloseTab = onCloseTab,
                onOpenAnnotation = onOpenAnnotation,
            )
        }
    }
}
