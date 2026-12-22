package com.gazflow.gaszcalculator

/** Empty composition fields represent zero; explicit malformed or nonfinite text does not. */
internal fun parseCompositionField(text: String): Double? {
    if (text.isBlank()) return 0.0
    return parseFiniteZNumber(text)?.takeIf { it >= 0.0 }
}

internal data class CompositionValues(val values: List<Double>?, val invalidRows: Set<Int>)

internal fun readZComposition(fields: List<String>, percent: Boolean): CompositionValues =
    checkedComposition(fields) { if (percent) it / 100.0 else it }

// Build the complete candidate before touching text fields, mode or preferences.
internal fun convertZComposition(fields: List<String>, fromPercent: Boolean): CompositionValues =
    checkedComposition(fields) { if (fromPercent) it / 100.0 else it * 100.0 }

private inline fun checkedComposition(
    fields: List<String>,
    transform: (Double) -> Double,
): CompositionValues {
    val parsed = ArrayList<Double>(fields.size)
    val invalid = mutableSetOf<Int>()
    fields.forEachIndexed { index, text ->
        val value = parseCompositionField(text)?.let(transform)
        if (value == null || !value.isFinite()) invalid += index
        else parsed += value
    }
    return CompositionValues(if (invalid.isEmpty()) parsed else null, invalid)
}

private fun parseFiniteZNumber(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

internal fun parsePositiveZInput(text: String): Double? = parseFiniteZNumber(text)?.takeIf { it > 0.0 }

internal enum class ZTotalStatus { OK, WARNING, REJECTED }

internal data class ZCompositionTotal(val sum: Double?, val deviation: Double?, val status: ZTotalStatus) {
    val canCalculate: Boolean get() = status != ZTotalStatus.REJECTED
}

internal fun assessZComposition(fractions: List<Double>?): ZCompositionTotal {
    val sum = fractions?.sum()?.takeIf { it.isFinite() && (it * 100.0).isFinite() }
        ?: return ZCompositionTotal(null, null, ZTotalStatus.REJECTED)
    val deviation = sum - 1.0
    val error = kotlin.math.abs(deviation)
    // 99% and 101% are inclusive; allow only a few ULPs for binary addition/subtraction.
    val roundoff = 4 * Math.ulp(1.0)
    val status = when {
        error > 0.01 + roundoff -> ZTotalStatus.REJECTED
        error >= 0.001 - roundoff -> ZTotalStatus.WARNING
        else -> ZTotalStatus.OK
    }
    return ZCompositionTotal(sum, deviation, status)
}
