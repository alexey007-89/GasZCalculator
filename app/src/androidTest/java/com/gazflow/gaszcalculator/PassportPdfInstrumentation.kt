package com.gazflow.gaszcalculator

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import java.io.File

/** Runs against the real Android PdfRenderer and bundled Tesseract without extra test dependencies. */
class PassportPdfInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        try {
            testSelectedPageOnlyAndReviewDraft()
            testCorruptAndUnboundedPdf()
            finish(Activity.RESULT_OK, Bundle().apply { putString("stream", "\nPASSPORT_PDF_SMOKE_OK twoPages=true reviewRequired=true\n") })
        } catch (error: Throwable) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("stream", error.stackTraceToString()) })
        }
    }

    fun testSelectedPageOnlyAndReviewDraft() {
        val context = targetContext
        val pdf = File.createTempFile("gasz-synthetic-passport-", ".pdf", context.cacheDir)
        try {
            val document = PdfDocument()
            try {
                listOf("80.00" to "20.00", "98.50" to "1.50").forEachIndexed { index, (methane, ethane) ->
                    val page = document.startPage(PdfDocument.PageInfo.Builder(1200, 620, index + 1).create())
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.BLACK
                        textSize = 42f
                        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                    }
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawText("метан", 170f, 195f, paint)
                    page.canvas.drawText(methane, 995f, 195f, paint)
                    page.canvas.drawText("этан", 170f, 372f, paint)
                    page.canvas.drawText(ethane, 995f, 372f, paint)
                    document.finishPage(page)
                }
                pdf.outputStream().use { document.writeTo(it) }
            } finally { document.close() }
            val uri = Uri.fromFile(pdf)
            check(PassportPdfReader.pageCount(context, uri) == 2)
            val first = PassportPdfReader.readPage(context, uri, 0, 2)
            val second = PassportPdfReader.readPage(context, uri, 1, 2)
            check(first.shares.getValue("ch4").percent.compareTo("80.00".toBigDecimal()) == 0)
            check(second.shares.getValue("ch4").percent.compareTo("98.50".toBigDecimal()) == 0)
            check(second.shares.getValue("c2h6").percent.compareTo("1.50".toBigDecimal()) == 0)
            check(first.conflicts.isEmpty() && second.conflicts.isEmpty())
            val progress = mutableSetOf<Int>()
            val all = PassportPdfReader.readAll(context, uri, 2) { progress += it }
            check(progress == setOf(1, 2))
            check(all.conflicts == setOf("ch4", "c2h6") && all.shares.isEmpty())
            check(all.sourcePages["ch4"] == setOf(1, 2))
            check(all.completeTablePages == setOf(1, 2))
            check(PassportDraft.from(all).inputFor("ch4") == "")
            check(runCatching { PassportPdfReader.readAll(context, uri, 2) { throw java.util.concurrent.CancellationException() } }.exceptionOrNull() is java.util.concurrent.CancellationException)
            val draft = PassportDraft.from(second)
            check(draft.unfilledKeys(COMPONENTS.map { it.key }).isNotEmpty()) // OCR review still requires missing fields.
            check(runCatching { PassportPdfReader.readPage(context, uri, 2, 2) }.exceptionOrNull() is PassportImportException)
        } finally { pdf.delete() }
    }

    fun testCorruptAndUnboundedPdf() {
        val context = targetContext
        val file = File.createTempFile("gasz-invalid-pdf-", ".pdf", context.cacheDir)
        try {
            file.writeText("not a PDF")
            check(runCatching { PassportPdfReader.pageCount(context, Uri.fromFile(file)) }.isFailure)
            check(runCatching { PassportPdfLimits.validateBytes(PassportPdfLimits.MAX_BYTES + 1) }.isFailure)
            check(runCatching { PassportPdfLimits.validatePageCount(101) }.isFailure)
            check(PassportPdfLimits.pageIndex("0", 2) == null)
            check(PassportPdfLimits.pageIndex("3", 2) == null)
            check(PassportPdfLimits.pageIndex("2", 2) == 1)
            val size = PassportPdfLimits.rasterSize(595, 842)
            check(maxOf(size.width, size.height) <= PassportPdfLimits.MAX_EDGE)
            check(size.width.toLong() * size.height <= PassportPdfLimits.MAX_PIXELS)
        } finally { file.delete() }
    }
}
