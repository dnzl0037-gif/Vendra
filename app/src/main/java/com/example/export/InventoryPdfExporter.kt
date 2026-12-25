package com.example.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import com.example.core.DateFormatter
import com.example.core.MoneyFormatter
import com.example.data.local.ProductEntity
import com.example.data.local.WorkspaceEntity
import com.example.inventory.InventoryFieldDef
import com.example.inventory.InventoryTemplateSchema
import com.example.inventory.InventoryTemplates
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Generates real multi-page Inventory PDF reports from actual workspace records,
 * supports in-app page rendering for preview, SAF saving, and FileProvider sharing.
 */
object InventoryPdfExporter {
    private const val PAGE_WIDTH = 842 // A4 landscape points
    private const val PAGE_HEIGHT = 595
    private const val MARGIN = 28f

    fun generateInventoryPdf(
        context: Context,
        workspace: WorkspaceEntity,
        products: List<ProductEntity>,
        template: InventoryTemplateSchema,
    ): File {
        val doc = PdfDocument()
        val visibleCols = template.fields.filter { it.visible }.ifEmpty { InventoryTemplates.protectedCoreFieldDefs }
        val usableWidth = PAGE_WIDTH - MARGIN * 2
        val totalDefinedWidth = visibleCols.sumOf { it.columnWidthDp }.coerceAtLeast(1).toFloat()
        val colWidths = visibleCols.map { (it.columnWidthDp / totalDefinedWidth) * usableWidth }

        val cobalt = Color.rgb(29, 78, 216)
        val ink = Color.rgb(15, 23, 42)
        val muted = Color.rgb(100, 116, 139)
        val lowBg = Color.rgb(254, 243, 199)
        val headerBg = Color.rgb(241, 245, 249)
        val linePaint = Paint().apply { color = Color.rgb(226, 232, 240); strokeWidth = 1f }

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textSize = 16f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 9.5f }
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textSize = 8.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 8.5f }
        val bannerPaint = Paint().apply { color = cobalt }
        val rowBgPaint = Paint()

        val activeStocked = products.filter { !it.isArchived && !it.isService }
        val totalValuation = activeStocked.sumOf { it.stockQty.coerceAtLeast(0).toLong() * it.costMinor }
        val totalRetail = activeStocked.sumOf { it.stockQty.coerceAtLeast(0).toLong() * it.priceMinor }
        val lowStockCount = activeStocked.count { it.stockQty <= it.lowStockThreshold }
        val rowHeight = 20f

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        var canvas = page.canvas
        var y = 0f

        fun drawPageHeader() {
            canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 8f, bannerPaint)
            y = 32f
            canvas.drawText("${workspace.name} — Inventory Report", MARGIN, y, titlePaint)
            val stamp = "Generated: ${DateFormatter.formatDateTime(System.currentTimeMillis())} • Page $pageNumber"
            canvas.drawText(stamp, PAGE_WIDTH - MARGIN - subtitlePaint.measureText(stamp), y, subtitlePaint)
            y += 15f
            val summary = "Template: ${template.name}  |  Items: ${products.size}  |  Low Stock: $lowStockCount  |  Cost Valuation: ${MoneyFormatter.format(totalValuation, workspace.baseCurrency)}  |  Retail Value: ${MoneyFormatter.format(totalRetail, workspace.baseCurrency)}"
            canvas.drawText(summary, MARGIN, y, subtitlePaint)
            y += 16f

            // Table column header
            rowBgPaint.color = headerBg
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 22f, rowBgPaint)
            var x = MARGIN
            visibleCols.forEachIndexed { idx, col ->
                canvas.drawText(fitText(col.label, colWidths[idx] - 8f, headerPaint), x + 4f, y + 14f, headerPaint)
                x += colWidths[idx]
            }
            y += 22f
            canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
        }

        drawPageHeader()

        if (products.isEmpty()) {
            canvas.drawText("No inventory items match the selected filter.", MARGIN + 8f, y + 22f, subtitlePaint)
        } else {
            products.forEach { product ->
                if (y + rowHeight > PAGE_HEIGHT - 36f) {
                    canvas.drawText("VENDRA — Local-first inventory export", MARGIN, PAGE_HEIGHT - 16f, subtitlePaint)
                    doc.finishPage(page)
                    pageNumber++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                    canvas = page.canvas
                    drawPageHeader()
                }
                val isLow = !product.isService && !product.isArchived && product.stockQty <= product.lowStockThreshold
                if (isLow) {
                    rowBgPaint.color = lowBg
                    canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + rowHeight, rowBgPaint)
                }
                val customValues = InventoryTemplates.decodeCustomValues(product.customFieldsJson)
                var x = MARGIN
                visibleCols.forEachIndexed { idx, col ->
                    val text = readCellValue(product, col, customValues)
                    canvas.drawText(fitText(text, colWidths[idx] - 8f, cellPaint), x + 4f, y + 13.5f, cellPaint)
                    x += colWidths[idx]
                }
                y += rowHeight
                canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
            }
        }

        canvas.drawText("VENDRA — Local-first inventory export (actual records)", MARGIN, PAGE_HEIGHT - 16f, subtitlePaint)
        doc.finishPage(page)

        val dir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
        val safeName = workspace.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "workspace" }
        val outFile = File(dir, "vendra_inventory_${safeName}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun renderPdfPreviewPages(file: File, maxPages: Int = 8): List<Bitmap> = runCatching {
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(fd)
        val pages = mutableListOf<Bitmap>()
        val count = renderer.pageCount.coerceAtMost(maxPages)
        for (i in 0 until count) {
            val page = renderer.openPage(i)
            val scale = 1.4f
            val bmp = Bitmap.createBitmap(
                (page.width * scale).toInt().coerceAtLeast(1),
                (page.height * scale).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            bmp.eraseColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()
            pages.add(bmp)
        }
        renderer.close()
        fd.close()
        pages
    }.getOrDefault(emptyList())

    fun copyPdfToUri(context: Context, pdfFile: File, targetUri: Uri): Result<Unit> = runCatching {
        context.contentResolver.openOutputStream(targetUri)?.use { out ->
            FileInputStream(pdfFile).use { input -> input.copyTo(out) }
        } ?: error("Could not open destination file.")
    }

    fun sharePdf(context: Context, pdfFile: File, title: String = "Share Inventory PDF") {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    fun readCellValue(
        product: ProductEntity,
        field: InventoryFieldDef,
        customValues: Map<String, String>,
    ): String = when (field.key) {
        "name" -> product.name
        "sku" -> product.sku.ifBlank { "—" }
        "barcode" -> product.barcode.ifBlank { "—" }
        "serialNumber" -> product.serialNumber.ifBlank { "—" }
        "category" -> product.category
        "supplierName" -> product.supplierName.ifBlank { "—" }
        "stockQty" -> if (product.isService) "Service" else "${product.stockQty}"
        "unit" -> product.unit
        "lowStockThreshold" -> if (product.isService) "—" else "${product.lowStockThreshold}"
        "costMinor" -> MoneyFormatter.format(product.costMinor, product.currency)
        "priceMinor" -> MoneyFormatter.format(product.priceMinor, product.currency)
        else -> customValues[field.key].orEmpty().ifBlank { "—" }
    }

    private fun fitText(text: String, maxWidth: Float, paint: Paint): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }
}
