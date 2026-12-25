package com.example.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Renders up to [maxPages] pages of a scanned PDF using Android's built-in PdfRenderer
 * and extracts text locally via ML Kit OCR. Zero cloud uploads.
 */
object PdfOcrHelper {
    fun extractScannedPdfText(context: Context, pdfBytes: ByteArray, maxPages: Int = 3): String {
        val temp = File(context.cacheDir, "tmp_import_ocr_${System.currentTimeMillis()}.pdf")
        return try {
            temp.writeBytes(pdfBytes)
            val pfd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            val sb = StringBuilder()
            val pageCount = renderer.pageCount.coerceAtMost(maxPages)
            for (i in 0 until pageCount) {
                val page = renderer.openPage(i)
                val scale = 2.0f
                val bmp = Bitmap.createBitmap(
                    (page.width * scale).toInt().coerceAtLeast(1),
                    (page.height * scale).toInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()
                val pageText = runBlocking { MlKitScannerService.recognizeText(bmp) }
                    .getOrDefault("")
                if (pageText.isNotBlank()) {
                    sb.appendLine(pageText)
                }
                bmp.recycle()
            }
            renderer.close()
            pfd.close()
            sb.toString().trim()
        } catch (_: Throwable) {
            ""
        } finally {
            runCatching { temp.delete() }
        }
    }
}
