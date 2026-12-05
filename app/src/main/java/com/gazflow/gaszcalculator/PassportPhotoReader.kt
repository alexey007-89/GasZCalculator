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

internal object PassportPhotoReader {
    fun read(context: Context, photos: List<Uri>): PassportComposition {
        val modelDirectory = prepareModel(context)
        val engine = TessBaseAPI()
        try {
            check(engine.init(modelDirectory.absolutePath, "rus"))
            engine.pageSegMode = TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
            val pages = photos.map { uri ->
                val image = decodePhoto(context.contentResolver, uri)
                try {
                    engine.setImage(image)
                    engine.utF8Text
                    val iterator = engine.resultIterator ?: return@map emptyList()
                    try {
                        buildList {
                            val level = TessBaseAPI.PageIteratorLevel.RIL_WORD
                            iterator.begin()
                            do {
                                val text = iterator.getUTF8Text(level)?.trim().orEmpty()
                                val box = iterator.getBoundingRect(level)
                                if (text.isNotEmpty() && box != null && box.height() > 0) {
                                    add(PassportWord(
                                        text,
                                        box.exactCenterX() / image.width,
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
                    image.recycle()
                }
            }
            return GasPassport.parse(pages, COMPONENTS.associate { it.key to it.label })
        } finally {
            engine.recycle()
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
