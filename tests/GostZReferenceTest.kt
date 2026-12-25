package com.gazflow.gaszcalculator

import kotlin.math.abs
import kotlin.math.round

fun main() {
    // GOST 30319.3-2015, Table B.1. Fractions in the calculator's component order.
    val mixtures = arrayOf(
        doubleArrayOf(0.9650, 0.0180, 0.0045, 0.0010, 0.0010, 0.0003, 0.0005, 0.0007, 0.0030, 0.0060, 0.0000, 0.0000),
        doubleArrayOf(0.8120, 0.0430, 0.0090, 0.0015, 0.0015, 0.0000, 0.0000, 0.0000, 0.0570, 0.0760, 0.0000, 0.0000),
        doubleArrayOf(0.8641, 0.0180, 0.0045, 0.0010, 0.0010, 0.0005, 0.0003, 0.0012, 0.0034, 0.0060, 0.0050, 0.0950)
    )
    // Tables B.2-B.4, in pressure-major order.
    val tableZ = arrayOf(
        doubleArrayOf(0.9966, 0.9982, 0.9990, 0.8200, 0.9116, 0.9543, 0.6182, 0.8050, 0.9068, 0.8504, 0.9054, 0.9703),
        doubleArrayOf(0.9963, 0.9980, 0.9989, 0.8032, 0.9039, 0.9500, 0.5916, 0.7864, 0.8960, 0.8369, 0.8915, 0.9592),
        doubleArrayOf(0.9972, 0.9986, 0.9993, 0.8602, 0.9324, 0.9670, 0.7044, 0.8589, 0.9391, 0.8809, 0.9443, 1.0030)
    )
    val pressuresMpa = doubleArrayOf(0.1, 5.0, 15.0, 30.0)
    val temperaturesK = doubleArrayOf(250.0, 300.0, 350.0)
    // Independently calculated with NIST AGA8 DETAIL for the two table-rounding exceptions.
    val detailZByTemperature = mapOf(300.0 to 0.9985471768550368, 350.0 to 0.9992452026948310)
    var exactMatches = 0
    var detailMatches = 0
    for ((mixtureIndex, mixture) in mixtures.withIndex()) {
        for ((pressureIndex, pressure) in pressuresMpa.withIndex()) {
            for ((temperatureIndex, temperature) in temperaturesK.withIndex()) {
                val expected = tableZ[mixtureIndex][pressureIndex * temperaturesK.size + temperatureIndex]
                val displayed = GasCompressibility.calculate(temperature, pressure, mixture)
                val context = "Mixture ${mixtureIndex + 1}, $temperature K, $pressure MPa abs."
                val detailZ = if (mixtureIndex == 2 && pressure == 0.1) detailZByTemperature[temperature] else null
                if (detailZ == null) {
                    check(displayed == expected) { "$context: expected $expected, got $displayed" }
                    exactMatches++
                } else {
                    val raw = GasCompressibility.calculateUnrounded(temperature, pressure, mixture)
                    check(abs(raw - detailZ) < 1e-12) { "$context: expected DETAIL Z $detailZ, got $raw" }
                    check(displayed == round(detailZ * 10_000) / 10_000) { "$context: incorrect display rounding" }
                    // A five-place intermediate value rounded half-up reproduces these printed rows.
                    val tableStyle = ((round(raw * 100_000).toInt() + 5) / 10) / 10_000.0
                    check(tableStyle == expected) { "$context: expected printed Z $expected, got $tableStyle" }
                    detailMatches++
                }
            }
        }
    }
    println("36/36 checks passed: $exactMatches exact table matches, $detailMatches DETAIL-confirmed rounding differences")
}
