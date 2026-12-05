package com.gazflow.gaszcalculator

import java.math.BigDecimal
import java.math.MathContext

// Conventional mmH₂O and mmHg. Factors are expressed in pascals.
internal enum class PressureUnit(val label: String, factor: String) {
    PASCAL("Па", "1"),
    KILOPASCAL("кПа", "1000"),
    MEGAPASCAL("МПа", "1000000"),
    BAR("бар", "100000"),
    MILLIBAR("мбар", "100"),
    PSI("psi", "6894.757293168"),
    WATER("мм вод. ст.", "9.80665"),
    MERCURY("мм рт. ст.", "133.3224"),
    KILOGRAM_FORCE("кгс/см²", "98066.5"),
    ATMOSPHERE("атм", "101325");

    private val pascals = BigDecimal(factor)

    fun convert(value: BigDecimal, target: PressureUnit): BigDecimal =
        value.multiply(pascals).divide(target.pascals, MathContext.DECIMAL128)
}

internal fun parsePressure(input: String): BigDecimal? =
    input.trim().replace(',', '.').toBigDecimalOrNull()
        ?.takeIf { it.precision() <= 40 && it.scale() in -100..100 }

internal fun displayPressure(value: BigDecimal): String {
    val rounded = value.round(MathContext(10)).stripTrailingZeros()
    val exponent = rounded.precision() - rounded.scale() - 1
    return (if (exponent in -6..9) rounded.toPlainString() else rounded.toEngineeringString())
        .replace('.', ',')
}
