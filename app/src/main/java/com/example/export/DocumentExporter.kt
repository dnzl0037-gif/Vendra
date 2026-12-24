package com.example.export

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.example.core.DateFormatter
import com.example.core.MoneyFormatter
import com.example.data.local.*
import java.io.File
import java.io.FileOutputStream

/**
 * Generates real PDF receipts and invoices into app cache and shares them via Android's share sheet
 * (compatible with WhatsApp, Email, etc.) using scoped FileProvider — zero broad storage permission.
 */
object DocumentExporter {
    fun shareSalePdf(
        context: Context,
        workspace: WorkspaceEntity,
        sale: SaleEntity,
        lines: List<SaleLineItemEntity>,
        payments: List<PaymentEntity>,
    ) {
        val file = buildPdf(
            context = context,
            fileName = "${sale.receiptNumber}.pdf",
            title = "RECEIPT",
            docNumber = sale.receiptNumber,
            status = sale.status,
            workspace = workspace,
            customerName = sale.customerNameSnapshot,
            dateLabel = "Date: ${DateFormatter.formatDateTime(sale.createdAtUtc)}",
            lineRows = lines.map { Triple("${it.nameSnapshot}", "${it.quantity} × ${MoneyFormatter.format(it.unitPriceMinor, sale.currency)}", MoneyFormatter.format(it.lineTotalMinor, sale.currency)) },
            subtotal = MoneyFormatter.format(sale.subtotalMinor, sale.currency),
            discount = if (sale.discountMinor > 0L) "-${MoneyFormatter.format(sale.discountMinor, sale.currency)}" else null,
            tax = if (sale.taxMinor > 0L) MoneyFormatter.format(sale.taxMinor, sale.currency) else null,
            total = MoneyFormatter.format(sale.totalMinor, sale.currency),
            paid = MoneyFormatter.format(sale.paidMinor, sale.currency),
            balance = MoneyFormatter.format((sale.totalMinor - sale.paidMinor).coerceAtLeast(0L), sale.currency),
            paymentLines = payments.map { "${PaymentMethod.label(it.method)}${if (it.reference.isNotBlank()) " (${it.reference})" else ""}: ${MoneyFormatter.format(it.amountMinor, it.currency)}" },
            notes = sale.notes,
        )
        shareFile(context, file, "application/pdf", "Share receipt ${sale.receiptNumber}")
    }

    fun shareInvoicePdf(
        context: Context,
        workspace: WorkspaceEntity,
        invoice: InvoiceEntity,
        lines: List<InvoiceLineItemEntity>,
    ) {
        val title = if (invoice.type == InvoiceType.QUOTATION) "QUOTATION" else "INVOICE"
        val file = buildPdf(
            context = context,
            fileName = "${invoice.docNumber}.pdf",
            title = title,
            docNumber = invoice.docNumber,
            status = invoice.status,
            workspace = workspace,
            customerName = invoice.customerNameSnapshot,
            dateLabel = "Issued: ${DateFormatter.formatShortDate(invoice.createdAtUtc)}  •  Due: ${DateFormatter.formatShortDate(invoice.dueDateUtc)}",
            lineRows = lines.map { Triple(it.nameSnapshot, "${it.quantity} × ${MoneyFormatter.format(it.unitPriceMinor, invoice.currency)}", MoneyFormatter.format(it.lineTotalMinor, invoice.currency)) },
            subtotal = MoneyFormatter.format(invoice.subtotalMinor, invoice.currency),
            discount = if (invoice.discountMinor > 0L) "-${MoneyFormatter.format(invoice.discountMinor, invoice.currency)}" else null,
            tax = if (invoice.taxMinor > 0L) MoneyFormatter.format(invoice.taxMinor, invoice.currency) else null,
            total = MoneyFormatter.format(invoice.totalMinor, invoice.currency),
            paid = if (invoice.paidMinor > 0L) MoneyFormatter.format(invoice.paidMinor, invoice.currency) else null,
            balance = if (invoice.type == InvoiceType.INVOICE) MoneyFormatter.format((invoice.totalMinor - invoice.paidMinor).coerceAtLeast(0L), invoice.currency) else null,
            paymentLines = emptyList(),
            notes = invoice.notes,
        )
        shareFile(context, file, "application/pdf", "Share ${invoice.docNumber}")
    }

