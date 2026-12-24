package com.gazflow.gaszcalculator.desktop

import java.awt.image.BufferedImage
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.min
import kotlin.math.sqrt
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer

internal object DesktopPdfPassport {
    private const val MAX_BYTES = 25L * 1024 * 1024
    private const val MAX_PAGES = 100
    private const val MAX_SIDE = 3200f
    private const val MAX_PIXELS = 6_000_000.0

    fun pageCount(path: Path): Int = open(path) { it.numberOfPages }

    fun render(path: Path, page: Int): BufferedImage = open(path) { document -> render(document, page) }

    /** Keep only the current rendered image, keeping one document open for the entire scan. */
    fun <T> readPages(path: Path, page: Int?, beforePage: (Int, Int) -> Unit, read: (BufferedImage) -> T): List<Pair<Int, T>> = open(path) { document ->
        val selected = if (page == null) 1..document.numberOfPages else {
            require(page in 1..document.numberOfPages) { "Номер страницы вне диапазона PDF." }
            page..page
        }
        selected.map { number ->
            beforePage(number, document.numberOfPages)
            val image = render(document, number)
            number to try { read(image) } finally { image.flush() }
        }
    }

    private fun render(document: PDDocument, page: Int): BufferedImage {
        require(page in 1..document.numberOfPages) { "Номер страницы вне диапазона PDF." }
        val box = document.getPage(page - 1).cropBox
        val width = box.width
        val height = box.height
        require(width.isFinite() && height.isFinite() && width > 0 && height > 0) {
            "Некорректный размер страницы PDF."
        }
        val scale = minOf(300f / 72f, MAX_SIDE / maxOf(width, height),
            sqrt(MAX_PIXELS / width.toDouble() / height.toDouble()).toFloat())
        require(min(width, height) * scale >= 2f) { "Некорректный размер страницы PDF." }
        return PDFRenderer(document).apply { isSubsamplingAllowed = true }
            .renderImage(page - 1, scale, ImageType.RGB)
    }

    private fun <T> open(path: Path, use: (PDDocument) -> T): T {
        require(Files.isRegularFile(path)) { "Выберите обычный PDF-файл." }
        try {
            require(Files.size(path) in 1..MAX_BYTES) { "Размер PDF должен быть не больше 25 МБ; пустой файл не поддерживается." }
            return Loader.loadPDF(path.toFile()).use { document ->
                require(!document.isEncrypted) { "Защищённый PDF не поддерживается. Выберите незашифрованную копию." }
                require(document.numberOfPages in 1..MAX_PAGES) { "PDF должен содержать от 1 до 100 страниц." }
                use(document)
            }
        } catch (_: InvalidPasswordException) {
            throw IllegalArgumentException("PDF защищён паролем. Выберите незашифрованную копию.")
        } catch (e: IOException) {
            throw IllegalArgumentException("Не удалось открыть или прочитать страницу PDF. Проверьте, что файл не повреждён.", e)
        }
    }
}
