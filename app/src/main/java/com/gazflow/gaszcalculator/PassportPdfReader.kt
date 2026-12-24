package com.gazflow.gaszcalculator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import java.io.FileNotFoundException
import java.io.IOException

/** Local, read-only PDF import. Original documents and rendered pages are never copied to app storage. */
internal object PassportPdfReader {
    fun pageCount(context: Context, uri: Uri): Int = try {
        withRenderer(context, uri) { renderer -> PassportPdfLimits.validatePageCount(renderer.pageCount) }
    } catch (_: OutOfMemoryError) {
        throw PassportImportException("Не хватает памяти для открытия PDF. Выберите меньший файл или используйте фото.")
    }

    fun readPage(context: Context, uri: Uri, index: Int, expectedPageCount: Int): PassportComposition {
        try {
            return withRenderer(context, uri) { renderer ->
                val count = PassportPdfLimits.validatePageCount(renderer.pageCount)
                if (count != expectedPageCount || index !in 0 until count) {
                    throw PassportImportException("Страницы PDF изменились. Выберите документ заново.")
                }
                // Reuse the same recognizer, ambiguity handling and column fallback as photo import.
                // Only the single explicitly selected page can enter the OCR result.
                PassportPhotoReader.readBitmapPages(context, 1,
                    "Не удалось прочитать состав на выбранной странице PDF. Проверьте номер и качество страницы или используйте чёткое фото.") {
                    renderPage(renderer, index)
                }
            }
        } catch (_: OutOfMemoryError) {
            throw PassportImportException("Не хватает памяти для чтения страницы PDF. Закройте другие приложения или используйте чёткое фото.")
        }
    }

    fun readAll(context: Context, uri: Uri, expectedPageCount: Int, onProgress: (Int) -> Unit = {}): PassportComposition {
        try {
            return withRenderer(context, uri) { renderer ->
                val count = PassportPdfLimits.validatePageCount(renderer.pageCount)
                if (count != expectedPageCount) throw PassportImportException("Страницы PDF изменились. Выберите документ заново.")
                PassportPhotoReader.readIndependentPages(context, count, onProgress) { renderPage(renderer, it) }
            }
        } catch (_: OutOfMemoryError) {
            throw PassportImportException("Не хватает памяти для чтения PDF. Выберите одну страницу или используйте фото.")
        }
    }

    private fun renderPage(renderer: PdfRenderer, index: Int): Bitmap = renderer.openPage(index).use { page ->
        val size = PassportPdfLimits.rasterSize(page.width, page.height)
        val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.WHITE)
            val matrix = Matrix().apply { setScale(size.width.toFloat() / page.width, size.height.toFloat() / page.height) }
            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        } catch (error: Throwable) {
            bitmap.recycle()
            throw error
        }
    }

    private fun <T> withRenderer(context: Context, uri: Uri, action: (PdfRenderer) -> T): T {
        val descriptor = try {
            context.contentResolver.openFileDescriptor(uri, "r")
        } catch (_: SecurityException) {
            throw PassportImportException("Нет доступа к PDF. Выберите файл заново.")
        } catch (_: FileNotFoundException) {
            throw PassportImportException("Не удалось открыть выбранный PDF. Проверьте, что файл доступен на устройстве.")
        } ?: throw PassportImportException("Не удалось открыть выбранный PDF.")

        // PdfRenderer owns the descriptor only after successful creation.
        val renderer = try {
            PassportPdfLimits.validateBytes(descriptor.statSize)
            PdfRenderer(descriptor)
        } catch (error: Throwable) {
            runCatching { descriptor.close() }
            throw when (error) {
                is PassportImportException -> error
                is SecurityException -> PassportImportException("PDF защищён паролем или использует неподдерживаемую защиту. Выберите доступную копию.")
                is IllegalArgumentException -> PassportImportException("PDF недоступен для чтения по страницам. Сохраните файл на устройстве и выберите его заново.")
                is IOException -> PassportImportException("Не удалось прочитать PDF. Файл повреждён или не поддерживается.")
                else -> error
            }
        }
        return renderer.use(action)
    }
}