    fun shareSaleText(
        context: Context,
        workspace: WorkspaceEntity,
        sale: SaleEntity,
        lines: List<SaleLineItemEntity>,
        payments: List<PaymentEntity>,
    ) {
        val sb = StringBuilder()
        sb.appendLine("*${workspace.name}*")
        if (workspace.phone.isNotBlank()) sb.appendLine(workspace.phone)
        sb.appendLine("Receipt: ${sale.receiptNumber} (${sale.status})")
        sb.appendLine("Date: ${DateFormatter.formatDateTime(sale.createdAtUtc)}")
        sb.appendLine("Customer: ${sale.customerNameSnapshot}")
        sb.appendLine("------------------------")
        lines.forEach {
            sb.appendLine("${it.quantity}× ${it.nameSnapshot}  ${MoneyFormatter.format(it.lineTotalMinor, sale.currency)}")
        }
        sb.appendLine("------------------------")
        if (sale.discountMinor > 0L) sb.appendLine("Discount: -${MoneyFormatter.format(sale.discountMinor, sale.currency)}")
        if (sale.taxMinor > 0L) sb.appendLine("${workspace.taxLabel}: ${MoneyFormatter.format(sale.taxMinor, sale.currency)}")
        sb.appendLine("TOTAL: ${MoneyFormatter.format(sale.totalMinor, sale.currency)}")
        sb.appendLine("Paid: ${MoneyFormatter.format(sale.paidMinor, sale.currency)}")
        val bal = (sale.totalMinor - sale.paidMinor).coerceAtLeast(0L)
        if (bal > 0L) sb.appendLine("Balance Due: ${MoneyFormatter.format(bal, sale.currency)}")
        if (payments.isNotEmpty()) {
            sb.appendLine("Payments:")
            payments.forEach {
                sb.appendLine("• ${PaymentMethod.label(it.method)}: ${MoneyFormatter.format(it.amountMinor, it.currency)}${if (it.reference.isNotBlank()) " [${it.reference}]" else ""}")
            }
        }
        if (workspace.receiptFooter.isNotBlank()) sb.appendLine("\n${workspace.receiptFooter}")

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Receipt ${sale.receiptNumber} — ${workspace.name}")
            putExtra(Intent.EXTRA_TEXT, sb.toString())
        }
        context.startActivity(Intent.createChooser(intent, "Share receipt"))
    }

    fun buildSalesCsv(sales: List<SaleEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("ReceiptNumber,DateUTC,Customer,Currency,Subtotal,Discount,Tax,Total,Paid,Balance,Status")
        sales.forEach { s ->
            val bal = (s.totalMinor - s.paidMinor).coerceAtLeast(0L)
            sb.appendLine(
                listOf(
                    s.receiptNumber,
                    DateFormatter.formatDateTime(s.createdAtUtc),
                    s.customerNameSnapshot,
                    s.currency,
                    MoneyFormatter.formatPlainDecimal(s.subtotalMinor),
                    MoneyFormatter.formatPlainDecimal(s.discountMinor),
                    MoneyFormatter.formatPlainDecimal(s.taxMinor),
                    MoneyFormatter.formatPlainDecimal(s.totalMinor),
                    MoneyFormatter.formatPlainDecimal(s.paidMinor),
                    MoneyFormatter.formatPlainDecimal(bal),
                    s.status
                ).joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" }
            )
        }
        return sb.toString()
    }

    private fun buildPdf(
        context: Context,
        fileName: String,
        title: String,
        docNumber: String,
        status: String,
        workspace: WorkspaceEntity,
        customerName: String,
        dateLabel: String,
        lineRows: List<Triple<String, String, String>>,
        subtotal: String,
        discount: String?,
        tax: String?,
        total: String,
        paid: String?,
        balance: String?,
        paymentLines: List<String>,
        notes: String,
    ): File {
        val doc = PdfDocument()
        val pageHeight = (540 + lineRows.size * 28 + paymentLines.size * 18).coerceAtLeast(620)
        val pageInfo = PdfDocument.PageInfo.Builder(380, pageHeight, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas = page.canvas

        val cobalt = Color.rgb(29, 78, 216)
        val ink = Color.rgb(15, 23, 42)
        val muted = Color.rgb(100, 116, 139)
        val linePaint = Paint().apply { color = Color.rgb(226, 232, 240); strokeWidth = 1f }
        val bannerPaint = Paint().apply { color = cobalt }

        canvas.drawRect(0f, 0f, 380f, 10f, bannerPaint)

        val h1 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 18f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val badge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cobalt; textSize = 11f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 10.5f }
        val bodyBold = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 10.5f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 9.5f }
        val rightBody = Paint(body).apply { textAlign = Paint.Align.RIGHT }
        val rightBold = Paint(bodyBold).apply { textAlign = Paint.Align.RIGHT }

        var y = 38f
        canvas.drawText(workspace.name, 24f, y, h1)
        canvas.drawText(title, 356f - badge.measureText(title), y, badge)
        y += 16f
        if (workspace.address.isNotBlank()) { canvas.drawText(workspace.address, 24f, y, sub); y += 13f }
        if (workspace.phone.isNotBlank()) { canvas.drawText(workspace.phone, 24f, y, sub); y += 13f }
        y += 6f
        canvas.drawLine(24f, y, 356f, y, linePaint)
        y += 18f

        canvas.drawText("$docNumber  •  $status", 24f, y, bodyBold)
        y += 15f
        canvas.drawText(dateLabel, 24f, y, sub)
        y += 14f
        canvas.drawText("Bill to: $customerName", 24f, y, body)
        y += 16f
        canvas.drawLine(24f, y, 356f, y, linePaint)
        y += 18f

        canvas.drawText("ITEM", 24f, y, sub)
        canvas.drawText("AMOUNT", 356f - sub.measureText("AMOUNT"), y, sub)
        y += 14f

        lineRows.forEach { (name, qtyPrice, amt) ->
            canvas.drawText(name.take(34), 24f, y, body)
            canvas.drawText(amt, 356f, y, rightBody)
            y += 12f
            canvas.drawText(qtyPrice, 24f, y, sub)
            y += 16f
        }

        canvas.drawLine(24f, y, 356f, y, linePaint)
        y += 18f

        canvas.drawText("Subtotal", 24f, y, sub); canvas.drawText(subtotal, 356f, y, rightBody); y += 15f
        if (discount != null) { canvas.drawText("Discount", 24f, y, sub); canvas.drawText(discount, 356f, y, rightBody); y += 15f }
        if (tax != null) { canvas.drawText(workspace.taxLabel, 24f, y, sub); canvas.drawText(tax, 356f, y, rightBody); y += 15f }

        val totalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 13f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val totalRight = Paint(totalPaint).apply { textAlign = Paint.Align.RIGHT }
        y += 4f
        canvas.drawText("Total", 24f, y, totalPaint); canvas.drawText(total, 356f, y, totalRight); y += 18f
        if (paid != null) { canvas.drawText("Paid", 24f, y, sub); canvas.drawText(paid, 356f, y, rightBold); y += 15f }
        if (balance != null) { canvas.drawText("Balance", 24f, y, sub); canvas.drawText(balance, 356f, y, rightBold); y += 15f }

        if (paymentLines.isNotEmpty()) {
            y += 8f
            canvas.drawText("PAYMENT ALLOCATIONS", 24f, y, sub); y += 14f
            paymentLines.forEach { line ->
                canvas.drawText(line.take(52), 24f, y, body); y += 14f
            }
        }
        if (notes.isNotBlank()) {
            y += 10f
            canvas.drawText("Notes: ${notes.take(54)}", 24f, y, sub); y += 14f
        }
        y += 18f
        canvas.drawLine(24f, y, 356f, y, linePaint); y += 16f
        canvas.drawText(workspace.receiptFooter.take(56), 24f, y, sub); y += 12f
        canvas.drawText("VENDRA — Clarity in every transaction.", 24f, y, badge)

        doc.finishPage(page)

        val dir = File(context.cacheDir, "shared_docs").apply { mkdirs() }
        val outFile = File(dir, fileName)
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    private fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }
}
