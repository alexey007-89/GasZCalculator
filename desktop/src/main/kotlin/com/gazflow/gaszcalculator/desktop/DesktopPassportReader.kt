package com.gazflow.gaszcalculator.desktop

import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifIFD0Directory
import com.gazflow.gaszcalculator.*
import java.awt.Color
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.awt.image.DataBufferByte
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.roundToInt
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.javacpp.Loader
import org.bytedeco.javacpp.PointerPointer
import org.bytedeco.tesseract.TessBaseAPI
import org.bytedeco.tesseract.global.tesseract.OEM_LSTM_ONLY
import org.bytedeco.tesseract.global.tesseract.PSM_SPARSE_TEXT
import org.bytedeco.tesseract.global.tesseract.TessDeleteText

internal object DesktopPassportReader {
    private const val MAX_SIDE = 3200

    fun read(photos: List<Path>): PassportComposition {
        require(photos.size in 1..5) { "Выберите до пяти фото страниц одного паспорта." }
        val model = checkNotNull(javaClass.getResourceAsStream("/tessdata/rus.traineddata")) {
            "В сборке отсутствует русская модель Tesseract."
        }.use { it.readBytes() }
        // Load JNI explicitly so incompatible systems report the actual missing library.
        Loader.load(TessBaseAPI::class.java)
        val names = COMPONENTS.associate { it.key to it.label }
        BytePointer(*model).use { training ->
            BytePointer("rus").use { language ->
                TessBaseAPI().use { engine ->
                    check(engine.Init(training, model.size, language, OEM_LSTM_ONLY,
                        null as PointerPointer<*>?, 0, null, null, true, null) == 0) {
                        "Не удалось запустить Tesseract с русской моделью."
                    }
                    try {
                        engine.SetPageSegMode(PSM_SPARSE_TEXT)
                        val pages = photos.map { path ->
                            val img = decode(path)
                            readWords(engine, img, img.width, 0)
                        }
                        val primary = GasPassport.parse(pages, names)
                        if (primary.shares.keys.containsAll(names.keys)) return primary
                        val fallback = photos.map { path ->
                            val img = decode(path)
                            listOf(.121 to .353, .802 to .934).flatMap { (left, right) ->
                                val x = (img.width * left).roundToInt().coerceIn(0, img.width - 1)
                                val width = (img.width * (right - left)).roundToInt().coerceIn(1, img.width - x)
                                val column = img.getSubimage(x, 0, width, img.height)
                                readWords(engine, column, img.width, x)
                            }
                        }
                        return GasPassport.mergePasses(primary, GasPassport.parse(fallback, names)).also {
                            require(it.shares.isNotEmpty() || it.conflicts.isNotEmpty()) {
                                "Не удалось прочитать состав. Выберите чёткое фото с таблицей и колонкой результатов."
                            }
                        }
                    } finally {
                        engine.End()
                    }
                }
            }
        }
    }

    private fun readWords(engine: TessBaseAPI, image: BufferedImage, fullWidth: Int, xOffset: Int): List<PassportWord> {
        val copy = BufferedImage(image.width, image.height, BufferedImage.TYPE_BYTE_GRAY)
        copy.createGraphics().let { g -> try { g.drawImage(image, 0, 0, null) } finally { g.dispose() } }
        val bytes = (copy.raster.dataBuffer as DataBufferByte).data
        BytePointer(*bytes).use { pixels ->
            engine.SetImage(pixels, image.width, image.height, 1, image.width)
            try {
                check(engine.Recognize(null) == 0) { "Ошибка распознавания фотографии." }
                val tsv = engine.GetTSVText(0) ?: return emptyList()
                if (tsv.isNull) return emptyList()
                return try {
                    parseTsv(tsv.getString("UTF-8"), fullWidth, image.height, xOffset)
                } finally {
                    TessDeleteText(tsv)
                }
            } finally {
                engine.Clear()
            }
        }
    }

    internal fun parseTsv(tsv: String, width: Int, height: Int, xOffset: Int): List<PassportWord> =
        tsv.lineSequence().mapNotNull { line ->
            val cells = line.split('\t', limit = 12)
            if (cells.size != 12 || cells[0] != "5") return@mapNotNull null
            val left = cells[6].toIntOrNull() ?: return@mapNotNull null
            val top = cells[7].toIntOrNull() ?: return@mapNotNull null
            val w = cells[8].toIntOrNull() ?: return@mapNotNull null
            val h = cells[9].toIntOrNull() ?: return@mapNotNull null
            val text = cells[11].trim()
            if (left < 0 || top < 0 || w <= 0 || h <= 0 || text.isEmpty()) return@mapNotNull null
            PassportWord(text, (xOffset + left + w / 2f) / width, (top + h / 2f) / height, h.toFloat() / height)
        }.toList()

    private fun decode(path: Path): BufferedImage {
        require(Files.isRegularFile(path) && Files.size(path) in 1..33_554_432L) {
            "Выберите JPEG или PNG размером не более 32 МБ."
        }
        val decoded = ImageIO.createImageInputStream(path.toFile()).use { input ->
            requireNotNull(input) { "Не удалось открыть выбранное фото." }
            val readers = ImageIO.getImageReaders(input)
            require(readers.hasNext()) { "Поддерживаются только JPEG и PNG." }
            val reader = readers.next()
            try {
                reader.input = input
                val jpeg = reader.formatName.equals("JPEG", true)
                require(jpeg || reader.formatName.equals("PNG", true)) { "Поддерживаются только JPEG и PNG." }
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                require(width > 0 && height > 0 && width.toLong() * height <= 120_000_000L) { "Изображение слишком большое." }
                val step = (maxOf(width, height) + MAX_SIDE - 1) / MAX_SIDE
                val params = reader.defaultReadParam
                params.setSourceSubsampling(step, step, 0, 0)
                reader.read(0, params) to jpeg
            } finally {
                reader.dispose()
            }
        }
        val (img, jpeg) = decoded
        val orientation = if (jpeg) runCatching {
            ImageMetadataReader.readMetadata(path.toFile()).getFirstDirectoryOfType(ExifIFD0Directory::class.java)
                ?.getInteger(ExifIFD0Directory.TAG_ORIENTATION)
        }.getOrNull() ?: 1 else 1
        val w = img.width.toDouble()
        val h = img.height.toDouble()
        val transform = when (orientation) {
            2 -> AffineTransform(-1.0, 0.0, 0.0, 1.0, w, 0.0)
            3 -> AffineTransform(-1.0, 0.0, 0.0, -1.0, w, h)
            4 -> AffineTransform(1.0, 0.0, 0.0, -1.0, 0.0, h)
            5 -> AffineTransform(0.0, 1.0, 1.0, 0.0, 0.0, 0.0)
            6 -> AffineTransform(0.0, 1.0, -1.0, 0.0, h, 0.0)
            7 -> AffineTransform(0.0, -1.0, -1.0, 0.0, h, w)
            8 -> AffineTransform(0.0, -1.0, 1.0, 0.0, 0.0, w)
            else -> AffineTransform()
        }
        return BufferedImage(if (orientation in 5..8) img.height else img.width,
            if (orientation in 5..8) img.width else img.height, BufferedImage.TYPE_BYTE_GRAY).apply {
            createGraphics().let { g ->
                try {
                    g.color = Color.WHITE
                    g.fillRect(0, 0, width, height)
                    g.drawImage(img, transform, null)
                } finally { g.dispose() }
            }
        }
    }
}
