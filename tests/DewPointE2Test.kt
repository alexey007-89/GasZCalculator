package com.gazflow.gaszcalculator

import com.gazflow.gaszcalculator.DewGas.*
import java.math.BigDecimal
import java.math.RoundingMode

// ГОСТ 34807-2021, приложение Е, таблицы Е.1 и Е.2 в редакции Изменения № 1:
// https://protect.gost.ru/gost/changesdetails/2f49c9bf-ddbd-46d8-890f-fea45356d271
private val gases = listOf(
    METHANE, ETHANE, PROPANE, ISOBUTANE, BUTANE, NEOPENTANE, ISOPENTANE,
    PENTANE, HEXANE, HEPTANE, OCTANE, CARBON_DIOXIDE, NITROGEN
)
private data class Mixture(val percent: List<Double>, val expectedWater: String)
private val mixtures = listOf(
    Mixture(listOf(97.8429, .7000, .2600, .0490, .0580, .0006, .0126, .0100,
        .0064, .0020, .0005, .0500, 1.0080), "29.10"),
    Mixture(listOf(94.1347, 2.3400, .4720, .0530, .0810, .0, .0182, .0162,
        .0219, .0, .0, .2230, 2.6400), "29.06"),
    Mixture(listOf(90.2270, 3.9064, 1.4500, .3110, .5260, .0, .01920, .01590,
        .01450, .0, .0, 1.4600, 2.0700), "28.37")
)
private fun rounded(value: Double, scale: Int) =
    BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).toPlainString()

fun main() {
    val errors = mutableListOf<String>()
    mixtures.forEachIndexed { index, mixture ->
        check(mixture.percent.size == gases.size)
        val calculator = DetailedDewPoint(gases.zip(mixture.percent).toMap())
        val result = calculator.convert(temperatureC = -17.5, gaugePressure = 5.398675)
        val water = rounded(result.waterMgM3, 2)
        val dew = rounded(result.temperatureC, 1)
        check(detailedDewPointUncertaintyC(result.waterMgM3) == 1.5)
        check(result.temperatureText() == "-20,2 ± 1,5 °C")
        val wrongTarget = rounded(calculator.temperature(result.waterMgM3, 4.021325), 1)
        val name = "E.2 mixture ${index + 1}"
        println("$name: raw water=${result.waterMgM3} mg/m³, raw dew=${result.temperatureC} °C; rounded $water / $dew; double offset would give $wrongTarget °C")
        if (water != mixture.expectedWater || dew != "-20.2") {
            errors += "$name: expected ${mixture.expectedWater} mg/m³ / -20.2 °C, got $water / $dew"
        }
        if (wrongTarget == "-20.2") errors += "$name: example does not detect an extra atmospheric-pressure offset"
    }
    check(errors.isEmpty()) { errors.joinToString("\n") }
    println("Dew-point E.2 regression: 3 mixtures passed")
}
