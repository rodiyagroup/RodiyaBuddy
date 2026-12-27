package com.rodiyabuddy.app

import android.content.Context
import android.net.Uri
import android.text.Html
import java.io.File
import java.util.zip.ZipInputStream

object BookParser {

    /**
     * EPUB file (jo asal mein ZIP hoti hai) se HTML/XHTML chapters nikal kar
     * clean plain text banata hai taaki 4 eye-friendly themes mein padh sakein.
     */
    fun extractEpubText(context: Context, uri: Uri): String {
        val sb = StringBuilder()
        try {
            val inputStream = context.contentResolver.openInputStream(uri) ?: return ""
            val zip = ZipInputStream(inputStream)
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name.lowercase()
                if (!entry.isDirectory && (name.endsWith(".xhtml") || name.endsWith(".html") || name.endsWith(".htm"))) {
                    val rawHtml = zip.bufferedReader().readText()
                    val clean = Html.fromHtml(rawHtml, Html.FROM_HTML_MODE_LEGACY).toString().trim()
                    if (clean.length > 20) {
                        sb.append(clean).append("\n\n")
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
            zip.close()
        } catch (e: Exception) {
            return "EPUB read error: ${e.message}"
        }
        return sb.toString().ifBlank { "Is EPUB file mein readable text nahi mila." }
    }

    /**
     * PDF file ko active profile ke books folder mein binary copy karta hai
     * taaki Android ke built-in PdfRenderer ya external viewer se khol sakein.
     */
    fun copyPdfToProfile(context: Context, uri: Uri, destDir: File, fileName: String): File? {
        return try {
            if (!destDir.exists()) destDir.mkdirs()
            val outFile = File(destDir, fileName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            outFile
        } catch (e: Exception) {
            null
        }
    }
}
