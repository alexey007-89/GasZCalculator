package com.gazflow.gaszcalculator

import java.math.BigDecimal
import java.math.RoundingMode

/** ГОСТ 34807-2021 (Изм. 1), таблица 7: расширенная неопределённость
 * детального метода расчёта температуры точки росы, k = 2, P ≈ 95 %.
 * Input is the unrounded calculated water content, mg/m³. */
internal fun detailedDewPointUncertaintyC(waterMgM3: Double): Double? = when {
    !waterMgM3.isFinite() || waterMgM3 !in 1.5..5736.0 -> null
    waterMgM3 <= 500.0 -> 1.5
    waterMgM3 <= 1000.0 -> 1.0
    waterMgM3 <= 2000.0 -> 0.8
    waterMgM3 <= 5000.0 -> 0.5
    else -> 0.3
}

internal fun DewPointResult.temperatureText(): String {
    if (!temperatureC.isFinite()) return "Температура недоступна"
    fun display(value: Double) = BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP)
        .toPlainString().replace('.', ',')
    val uncertainty = detailedDewPointUncertaintyC(waterMgM3)
    return if (uncertainty == null) "${display(temperatureC)} °C" else
        "${display(temperatureC)} ± ${display(uncertainty)} °C"
}
