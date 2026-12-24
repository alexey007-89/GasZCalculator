package com.gazflow.gaszcalculator

fun main() {
    val cases = listOf(
        Double.NaN to null, Double.NEGATIVE_INFINITY to null, Double.POSITIVE_INFINITY to null,
        -1.0 to null, 0.0 to null, Math.nextDown(1.5) to null,
        1.5 to 1.5, Math.nextUp(1.5) to 1.5,
        Math.nextDown(500.0) to 1.5, 500.0 to 1.5, Math.nextUp(500.0) to 1.0,
        500.0001 to 1.0,
        Math.nextDown(1000.0) to 1.0, 1000.0 to 1.0, Math.nextUp(1000.0) to 0.8,
        Math.nextDown(2000.0) to 0.8, 2000.0 to 0.8, Math.nextUp(2000.0) to 0.5,
        Math.nextDown(5000.0) to 0.5, 5000.0 to 0.5, Math.nextUp(5000.0) to 0.3,
        Math.nextDown(5736.0) to 0.3, 5736.0 to 0.3, Math.nextUp(5736.0) to null
    )
    cases.forEach { (water, expected) ->
        check(detailedDewPointUncertaintyC(water) == expected) { "Failed at $water" }
    }
    check(DewPointResult(-20.206779, 29.1033975).temperatureText() == "-20,2 ± 1,5 °C")
    check(DewPointResult(-20.25, 500.0001).temperatureText() == "-20,3 ± 1,0 °C")
    check(DewPointResult(-20.2, 5736.01).temperatureText() == "-20,2 °C")
    check(DewPointResult(Double.NaN, 1.5).temperatureText() == "Температура недоступна")
    check(TARGET_DEW_POINT_ABSOLUTE_MPA == 3.92)
    check(STANDARD_PRESSURE_MPA == 0.101325)
    println("DEW_POINT_U_OK ${cases.size} bounds + formatting and pressure constants")
}
