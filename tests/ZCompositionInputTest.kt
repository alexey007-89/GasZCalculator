package com.gazflow.gaszcalculator

fun main() {
    check(parseCompositionField("") == 0.0)
    check(parseCompositionField("  ") == 0.0)
    check(parseCompositionField(" 0,25 ") == 0.25)
    check(parseCompositionField("0.25") == 0.25)
    check(parseCompositionField("2.5e-2") == 0.025)
    check(parseCompositionField("1E308") == 1e308)
    listOf("-0.02", "NaN", "Infinity", "-Infinity", "1e309", "1,2.3", "-", ".", "foo").forEach {
        check(parseCompositionField(it) == null) { "Accepted invalid value: " + it }
    }

    val fields = mutableListOf("0,75", "0.25", "  ")
    check(readZComposition(fields, false).values == listOf(0.75, 0.25, 0.0))
    check(readZComposition(listOf("75,0", "25", ""), true).values == listOf(0.75, 0.25, 0.0))
    check(convertZComposition(fields, false).values == listOf(75.0, 25.0, 0.0))
    check(fields == listOf("0,75", "0.25", "  "))
    check(convertZComposition(listOf("75,0", "25", ""), true).values == listOf(0.75, 0.25, 0.0))
    val invalid = listOf("0.75", "abc", "NaN", "0.25")
    check(readZComposition(invalid, false) == CompositionValues(null, setOf(1, 2)))
    check(convertZComposition(invalid, false) == CompositionValues(null, setOf(1, 2)))
    check(convertZComposition(listOf("0.9", "1e308", "0.1"), false) == CompositionValues(null, setOf(1)))

    val expected = listOf(
        "98.9" to ZTotalStatus.REJECTED, "99" to ZTotalStatus.WARNING,
        "99.5" to ZTotalStatus.WARNING, "99.9" to ZTotalStatus.WARNING,
        "100" to ZTotalStatus.OK, "100.1" to ZTotalStatus.WARNING,
        "100.5" to ZTotalStatus.WARNING, "101" to ZTotalStatus.WARNING,
        "101.1" to ZTotalStatus.REJECTED,
    )
    for ((pctText, status) in expected) {
        val pct = pctText.toBigDecimal()
        // Sum several independently converted fields in both input modes.
        for (inPercent in listOf(false, true)) {
            val trailing = pct - "90".toBigDecimal()
            val fieldsAtBoundary = if (inPercent) listOf("90", trailing.toPlainString())
                else listOf("0.90", trailing.movePointLeft(2).toPlainString())
            val total = assessZComposition(readZComposition(fieldsAtBoundary, inPercent).values)
            check(total.status == status) { "$pct% ($inPercent): $total; expected $status" }
            check(total.canCalculate == (status != ZTotalStatus.REJECTED))
            check(kotlin.math.abs(total.sum!! * 100.0 - pct.toDouble()) < 1E-10)
            check(kotlin.math.abs(total.deviation!! * 100.0 - (pct.toDouble() - 100)) < 1E-10)
        }
    }
    check(assessZComposition(null).status == ZTotalStatus.REJECTED)
    check(assessZComposition(listOf(1E308, 1E308)).status == ZTotalStatus.REJECTED)

    check(parsePositiveZInput("293,15") == 293.15)
    check(parsePositiveZInput(" 5.0 ") == 5.0)
    listOf("", " ", "NaN", "Infinity", "-Infinity", "1e309", "0", "-0", "-0,1", "-1", ".", ",").forEach {
        check(parsePositiveZInput(it) == null) { "Accepted invalid T/P: '$it'" }
    }

    val methane = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    val mix = doubleArrayOf(.96, .018, .006, .001, .001, .0005, .0005, .0002, .011, .0018, 0.0, 0.0)
    val z1 = GasCompressibility.calculate(293.15, 5.0, methane)
    val z2 = GasCompressibility.calculate(273.15, 3.92, mix)
    // Reference outputs captured independently from the v1.1.1 commit.
    val expectedZ = listOf(0.9081, 0.8835, 0.9299, 0.9117, 0.9007, 0.8738, 0.9242, 0.9043)
    val actualZ = listOf(methane, mix).flatMap { x ->
        listOf(273.15, 293.15).flatMap { t ->
            listOf(3.92, 5.0).map { p -> GasCompressibility.calculate(t, p, x) }
        }
    }
    check(actualZ == expectedZ) { "Previously valid Z results changed: $actualZ" }
    for (invalidCondition in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
        check(runCatching { GasCompressibility.calculate(invalidCondition, 5.0, methane) }.exceptionOrNull() is IllegalArgumentException)
        check(runCatching { GasCompressibility.calculate(293.15, invalidCondition, methane) }.exceptionOrNull() is IllegalArgumentException)
    }
    println("Z controls: methane=$z1; mixture=$z2")
    println("Z composition and input regression passed: 18 boundary/mode cases, decimals, nonfinite and nonpositive conditions")
}
