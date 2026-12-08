package com.gazflow.gaszcalculator

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

internal object PassportPhotoReader {
    fun read(context: Context, photos: List<Uri>): PassportComposition {
        val modelDirectory = prepareModel(context)
        val engine = TessBaseAPI()
        try {
            check(engine.init(modelDirectory.absolutePath, "rus"))
            engine.pageSegMode = TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
            val componentNames = COMPONENTS.associate { it.key to it.label }
            val pages = photos.map { uri -> readPage(context.contentResolver, uri, engine, columnsOnly = false) }
            val primary = GasPassport.parse(pages, componentNames)
            if (primary.shares.keys.containsAll(componentNames.keys)) return primary
            val combined = run {
                // Lines and borders in scanned tables can merge adjacent cells during OCR.
                // Retry the two relevant columns separately, keeping their page coordinates.
                val columns = photos.map { uri -> readPage(context.contentResolver, uri, engine, columnsOnly = true) }
                val fallback = GasPassport.parse(columns, componentNames)
                PassportComposition(
                    fallback.shares + primary.shares,
                    primary.usesC6Plus || ("c6h14" !in primary.shares && fallback.usesC6Plus)
                )
            }
            if (combined.shares.isEmpty()) {
                throw PassportImportException("Не удалось прочитать состав. Выберите чёткие фото страниц с таблицей и колонкой результатов.")
            }
            return combined
        } finally {
            engine.recycle()
        }
    }

    private fun readPage(
        resolver: ContentResolver, uri: Uri, engine: TessBaseAPI, columnsOnly: Boolean
    ): List<PassportWord> {
        val image = decodePhoto(resolver, uri)
        try {
            if (!columnsOnly) return readWords(engine, image, image.width, 0)
            return listOf(0.121 to 0.353, 0.802 to 0.934).flatMap { (left, right) ->
                val x = (image.width * left).roundToInt()
                val width = (image.width * (right - left)).roundToInt().coerceAtLeast(1)
                val column = Bitmap.createBitmap(image, x, 0, width, image.height)
                try {
                    readWords(engine, column, image.width, x)
                } finally {
                    if (column !== image) column.recycle()
                }
            }
        } finally {
            image.recycle()
        }
    }

    private fun readWords(engine: TessBaseAPI, image: Bitmap, pageWidth: Int, xOffset: Int): List<PassportWord> {
        engine.setImage(image)
        try {
            engine.utF8Text
            val iterator = engine.resultIterator ?: return emptyList()
            try {
                return buildList {
                    val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
                    iterator.begin()
                    do {
                        val text = iterator.getUTF8Text(level)?.trim().orEmpty()
                        val box = iterator.getBoundingRect(level)
                        if (text.isNotEmpty() && box != null && box.height() > 0) {
                            add(PassportWord(
                                text,
                                (xOffset + box.exactCenterX()) / pageWidth,
                                box.exactCenterY() / image.height,
                                box.height().toFloat() / image.height
                            ))
                        }
                    } while (iterator.next(level))
                }
            } finally {
                iterator.delete()
            }
        } finally {
            engine.clear()
        }
    }

    @Synchronized
    private fun prepareModel(context: Context): File {
        val directory = File(context.filesDir, "passport-ocr-4.1")
        val model = File(directory, "tessdata/rus.traineddata")
        if (!model.isFile) {
            val parent = checkNotNull(model.parentFile)
            parent.mkdirs()
            val temporary = File.createTempFile("rus-", ".tmp", parent)
            try {
                context.assets.open("tessdata/rus.traineddata").use { source ->
                    temporary.outputStream().use { source.copyTo(it) }
                }
                check(temporary.renameTo(model))
            } finally {
                temporary.delete()
            }
        }
        return directory
    }

    private fun decodePhoto(resolver: ContentResolver, uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw PassportImportException("Не удалось открыть выбранное фото.")
        }
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inSampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 3200) inSampleSize *= 2
        }
        val photo = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw PassportImportException("Не удалось открыть выбранное фото.")
        val orientation = try {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val transform = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> transform.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> transform.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> transform.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                transform.setRotate(90f)
                transform.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> transform.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                transform.setRotate(-90f)
                transform.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> transform.setRotate(-90f)
        }
        if (transform.isIdentity) return photo
        return try {
            Bitmap.createBitmap(photo, 0, 0, photo.width, photo.height, transform, true)
        } finally {
            photo.recycle()
        }
    }
}
