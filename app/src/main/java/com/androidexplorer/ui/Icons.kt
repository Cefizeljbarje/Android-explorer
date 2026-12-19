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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.androidexplorer.fs.FileKind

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

fun FileKind.tint(): Color = when (this) {
    FileKind.FOLDER -> Color(0xFFFFB300)
    FileKind.IMAGE -> Color(0xFF43A047)
    FileKind.VIDEO -> Color(0xFFE53935)
    FileKind.AUDIO -> Color(0xFF8E24AA)
    FileKind.TEXT, FileKind.DOC -> Color(0xFF1E88E5)
    FileKind.CODE -> Color(0xFF546E7A)
    FileKind.PDF -> Color(0xFFD32F2F)
    FileKind.SHEET -> Color(0xFF2E7D32)
    FileKind.SLIDES -> Color(0xFFEF6C00)
    FileKind.ARCHIVE -> Color(0xFF6D4C41)
    FileKind.APK -> Color(0xFF7CB342)
    FileKind.OTHER -> Color(0xFF78909C)
}
