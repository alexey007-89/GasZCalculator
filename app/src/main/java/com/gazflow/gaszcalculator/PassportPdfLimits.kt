package com.gazflow.gaszcalculator

import kotlin.math.floor
import kotlin.math.sqrt

internal object PassportPdfLimits {
    const val MAX_BYTES = 25L * 1024 * 1024
    const val MAX_PAGES = 100
    const val MAX_EDGE = 3200
    const val MAX_PIXELS = 6_000_000L

    data class RasterSize(val width: Int, val height: Int)

    fun validateBytes(size: Long) {
        when {
            size < 0 -> throw PassportImportException("Не удалось определить размер PDF. Сохраните файл на устройстве и выберите его снова.")
            size == 0L -> throw PassportImportException("Выбранный PDF пустой.")
            size > MAX_BYTES -> throw PassportImportException("PDF больше 25 МБ. Выберите меньший файл с нужной страницей.")
        }
    }

    fun validatePageCount(count: Int): Int {
        if (count !in 1..MAX_PAGES) throw PassportImportException("PDF должен содержать от 1 до 100 страниц.")
        return count
    }

    /** The selection shown to the person is one-based; PdfRenderer uses zero-based indexes. */
    fun pageIndex(text: String, count: Int): Int? = text.trim().toIntOrNull()
        ?.takeIf { count in 1..MAX_PAGES && it in 1..count }?.minus(1)

    fun rasterSize(widthPt: Int, heightPt: Int): RasterSize {
        if (widthPt < 1 || heightPt < 1) throw PassportImportException("Некорректный размер страницы PDF.")
        val area = widthPt.toDouble() * heightPt.toDouble()
        val scale = minOf(MAX_EDGE.toDouble() / maxOf(widthPt, heightPt), sqrt(MAX_PIXELS / area))
        val width = floor(widthPt * scale).toInt().coerceAtMost(MAX_EDGE)
        val height = floor(heightPt * scale).toInt().coerceAtMost(MAX_EDGE)
        if (width < 64 || height < 64 || width.toLong() * height.toLong() > MAX_PIXELS) {
            throw PassportImportException("Неподдерживаемые пропорции страницы PDF. Выберите чёткое фото нужной страницы.")
        }
        return RasterSize(width, height)
    }
}
