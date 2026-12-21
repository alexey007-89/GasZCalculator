package com.gazflow.gaszcalculator

/** Empty composition fields represent zero; explicit malformed or nonfinite text does not. */
internal fun parseCompositionField(text: String): Double? {
    if (text.isBlank()) return 0.0
    return text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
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
