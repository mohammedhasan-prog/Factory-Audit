package com.factoryaudit.data.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.factoryaudit.domain.export.CsvFormatter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

interface CsvFileExporter {
    suspend fun writeCsvToCache(fileName: String, csvContent: String): Uri
}

@Singleton
class AndroidCsvFileExporter @Inject constructor(
    @ApplicationContext private val context: Context,
) : CsvFileExporter {

    override suspend fun writeCsvToCache(fileName: String, csvContent: String): Uri =
        withContext(Dispatchers.IO) {
            val exportDir = File(context.cacheDir, EXPORTS_DIR).apply {
                if (!exists()) mkdirs()
            }
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val file = File(exportDir, safeName)
            val contentWithBom = if (csvContent.startsWith(CsvFormatter.UTF8_BOM)) {
                csvContent
            } else {
                CsvFormatter.UTF8_BOM + csvContent
            }
            file.writeBytes(contentWithBom.toByteArray(StandardCharsets.UTF_8))

            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file,
            )
        }

    companion object {
        private const val EXPORTS_DIR = "exports"
    }
}

fun createCsvShareIntent(uri: Uri, subject: String, chooserTitle: String): Intent {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(sendIntent, chooserTitle)
}
