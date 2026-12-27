package com.androidexplorer.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.TextSnippet
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import com.androidexplorer.fs.FileKind
import com.androidexplorer.ui.theme.LocalDarkTheme

fun FileKind.icon(): ImageVector = when (this) {
    FileKind.FOLDER -> Icons.Filled.Folder
    FileKind.IMAGE -> Icons.Filled.Image
    FileKind.VIDEO -> Icons.Filled.VideoFile
    FileKind.AUDIO -> Icons.Filled.AudioFile
    FileKind.TEXT -> Icons.AutoMirrored.Filled.TextSnippet
    FileKind.CODE -> Icons.Filled.Code
    FileKind.PDF -> Icons.Filled.PictureAsPdf
    FileKind.DOC -> Icons.Filled.Description
    FileKind.SHEET -> Icons.Filled.GridOn
    FileKind.SLIDES -> Icons.Filled.Slideshow
    FileKind.ARCHIVE -> Icons.Filled.Archive
    FileKind.APK -> Icons.Filled.Android
    FileKind.OTHER -> Icons.AutoMirrored.Filled.InsertDriveFile
}

private fun FileKind.base(): Color = when (this) {
    FileKind.FOLDER -> Color(0xFF2F6FDE)
    FileKind.IMAGE -> Color(0xFF1F9D62)
    FileKind.VIDEO -> Color(0xFFD6455D)
    FileKind.AUDIO -> Color(0xFF8A4FD0)
    FileKind.TEXT, FileKind.DOC -> Color(0xFF2B7BD6)
    FileKind.CODE -> Color(0xFF52687A)
    FileKind.PDF -> Color(0xFFCF3B33)
    FileKind.SHEET -> Color(0xFF1E8449)
    FileKind.SLIDES -> Color(0xFFD9691E)
    FileKind.ARCHIVE -> Color(0xFF9A6B2F)
    FileKind.APK -> Color(0xFF4C9A2A)
    FileKind.OTHER -> Color(0xFF6B7A88)
}

/** Barva vrste datoteke, na temni podlagi posvetljena; mape so v barvi poudarka. */
@Composable
fun FileKind.tint(): Color = when {
    this == FileKind.FOLDER -> MaterialTheme.colorScheme.primary
    LocalDarkTheme.current -> lerp(base(), Color.White, 0.38f)
    else -> base()
}
