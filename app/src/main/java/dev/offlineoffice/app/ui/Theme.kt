// SPDX-License-Identifier: GPL-3.0-or-later
package dev.offlineoffice.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import dev.offlineoffice.app.doc.DocumentKind

/** Whether the current theme is dark; documents follow it (an Office page switches with it). */
val LocalDarkTheme = staticCompositionLocalOf { false }

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    // OfficeKu: clean light theme, black-and-white dark theme (no dynamic colour).
    val colors = if (dark) darkColorScheme(
        primary = Color.White, onPrimary = Color.Black,
        background = Color.Black, onBackground = Color.White,
        surface = Color(0xFF111111), onSurface = Color.White,
        surfaceVariant = Color(0xFF222222), onSurfaceVariant = Color(0xFFCCCCCC),
        outline = Color(0xFF555555),
    ) else lightColorScheme(
        primary = Color.Black, onPrimary = Color.White,
        background = Color.White, onBackground = Color.Black,
        surface = Color.White, onSurface = Color.Black,
        surfaceVariant = Color(0xFFF2F2F2), onSurfaceVariant = Color(0xFF444444),
        outline = Color(0xFFBBBBBB),
    )
    CompositionLocalProvider(LocalDarkTheme provides dark) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}

val DocumentKind.icon: ImageVector
    get() = when (this) {
        DocumentKind.PDF, DocumentKind.PDF_TEXT_EDIT -> Icons.Outlined.PictureAsPdf
        DocumentKind.WORD -> Icons.Outlined.Description
        DocumentKind.SPREADSHEET -> Icons.Outlined.TableChart
        DocumentKind.PRESENTATION -> Icons.Outlined.Slideshow
        DocumentKind.MARKDOWN -> Icons.AutoMirrored.Outlined.Article
        DocumentKind.CSV -> Icons.Outlined.GridOn
        DocumentKind.TEXT -> Icons.Outlined.TextSnippet
    }
