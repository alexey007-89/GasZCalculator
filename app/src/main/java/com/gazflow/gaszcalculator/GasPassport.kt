package com.gazflow.gaszcalculator

import java.math.BigDecimal
import kotlin.math.abs

internal data class PassportWord(
    val text: String,
    val x: Float,
    val y: Float,
    val height: Float
)

internal data class PassportShare(val percent: BigDecimal, val belowLimit: Boolean) {
    fun asFieldValue(usePercent: Boolean): String {
        val value = if (belowLimit) BigDecimal.ZERO else percent
        return (if (usePercent) value else value.movePointLeft(2)).stripTrailingZeros().toPlainString()
    }
}

internal data class PassportComposition(
    val shares: Map<String, PassportShare>,
    val usesC6Plus: Boolean
)

internal class PassportImportException(message: String) : Exception(message)

// Coordinates are normalized to the upright photo. The supported passport table
// has component names at the left and measured results in its rightmost column.
internal object GasPassport {
    private val labels = mapOf(
        "метан" to "ch4",
        "этан" to "c2h6",
        "пропан" to "c3h8",
        "нбутан" to "nc4h10",
        "изобутан" to "ic4h10",
        "ибутан" to "ic4h10",
        "нпентан" to "nc5h12",
        "изопентан" to "ic5h12",
        "ипентан" to "ic5h12",
        "неопентан" to "neopentane",
        "гексан" to "c6h14",
        "с6+" to "c6h14",
        "c6+" to "c6h14",
        "азот" to "n2",
        "гелий" to "he",
        "водород" to "h2"
    )
    private val decimal = Regex("""[0-9]{1,3}(?:[.,][0-9]+)?""")
    private val labelPunctuation = Regex("""[^а-яa-z0-9+]""")

    fun parse(
        pages: List<List<PassportWord>>,
        componentNames: Map<String, String>
    ): PassportComposition {
        val result = mutableMapOf<String, PassportShare>()
        var usesC6Plus = false
        for (page in pages) {
            val outcomes = page.filter { it.x > 0.79f }
            val names = page.filter { it.x < 0.38f }
            for (name in names) {
                val label = name.text.lowercase().replace(labelPunctuation, "")
                val key = labels[label] ?: if (label == "диоксида" || label == "диоксид") "co2" else continue
                val rowCenter = if (key == "co2") {
                    val carbon = names.firstOrNull {
                        it.text.startsWith("углерод", ignoreCase = true) &&
                            it.y in (name.y - name.height * 0.4f)..(name.y + name.height * 2.4f)
                    } ?: continue
                    (name.y + carbon.y) / 2
                } else {
                    name.y
                }
                val share = readShare(outcomes, rowCenter, name.height) ?: continue
                if (key == "neopentane") {
                    if (!share.belowLimit && share.percent.signum() > 0) {
                        throw PassportImportException("В паспорте указана доля неопентана. В калькуляторе для него нет отдельного поля.")
                    }
                    continue
                }
                if (result[key]?.let { it != share } == true) {
                    throw PassportImportException("На фото найдены разные значения для поля «${componentNames[key]}». Выберите страницы одного паспорта.")
                }
                result[key] = share
                if (label == "с6+" || label == "c6+") usesC6Plus = true
            }
        }
        val missing = componentNames.filterKeys { it !in result }.values
        if (missing.isNotEmpty()) {
            throw PassportImportException(
                "Не удалось прочитать: ${missing.joinToString()}. Выберите чёткие фото всех страниц с составом и колонкой результатов."
            )
        }
        val total = result.values.sumOf { if (it.belowLimit) BigDecimal.ZERO else it.percent }
        if (total < BigDecimal("99") || total > BigDecimal("101")) {
            throw PassportImportException("Распознанные доли дают в сумме ${total.stripTrailingZeros().toPlainString()} %. Проверьте фото и повторите импорт.")
        }
        return PassportComposition(result, usesC6Plus)
    }

    private fun readShare(words: List<PassportWord>, y: Float, height: Float): PassportShare? {
        val candidates = words.mapNotNull { word ->
            val text = word.text.trim().removePrefix("<").trimEnd('%')
            val distance = abs(word.y - y)
            if (distance > height * 0.95f || !decimal.matches(text)) return@mapNotNull null
            val percent = text.replace(',', '.').toBigDecimal().stripTrailingZeros()
            if (percent > BigDecimal("100")) return@mapNotNull null
            Triple(word, distance, percent)
        }.sortedBy { it.second }
        val (value, distance, percent) = candidates.firstOrNull() ?: return null
        if (candidates.getOrNull(1)?.let { it.second - distance < height * 0.35f } == true) return null

        val belowLimit = value.text.startsWith('<') || words.any {
            val marker = it.text.lowercase().replace(labelPunctuation, "")
            it.x < value.x && value.x - it.x < 0.12f && abs(it.y - value.y) < height * 0.65f &&
                (marker.startsWith("мен") || marker == "енее" || it.text == "<")
        }
        // A censored measurement can be treated as zero only at trace levels.
        if (belowLimit && percent > BigDecimal("0.01")) return null
        return PassportShare(percent, belowLimit)
    }
}
