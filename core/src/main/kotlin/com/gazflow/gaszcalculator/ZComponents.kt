package com.gazflow.gaszcalculator

data class Component(val key: String, val label: String, val formula: String, val default: Double)

val COMPONENTS = listOf(
    Component("ch4", "Метан", "CH4", 0.965),
    Component("c2h6", "Этан", "C2H6", 0.018),
    Component("c3h8", "Пропан", "C3H8", 0.0045),
    Component("nc4h10", "Бутан (н-)", "n-C4H10", 0.001),
    Component("ic4h10", "и-Бутан", "i-C4H10", 0.001),
    Component("nc5h12", "Пентан (н-)", "n-C5H12", 0.0004),
    Component("ic5h12", "и-Пентан", "i-C5H12", 0.0004),
    Component("c6h14", "Гексан", "C6H14", 0.0003),
    Component("n2", "Азот", "N2", 0.0075),
    Component("co2", "Диоксид углерода", "CO2", 0.0018),
    Component("he", "Гелий", "He", 0.0),
    Component("h2", "Водород", "H2", 0.0),
)
