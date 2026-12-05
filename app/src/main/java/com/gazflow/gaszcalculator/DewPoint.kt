package com.gazflow.gaszcalculator

import kotlin.math.*
import com.gazflow.gaszcalculator.DewGas.*

internal const val STANDARD_PRESSURE_MPA = 0.101325
internal const val TARGET_DEW_POINT_ABSOLUTE_MPA = 3.92
private const val STANDARD_TEMPERATURE_K = 293.15
private const val CELSIUS_OFFSET = 273.15
private const val GAS_CONSTANT = 0.0083144626 // MPa·m³/(kmol·K)
private const val WATER_MASS_MG_PER_KMOL = 18.0153e6

// ГОСТ 34807-2021, таблицы 1 и А.1.
internal enum class DewGas(
    val key: String, val label: String, val maxPercent: Double,
    val criticalPressure: Double, val criticalTemperature: Double, val acentricFactor: Double
) {
    METHANE("ch4", "Метан", 99.97, 4.5988, 190.555, 0.0115),
    ETHANE("c2h6", "Этан", 15.0, 4.88, 305.83, 0.0908),
    PROPANE("c3h8", "Пропан", 4.0, 4.25, 369.82, 0.1454),
    ISOBUTANE("ic4h10", "и-Бутан", 2.5, 3.648, 408.13, 0.1756),
    BUTANE("nc4h10", "н-Бутан", 2.5, 3.784, 425.14, 0.1928),
    NEOPENTANE("neopentane", "Нео-пентан", 0.05, 3.199, 433.75, 0.197),
    ISOPENTANE("ic5h12", "и-Пентан", 0.5, 3.381, 460.39, 0.2273),
    PENTANE("nc5h12", "н-Пентан", 0.5, 3.364, 469.69, 0.251),
    HEXANE("c6h14", "н-Гексан", 0.5, 3.03, 506.4, 0.2957),
    HEPTANE("c7h16", "н-Гептан", 0.25, 2.74, 539.2, 0.3506),
    OCTANE("c8h18", "н-Октан", 0.05, 2.49, 568.4, 0.3942),
    CARBON_DIOXIDE("co2", "Диоксид углерода", 10.0, 7.386, 304.2, 0.239),
    NITROGEN("n2", "Азот", 10.0, 3.39, 126.2, 0.039),
    WATER("h2o", "Вода", 0.0, 22.064, 647.14, 0.328);

    private val criticalVolumeScale = GAS_CONSTANT * criticalTemperature / criticalPressure
    private val zeta = 0.329032 - 0.076799 * acentricFactor + 0.0211947 * acentricFactor.pow(2)
    private val omegaB = cubicRoots(2 - 3 * zeta, 3 * zeta * zeta, -zeta.pow(3))
        .filter { it > 0 }.min()
    private val omegaC = 1 - 3 * zeta
    private val omegaA = 3 * zeta.pow(2) + 3 * (1 - 2 * zeta) * omegaB + omegaB.pow(2) + omegaC
    private val alphaFactor = 0.452413 + 1.30982 * acentricFactor - 0.295937 * acentricFactor.pow(2)

    val b = omegaB * criticalVolumeScale
    val c = omegaC * criticalVolumeScale
    fun a(temperature: Double): Double = omegaA * criticalPressure * criticalVolumeScale.pow(2) *
        (1 + alphaFactor * (1 - sqrt(temperature / criticalTemperature))).pow(2)
}

internal data class DewPointResult(val temperatureC: Double, val waterMgM3: Double)

