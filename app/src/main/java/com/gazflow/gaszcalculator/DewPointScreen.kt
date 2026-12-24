package com.gazflow.gaszcalculator

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.floor
import kotlin.math.log10

private val dryGases = DewGas.entries.filter { it != DewGas.WATER }
private val compositionLabels = dryGases.map { it.label } + listOf("C6+", "O₂ + He + H₂")

@Composable
internal fun DewPointScreen() {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, 0) }
    var temperature by rememberSaveable { mutableStateOf("") }
    var pressure by rememberSaveable { mutableStateOf("") }
    var composition by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var draft by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var result by remember { mutableStateOf<DewPointResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var compositionError by remember { mutableStateOf<String?>(null) }

    draft?.let { values ->
        AlertDialog(
            onDismissRequest = { draft = null },
            title = { Text("Состав газа") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).imePadding(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Мольные доли, %. Для тяжёлых компонентов укажите C6+ либо отдельные доли.")
                    TextButton(onClick = {
                        if (!prefs.contains("comp_ch4")) {
                            compositionError = "Сначала введите состав или загрузите паспорт на вкладке «Расчёт Z»."
                            return@TextButton
                        }
                        val savedFields = COMPONENTS.associate { it.key to prefs.getString("comp_${it.key}", null) }
                        if (savedFields.values.any { it == null || parsePressure(it) == null }) {
                            compositionError = "Проверьте значения состава на вкладке «Расчёт Z»."
                            return@TextButton
                        }
                        val percent = prefs.getBoolean("pct", false)
                        val grouped = prefs.getBoolean("c6_plus", false)
                        fun fromZ(key: String) = savedFields[key]?.let(::parsePressure)
                            ?.let { if (percent) it else it.movePointRight(2) }
                        draft = ArrayList(dryGases.map { gas ->
                            if (grouped && gas == DewGas.HEXANE) "" else fromZ(gas.key)?.stripTrailingZeros()?.toPlainString().orEmpty()
                        } + listOf(
                            if (grouped) fromZ("c6h14")?.stripTrailingZeros()?.toPlainString().orEmpty() else "",
                            ((fromZ("he") ?: BigDecimal.ZERO) + (fromZ("h2") ?: BigDecimal.ZERO)).stripTrailingZeros().toPlainString()
                        ))
                        compositionError = null
                    }) { Text("Взять состав из расчёта Z") }
                    compositionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    compositionLabels.indices.chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (index in row) {
                                OutlinedTextField(
                                    value = values[index],
                                    onValueChange = { value ->
                                        draft = ArrayList(values).apply { this[index] = value }
                                        compositionError = null
                                    },
                                    label = { Text(compositionLabels[index], style = MaterialTheme.typography.bodySmall) },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        readComposition(values)
                        composition = values
                        draft = null
                        result = null
                        error = null
                    } catch (e: IllegalArgumentException) {
                        compositionError = e.message
                    }
                }) { Text("Применить") }
            },
            dismissButton = { TextButton(onClick = { draft = null }) { Text("Отмена") } }
        )
    }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Пересчёт к 3,92 МПа (абс.)", style = MaterialTheme.typography.titleLarge)
        Text("ГОСТ 34807-2021 · детальный метод", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = temperature,
            onValueChange = { temperature = it; result = null; error = null },
            label = { Text("Измеренная точка росы по воде, °C") },
            trailingIcon = {
                TextButton(onClick = {
                    temperature = if (temperature.startsWith('-')) temperature.drop(1) else "-$temperature"
                    result = null
                    error = null
                }) { Text("±") }
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        )
        OutlinedTextField(
            value = pressure,
            onValueChange = { pressure = it; result = null; error = null },
            label = { Text("Давление измерения, МПа (изб.)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
        )
        OutlinedButton(
            onClick = {
                focus.clearFocus()
                compositionError = null
                draft = composition ?: ArrayList(List(compositionLabels.size) { "" })
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (composition == null) "Указать состав газа" else "Изменить состав газа") }
        Button(
            onClick = {
                focus.clearFocus()
                result = null
                error = null
                try {
                    val t = requireNotNull(temperature.toDoubleFlexible()) { "Введите измеренную точку росы." }
                    val p = requireNotNull(pressure.toDoubleFlexible()) { "Введите избыточное давление измерения." }
                    val values = requireNotNull(composition) { "Укажите измеренный состав газа." }
                    result = readComposition(values).convert(t, p)
                } catch (e: IllegalArgumentException) {
                    error = e.message
                } catch (_: IllegalStateException) {
                    error = "Не удалось решить уравнение фазового равновесия."
                } catch (_: NoSuchElementException) {
                    error = "Не удалось найти объём газовой или конденсированной фазы."
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Рассчитать") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { answer ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Точка росы по воде при 3,92 МПа (абс.)")
                    Text(answer.temperatureText(), style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (detailedDewPointUncertaintyC(answer.waterMgM3) != null)
                            "± Расширенная неопределённость расчёта (ГОСТ 34807-2021, Изм. 1, табл. 7; k = 2, P ≈ 95 %). Не включает неопределённость измерений."
                        else "Расширенная неопределённость расчёта недоступна: влагосодержание вне диапазона таблицы 7.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    HorizontalDivider()
                    Text("Влагосодержание при 20 °C и 0,101325 МПа (абс.)")
                    Text(answer.waterText(), style = MaterialTheme.typography.headlineSmall)
                    Text("± Расширенная неопределённость расчёта влагосодержания, k = 2", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private fun readComposition(values: List<String>): DetailedDewPoint {
    val shares = values.mapIndexed { index, text ->
        if (text.isBlank()) 0.0 else {
            requireNotNull(text.toDoubleFlexible()) { "Проверьте долю «${compositionLabels[index]}»." }
        }
    }
    return DetailedDewPoint(dryGases.zip(shares).toMap(), shares[dryGases.size], shares.last())
}

// ГОСТ 34807-2021, таблица 4: действующее отображение влагосодержания.
private fun DewPointResult.waterText(): String {
    val relative = when {
        waterMgM3 <= 3.75 -> 0.30
        waterMgM3 <= 9 -> 0.275
        waterMgM3 <= 50 -> 0.245
        waterMgM3 <= 350 -> 0.195
        waterMgM3 <= 1500 -> 0.15
        else -> 0.115
    }
    val uncertainty = waterMgM3 * relative
    val magnitude = floor(log10(uncertainty)).toInt()
    val firstDigit = uncertainty / Math.pow(10.0, magnitude.toDouble())
    val scale = (if (firstDigit < 3) 1 else 0) - magnitude
    return "${waterMgM3.localized(scale)} ± ${uncertainty.localized(scale)} мг/м³"
}

private fun Double.localized(scale: Int): String =
    BigDecimal.valueOf(this).setScale(scale, RoundingMode.HALF_UP).toPlainString().replace('.', ',')
