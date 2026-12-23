package com.gazflow.gaszcalculator.desktop

import com.gazflow.gaszcalculator.COMPONENTS
import com.gazflow.gaszcalculator.DewGas
import com.gazflow.gaszcalculator.dewDryGases
import com.gazflow.gaszcalculator.parsePressure
import java.math.BigDecimal

internal fun dewFieldsFromZ(input: List<String>, usePercent: Boolean, groupedC6: Boolean): List<String> {
    require(input.size == COMPONENTS.size)
    val limit = if (usePercent) BigDecimal("100") else BigDecimal.ONE
    val values = COMPONENTS.zip(input).associate { (component, raw) ->
        val value = if (raw.isBlank()) BigDecimal.ZERO else parsePressure(raw)
        require(value != null && value >= BigDecimal.ZERO && value <= limit) {
            "Проверьте долю «${component.label}» на вкладке «Расчёт Z»."
        }
        component.key to if (usePercent) value else value.movePointRight(2)
    }
    fun BigDecimal.asText() = stripTrailingZeros().toPlainString().replace('.', ',')
    val heavy = values.getValue("c6h14")
    return dewDryGases.map { gas ->
        if (groupedC6 && gas == DewGas.HEXANE) "" else values[gas.key]?.asText().orEmpty()
    } + listOf(
        if (groupedC6) heavy.asText() else "",
        (values.getValue("he") + values.getValue("h2")).asText()
    )
}