internal class DetailedDewPoint(
    dryPercent: Map<DewGas, Double>,
    c6Plus: Double = 0.0,
    lightTracePercent: Double = 0.0
) {
    private val fractions = DoubleArray(DewGas.entries.size)

    init {
        require(c6Plus in 0.0..1.0 && lightTracePercent in 0.0..100.0)
        require(DewGas.WATER !in dryPercent)
        for ((gas, percent) in dryPercent) {
            require(percent in 0.0..gas.maxPercent) { "Доля «${gas.label}» вне диапазона ГОСТ." }
        }
        val methane = dryPercent[DewGas.METHANE] ?: 0.0
        require(methane >= 60.0) { "Введите долю метана от 60 до 99,97 %." }
        val sum = dryPercent.values.sum() + c6Plus + lightTracePercent
        require(abs(sum - 100.0) <= 0.1) { "Проверьте состав. Сумма мольных долей должна быть близка к 100 %." }
        require(c6Plus == 0.0 || listOf(DewGas.HEXANE, DewGas.HEPTANE, DewGas.OCTANE).all {
            (dryPercent[it] ?: 0.0) == 0.0
        }) { "Укажите C6+ либо отдельные доли гексана, гептана и октана." }

        // Таблица 1: доли менее 0,005 %, O₂, He и H₂ относят к метану.
        // Небольшое расхождение суммы из-за округления компенсируется нормированием.
        for ((gas, percent) in dryPercent) {
            val countedAs = if (percent < 0.005) DewGas.METHANE else gas
            fractions[countedAs.ordinal] += percent / sum
        }
        fractions[DewGas.METHANE.ordinal] += lightTracePercent / sum
        fractions[(if (c6Plus < 0.005) DewGas.METHANE else DewGas.HEXANE).ordinal] += c6Plus / sum
    }

    private val dryStandardVolume = State(STANDARD_TEMPERATURE_K, STANDARD_PRESSURE_MPA, fractions, 0.0).gasVolume

    fun convert(temperatureC: Double, gaugePressure: Double): DewPointResult {
        val water = waterContent(temperatureC, gaugePressure + STANDARD_PRESSURE_MPA)
        val target = temperature(water, TARGET_DEW_POINT_ABSOLUTE_MPA)
        return DewPointResult(target, water)
    }

    fun waterContent(temperatureC: Double, absolutePressure: Double): Double {
        checkPressure(absolutePressure)
        require(temperatureC in -50.0..40.0) { "Введите точку росы от −50 до 40 °C." }
        val temperature = temperatureC + CELSIUS_OFFSET
        val waterFraction = solve(1e-10, 0.02) {
            State(temperature, absolutePressure, fractions, it).equilibriumResidual()
        }
        val wetStandardVolume = State(STANDARD_TEMPERATURE_K, STANDARD_PRESSURE_MPA, fractions, waterFraction).gasVolume
        val water = WATER_MASS_MG_PER_KMOL * waterFraction / wetStandardVolume
        checkWater(water)
        return water
    }

    fun temperature(waterMgM3: Double, absolutePressure: Double): Double {
        checkPressure(absolutePressure)
        checkWater(waterMgM3)
        // § 6.2.3, формула (36) использует молярный объём сухого газа.
        val waterFraction = waterMgM3 * dryStandardVolume / WATER_MASS_MG_PER_KMOL
        return solve(-50.0, 40.0) {
            State(it + CELSIUS_OFFSET, absolutePressure, fractions, waterFraction).equilibriumResidual()
        }
    }

    private fun checkPressure(pressure: Double) {
        require(pressure in 1.0..20.0) {
            "Детальный метод применим при 1–20 МПа абсолютного давления (0,898675–19,898675 МПа изб.)."
        }
    }

    private fun checkWater(water: Double) {
        require(water in 1.5..5736.0) { "Влагосодержание вне диапазона детального метода (1,5–5736 мг/м³)." }
    }
}

private val waterIndex get() = DewGas.WATER.ordinal

