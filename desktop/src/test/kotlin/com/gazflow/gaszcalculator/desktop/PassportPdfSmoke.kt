package com.gazflow.gaszcalculator.desktop

import com.gazflow.gaszcalculator.PassportComposition
import com.gazflow.gaszcalculator.PassportDraft
import com.gazflow.gaszcalculator.PassportShare
import java.util.concurrent.CancellationException
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.encryption.AccessPermission
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory

fun main(args: Array<String>) {
    val directory = Files.createTempDirectory("gasz-pdf-smoke-")
    val valid = directory.resolve("two-pages.pdf")
    val encrypted = directory.resolve("protected.pdf")
    val malformed = directory.resolve("malformed.pdf")
    val oversized = directory.resolve("oversized.pdf")
    val many = directory.resolve("too-many-pages.pdf")
    val distributed = directory.resolve("distributed.pdf")
    try {
        createSyntheticPassportPdf(valid)
        check(DesktopPdfPassport.pageCount(valid) == 2)
        assertPage(valid, 1, "98.50", "1.50")
        assertPage(valid, 2, "95.50", "4.50")
        val contradicted = DesktopPassportReader.readPdfReport(valid)
        check(contradicted.composition.shares.isEmpty() && contradicted.composition.conflicts == setOf("ch4", "c2h6")) { contradicted.toString() }
        check(contradicted.suspectedDifferentPassports && contradicted.pagesByComponent.getValue("ch4") == listOf(1, 2))
        check(PassportDraft.from(contradicted.composition).inputFor("ch4").isBlank())
        createSyntheticPassportPdf(distributed, listOf(listOf("метан" to "98.50"), listOf("этан" to "1.50"), listOf("метан" to "98.5"), emptyList()))
        val visited = mutableListOf<Int>()
        val joined = DesktopPassportReader.readPdfReport(distributed) { page, _ -> visited += page }
        check(visited == listOf(1, 2, 3, 4))
        check(joined.composition.conflicts.isEmpty() && joined.composition.shares.size == 2) { joined.toString() }
        check(joined.composition.shares.getValue("ch4").percent.compareTo("98.50".toBigDecimal()) == 0)
        check(joined.composition.shares.getValue("c2h6").percent.compareTo("1.50".toBigDecimal()) == 0)
        check(joined.pagesByComponent.getValue("ch4") == listOf(1, 3) && joined.emptyPages == listOf(4))
        check(!joined.suspectedDifferentPassports && PassportDraft.from(joined.composition).inputFor("c3h8").isBlank())
        val cancellation = runCatching { DesktopPassportReader.readPdfReport(distributed) { page, _ -> if (page == 2) throw CancellationException() } }.exceptionOrNull()
        check(cancellation is CancellationException)
        fun share(value: String, below: Boolean = false) = PassportShare(value.toBigDecimal(), below)
        fun page(vararg shares: Pair<String, PassportShare>, c6: Boolean = false, conflicts: Set<String> = emptySet()) =
            PassportComposition(shares.toMap(), c6, conflicts)
        val merge = mergePdfPages(listOf(
            1 to page("ch4" to share("98.50"), "c6h14" to share("0.10"), "n2" to share("0.01", true)),
            2 to page("ch4" to share("98.5"), "c6h14" to share("0.1"), "n2" to share("0.01"), c6 = true),
            3 to page("c6h14" to share("0.1"), "n2" to share("0.01")),
            4 to page("ch4" to share("98.50"), conflicts = setOf("c2h6"))))
        check(merge.composition.shares.keys == setOf("ch4") && merge.composition.conflicts == setOf("c6h14", "n2", "c2h6"))
        check(!merge.composition.usesC6Plus && merge.suspectedDifferentPassports)
        check(merge.pagesByComponent.getValue("n2") == listOf(1, 2, 3))
        expectRejection("Номер страницы") { DesktopPdfPassport.render(valid, 3) }
        Files.writeString(malformed, "%PDF-1.7\ninvalid test PDF")
        expectRejection("не повреждён") { DesktopPdfPassport.pageCount(malformed) }
        RandomAccessFile(oversized.toFile(), "rw").use { it.setLength(25L * 1024 * 1024 + 1) }
        expectRejection("25 МБ") { DesktopPdfPassport.pageCount(oversized) }
        PDDocument().use { document ->
            repeat(101) { document.addPage(PDPage()) }
            document.save(many.toFile())
        }
        expectRejection("100 страниц") { DesktopPdfPassport.pageCount(many) }
        PDDocument().use { document ->
            document.addPage(PDPage())
            document.protect(StandardProtectionPolicy("fixture-owner", "fixture-password", AccessPermission()))
            document.save(encrypted.toFile())
        }
        expectRejection("защищён паролем") { DesktopPdfPassport.pageCount(encrypted) }
        args.singleOrNull()?.let {
            Files.copy(valid, Path.of(it))
            Files.copy(distributed, Path.of(it).resolveSibling("gasz-distributed.pdf"))
        }
        println("PDF OCR: page selection, sequential 4-page merge, equal/conflicting duplicates, blank page, missing fields, C6+/trace conflicts, cancellation, wrong/corrupted/encrypted/oversized/page limit passed")
    } finally {
        listOf(valid, encrypted, malformed, oversized, many, distributed, directory).forEach(Files::deleteIfExists)
    }
}

private fun assertPage(path: Path, page: Int, methane: String, ethane: String) {
    val fields = DesktopPassportReader.readPdf(path, page)
    check(fields.conflicts.isEmpty()) { fields.toString() }
    check(fields.shares.size == 2) { fields.toString() }
    check(fields.shares.getValue("ch4").percent.compareTo(methane.toBigDecimal()) == 0) { fields.toString() }
    check(fields.shares.getValue("c2h6").percent.compareTo(ethane.toBigDecimal()) == 0) { fields.toString() }
}

private fun expectRejection(text: String, block: () -> Any) {
    val error = runCatching { block() }.exceptionOrNull()
    check(error is IllegalArgumentException && error.message.orEmpty().contains(text)) { "Wrong error: $error" }
}

private fun createSyntheticPassportPdf(path: Path, pages: List<List<Pair<String, String>>> = listOf(
    listOf("метан" to "98.50", "этан" to "1.50"), listOf("метан" to "95.50", "этан" to "4.50"))) {
    PDDocument().use { document ->
        pages.forEach { rows ->
            val image = BufferedImage(1200, 620, BufferedImage.TYPE_INT_RGB)
            image.createGraphics().let { g ->
                try {
                    g.color = Color.WHITE
                    g.fillRect(0, 0, image.width, image.height)
                    g.color = Color.BLACK
                    g.font = Font("SansSerif", Font.PLAIN, 42)
                    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                    rows.forEachIndexed { index, (name, value) ->
                        g.drawString(name, 170, 195 + 177 * index)
                        g.drawString(value, 995, 195 + 177 * index)
                    }
                } finally { g.dispose() }
            }
            val page = PDPage(PDRectangle(288f, 148.8f))
            document.addPage(page)
            PDPageContentStream(document, page).use {
                it.drawImage(LosslessFactory.createFromImage(document, image), 0f, 0f, 288f, 148.8f)
            }
            image.flush()
        }
        document.save(path.toFile())
    }
}
