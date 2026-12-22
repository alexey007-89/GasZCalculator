package com.gazflow.gaszcalculator

val dewDryGases = DewGas.entries.filter { it != DewGas.WATER }
val dewCompositionLabels = dewDryGases.map { it.label } + listOf("C6+", "O₂ + He + H₂")

fun readDewComposition(values: List<String>): DetailedDewPoint {
    require(values.size == dewCompositionLabels.size) { "Проверьте количество полей состава." }
    val shares = values.mapIndexed { index, text ->
        if (text.isBlank()) 0.0 else {
            requireNotNull(text.trim().replace(',', '.').toDoubleOrNull()) {
                "Проверьте долю «${dewCompositionLabels[index]}»."
            }
        }
    }
    return DetailedDewPoint(dewDryGases.zip(shares).toMap(), shares[dewDryGases.size], shares.last())
}