private class State(
    private val temperature: Double,
    private val pressure: Double,
    dry: DoubleArray,
    private val water: Double
) {
    private val rt = GAS_CONSTANT * temperature
    private val fractions = DoubleArray(dry.size) { if (it == waterIndex) water else dry[it] * (1 - water) }
    private val pureA = DewGas.entries.map { it.a(temperature) }
    private val gasB = DewGas.entries.sumOf { fractions[it.ordinal] * it.b }
    private val gasC = DewGas.entries.sumOf { fractions[it.ordinal] * it.c }
    private val gasA: Double
    private val waterCrossA: Double

    init {
        var a = 0.0
        var cross = 0.0
        DewGas.entries.forEachIndexed { i, first ->
            a += fractions[i].pow(2) * pureA[i]
            for (j in i + 1 until fractions.size) {
                if (fractions[i] == 0.0 || (fractions[j] == 0.0 && j != waterIndex)) continue
                val factor = interaction(first, DewGas.entries[j], temperature, pressure)
                val pairA = factor * sqrt(pureA[i] * pureA[j])
                a += 2 * fractions[i] * fractions[j] * pairA
                if (j == waterIndex) cross += fractions[i] * pairA
            }
        }
        gasA = a
        waterCrossA = cross + water * pureA[waterIndex]
    }

    val gasVolume: Double get() = volumes(gasA, gasB, gasC).max()

    fun equilibriumResidual(): Double {
        val pureWater = DewGas.WATER
        val liquidA = pureA[waterIndex]
        val liquidVolume = volumes(liquidA, pureWater.b, pureWater.c).min()
        val liquid = logFugacity(liquidVolume, liquidA, pureWater.b, pureWater.c, 0.0, 0.0, 0.0)
        val gas = logFugacity(
            gasVolume, gasA, gasB, gasC,
            2 * (waterCrossA - gasA), pureWater.b - gasB, pureWater.c - gasC
        )
        return ln(water) + gas - liquid
    }

    // Уравнение (25) в единицах МПа, м³/кмоль.
    private fun volumes(a: Double, b: Double, c: Double): List<Double> {
        val idealVolume = rt / pressure
        return cubicRoots(
            c - idealVolume,
            a / pressure - b * (b + 2 * c) - idealVolume * (b + c),
            b * (c * (b + idealVolume) - a / pressure)
        ).filter { it > b }
    }

    // Формулы (19)–(24) через остаточную энергию Гельмгольца и её производную.
    private fun logFugacity(
        volume: Double, a: Double, b: Double, c: Double, da: Double, db: Double, dc: Double
    ): Double {
        val sum = b + c
        val delta = sqrt(sum * sum + 4 * b * c)
        val dSum = db + dc
        val dDelta = (sum * dSum + 2 * (db * c + b * dc)) / delta
        val plus = volume + (sum + delta) / 2
        val minus = volume + (sum - delta) / 2
        val integral = ln(plus / minus) / delta
        val dIntegral = ((dSum + dDelta) / (2 * plus) - (dSum - dDelta) / (2 * minus) -
            integral * dDelta) / delta
        val residual = -ln1p(-b / volume) - a * integral / rt
        val compositionDerivative = db / (volume - b) - (da * integral + a * dIntegral) / rt
        val z = pressure * volume / rt
        return ln(pressure) + residual + z - 1 - ln(z) + compositionDerivative
    }
}

private fun solve(lower: Double, upper: Double, residual: (Double) -> Double): Double {
    var low = lower
    var high = upper
    val atLow = residual(low)
    val atHigh = residual(high)
    val error = "Точка росы или влагосодержание выходят за диапазон детального метода."
    require(atLow.isFinite() && atHigh.isFinite()) { error }
    if (abs(atLow) < 1e-10) return low
    if (abs(atHigh) < 1e-10) return high
    require(atLow.sign != atHigh.sign) { error }
    repeat(55) {
        val mid = (low + high) / 2
        val atMid = residual(mid)
        require(atMid.isFinite()) { "Не удалось решить уравнение фазового равновесия." }
        if (abs(atMid) < 1e-10) return mid
        if (atMid.sign == atLow.sign) low = mid else high = mid
    }
    error("Не удалось решить уравнение фазового равновесия.")
}

