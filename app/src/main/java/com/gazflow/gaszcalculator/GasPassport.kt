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
    val usesC6Plus: Boolean,
    val conflicts: Set<String> = emptySet(),
    val sourcePages: Map<String, Set<Int>> = emptyMap(),
    val scannedPages: Int = 0,
    val completeTablePages: Set<Int> = emptySet(),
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
        "изобуган" to "ic4h10",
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

    fun manualShare(input: String): PassportShare? {
        val text = input.trim()
        if (!decimal.matches(text)) return null
        val percent = text.replace(',', '.').toBigDecimal().stripTrailingZeros()
        return percent.takeIf { it <= BigDecimal("100") }?.let { PassportShare(it, false) }
    }

    fun totalPercent(shares: Collection<PassportShare>): BigDecimal =
        shares.sumOf { if (it.belowLimit) BigDecimal.ZERO else it.percent }

    fun isAcceptableTotal(total: BigDecimal): Boolean =
        total >= BigDecimal("99") && total <= BigDecimal("101")

    fun parse(
        pages: List<List<PassportWord>>,
        componentNames: Map<String, String>
    ): PassportComposition {
        val result = mutableMapOf<String, PassportShare>()
        val conflicts = mutableSetOf<String>()
        var usesC6Plus = false
        for (page in pages) {
            val outcomes = page.filter { it.x > 0.79f }
            val names = page.filter { it.x < 0.38f }
            val matches = mutableListOf<RowMatch>()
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
                val cell = readShare(outcomes, rowCenter, name.height) {
                    if (key != "neopentane") {
                        conflicts += key
                        result.remove(key)
                    }
                } ?: continue
                matches += RowMatch(key, cell, label == "с6+" || label == "c6+")
            }
            val byCell = matches.groupBy { it.cell.index }
            for (match in matches) {
                val (key, cell, c6Plus) = match
                val share = cell.share
                // Keep rejecting unsupported positive neopentane rather than importing a partial composition.
                if (key == "neopentane") {
                    if (!share.belowLimit && share.percent.signum() > 0) {
                        throw PassportImportException("В паспорте указана доля неопентана. В калькуляторе для него нет отдельного поля.")
                    }
                    continue
                }
                if (byCell.getValue(cell.index).map { it.key to it.c6Plus }.toSet().size > 1 ||
                    (key in result && (result[key] != share || (key == "c6h14" && usesC6Plus != c6Plus)))
                ) {
                    conflicts += key
                    result.remove(key)
                } else if (key !in conflicts) {
                    result[key] = share
                    if (key == "c6h14") usesC6Plus = c6Plus
                }
            }
        }
        return PassportComposition(result, "c6h14" in result && usesC6Plus, conflicts)
    }

    /** Once a candidate is contradicted, a second pass must not silently restore it. */
    fun mergePasses(primary: PassportComposition, fallback: PassportComposition): PassportComposition {
        val conflicts = (primary.conflicts + fallback.conflicts).toMutableSet()
        for ((key, share) in primary.shares) {
            val other = fallback.shares[key] ?: continue
            if (share != other || (key == "c6h14" && primary.usesC6Plus != fallback.usesC6Plus)) {
                conflicts += key
            }
        }
        val shares = (primary.shares + fallback.shares).filterKeys { it !in conflicts }
        val usesC6Plus = "c6h14" in shares &&
            (if ("c6h14" in primary.shares) primary.usesC6Plus else fallback.usesC6Plus)
        return PassportComposition(shares, usesC6Plus, conflicts)
    }

    private data class Candidate(val index: Int, val word: PassportWord, val distance: Float, val percent: BigDecimal)
    private data class Cell(val index: Int, val share: PassportShare)
    private data class RowMatch(val key: String, val cell: Cell, val c6Plus: Boolean)

    private fun readShare(
        words: List<PassportWord>, y: Float, height: Float, onCompetingCells: () -> Unit
    ): Cell? {
        val candidates = words.mapIndexedNotNull { index, word ->
            val text = word.text.trim().removePrefix("<").trimEnd('%')
            val distance = abs(word.y - y)
            if (distance > height * 0.95f || !decimal.matches(text)) return@mapIndexedNotNull null
            val percent = text.replace(',', '.').toBigDecimal().stripTrailingZeros()
            if (percent > BigDecimal("100")) return@mapIndexedNotNull null
            Candidate(index, word, distance, percent)
        }.sortedBy { it.distance }
        val (index, value, distance, percent) = candidates.firstOrNull() ?: return null
        if (candidates.getOrNull(1)?.let { it.distance - distance < height * 0.35f } == true) {
            onCompetingCells()
            return null
        }

        val belowLimit = value.text.startsWith('<') || words.any {
            val marker = it.text.lowercase().replace(labelPunctuation, "")
            it.x < value.x && value.x - it.x < 0.12f && abs(it.y - value.y) < height * 0.65f &&
                (marker.startsWith("мен") || marker == "енее" || it.text == "<")
        }
        // A censored measurement can be treated as zero only at trace levels.
        if (belowLimit && percent > BigDecimal("0.01")) return null
        return Cell(index, PassportShare(percent, belowLimit))
    }
}
