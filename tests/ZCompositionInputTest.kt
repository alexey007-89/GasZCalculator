package com.gazflow.gaszcalculator

fun main() {
    check(parseCompositionField("") == 0.0)
    check(parseCompositionField("  ") == 0.0)
    check(parseCompositionField(" 0,25 ") == 0.25)
    check(parseCompositionField("0.25") == 0.25)
    check(parseCompositionField("-0.02") == -0.02)
    check(parseCompositionField("2.5e-2") == 0.025)
    check(parseCompositionField("1E308") == 1e308)
    listOf("NaN", "Infinity", "-Infinity", "1e309", "1,2.3", "-", ".", "foo").forEach {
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
    println("Z composition regression: 23 checks passed")
}
