package com.androidexplorer.util

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.androidexplorer.fs.MimeUtil
import java.io.File

object FileOpener {
    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)

    fun open(context: Context, file: File, mimeOverride: String? = null, chooser: Boolean = false) {
        val mime = mimeOverride ?: MimeUtil.mimeOf(file.name)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uriFor(context, file), mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(if (chooser) Intent.createChooser(intent, "Odpri z").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else intent)
        } catch (e: ActivityNotFoundException) {
            if (mime != "*/*") open(context, file, "*/*", true)
            else Toast.makeText(context, "Ni aplikacije za odpiranje te datoteke", Toast.LENGTH_SHORT).show()
        } catch (e: RuntimeException) {
            // Npr. ciljna aplikacija zavrne dostop.
            Toast.makeText(context, "Datoteke ni mogoče odpreti: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun share(context: Context, files: List<File>) {
        if (files.isEmpty()) return
        val uris = ArrayList(files.map { uriFor(context, it) })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = MimeUtil.mimeOf(files[0].name)
                putExtra(Intent.EXTRA_STREAM, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Deli").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun copyText(context: Context, label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Kopirano v odložišče", Toast.LENGTH_SHORT).show()
    }
}