private fun cubicRoots(a: Double, b: Double, c: Double): List<Double> {
    val p = b - a * a / 3
    val q = 2 * a * a * a / 27 - a * b / 3 + c
    val discriminant = q * q / 4 + p * p * p / 27
    if (discriminant > 0) {
        val radical = sqrt(discriminant)
        return listOf(Math.cbrt(-q / 2 + radical) + Math.cbrt(-q / 2 - radical) - a / 3)
    }
    if (p >= 0) return listOf(-a / 3)
    val radius = 2 * sqrt(-p / 3)
    val angle = acos((-q / (2 * sqrt(-p * p * p / 27))).coerceIn(-1.0, 1.0))
    return List(3) { radius * cos((angle + it * 2 * PI) / 3) - a / 3 }
}

// Таблица А.2. Порядок пары соответствует порядку компонентов в DewGas.
private data class Binary(val first: DewGas, val second: DewGas, val intercept: Double, val slope: Double = 0.0)

private val binary by lazy { listOf(
        Binary(METHANE, ETHANE, 1.029), Binary(METHANE, PROPANE, 0.98),
        Binary(METHANE, ISOBUTANE, 1.15, -0.135), Binary(METHANE, BUTANE, 0.9962),
        Binary(METHANE, PENTANE, 1.0191), Binary(METHANE, HEXANE, 1.059, -0.062),
        Binary(METHANE, HEPTANE, 1.021), Binary(METHANE, CARBON_DIOXIDE, 0.989, -0.089),
        Binary(METHANE, NITROGEN, 0.75), Binary(ETHANE, PROPANE, 1.004),
        Binary(ETHANE, BUTANE, 1.004), Binary(ETHANE, PENTANE, 0.9992),
        Binary(ETHANE, HEPTANE, 1.0116), Binary(ETHANE, NITROGEN, 0.851),
        Binary(PROPANE, BUTANE, 1.022), Binary(PROPANE, ISOPENTANE, 1.0005),
        Binary(PROPANE, PENTANE, 0.978), Binary(PROPANE, CARBON_DIOXIDE, 1.05, -0.2),
        Binary(PROPANE, WATER, -4.371, 7.0856), Binary(BUTANE, PENTANE, 1.007),
        Binary(BUTANE, CARBON_DIOXIDE, 1.01, -0.16), Binary(BUTANE, NITROGEN, 0.914),
        Binary(BUTANE, WATER, 0.4437), Binary(PENTANE, NITROGEN, 0.91),
        Binary(HEXANE, HEPTANE, 1.031), Binary(HEXANE, NITROGEN, 0.95),
        Binary(HEPTANE, NITROGEN, 0.9029), Binary(CARBON_DIOXIDE, WATER, 0.884, -0.1949),
        Binary(NITROGEN, WATER, 1.6032, -0.7432)
).associateBy { it.first to it.second } }

private fun interaction(first: DewGas, second: DewGas, t: Double, p: Double): Double {
    if (second == DewGas.WATER && first == DewGas.METHANE) {
        val base = polynomial(t, -2.269, 0.0325776, -0.000120362, 1.42478e-7)
        if (p >= 10) return base
        val pressureTerm = 1 / p - 0.1
        return base + pressureTerm * polynomial(t, -1.7025, 0.0501076, -0.000281185, 4.4865141e-7) +
            pressureTerm.pow(2) * polynomial(t, -75.73463, 0.8025193, -0.002811313, 3.27711e-6)
    }
    if (second == DewGas.WATER && first == DewGas.ETHANE) {
        if (p >= 2.5) return 0.5
        val pressureTerm = 1 / p - 0.4
        return 0.5 + pressureTerm * polynomial(t, -33.929552, 0.43193898, -0.0019021644, 2.82646076e-6) +
            pressureTerm.pow(2) * polynomial(t, 31.39196, -0.36617343, 0.001289906, -1.3349096e-6)
    }
    val pair = binary[first to second] ?: return 1.0
    return pair.intercept + pair.slope * t / sqrt(first.criticalTemperature * second.criticalTemperature)
}

private fun polynomial(t: Double, a: Double, b: Double, c: Double, d: Double): Double =
    a + t * (b + t * (c + t * d))
