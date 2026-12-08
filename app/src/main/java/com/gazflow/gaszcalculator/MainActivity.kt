package com.gazflow.gaszcalculator

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

private val CalculatorColors = lightColorScheme(
    primary = Color(0xFF006B60),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCAF4E9),
    onPrimaryContainer = Color(0xFF063E36),
    secondaryContainer = Color(0xFFD9F2ED),
    onSecondaryContainer = Color(0xFF0D3934),
    background = Color(0xFFF1F6F7),
    onBackground = Color(0xFF142A32),
    surface = Color.White,
    onSurface = Color(0xFF142A32),
    onSurfaceVariant = Color(0xFF435B63),
    outline = Color(0xFF788E95),
    outlineVariant = Color(0xFFD2E1E4)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = CalculatorColors) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    DispatcherCalculator()
                }
            }
        }
    }
}

@Composable
private fun DispatcherCalculator() {
    val tabs = listOf("Расчёт Z", "Давление", "Точка росы")
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = pagerState.currentPage) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = pagerState.currentPage == index,
                    onClick = {
                        focusManager.clearFocus()
                        scope.launch { pagerState.scrollToPage(index) }
                    },
                    text = { Text(title) }
                )
            }
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f),
            beyondViewportPageCount = 2,
            userScrollEnabled = false
        ) { page ->
            when (page) {
                0 -> ZCalculatorScreen()
                1 -> PressureConverterScreen()
                else -> DewPointScreen()
            }
        }
    }
}

internal const val PREFS_NAME = "z_calc_prefs"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZCalculatorScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val focusManager = LocalFocusManager.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, 0) }

    var tem by remember { mutableStateOf(prefs.getString("tem", "293.15") ?: "293.15") }
    var pres by remember { mutableStateOf(prefs.getString("pres", "5") ?: "5") }
    var usePercent by remember { mutableStateOf(prefs.getBoolean("pct", false)) }
    var compositionHasC6Plus by remember { mutableStateOf(prefs.getBoolean("c6_plus", false)) }

    val fieldValues = remember {
        mutableStateListOf<String>().apply {
            COMPONENTS.forEach { c ->
                val saved = prefs.getString("comp_${c.key}", null)
                val defaultShown = if (usePercent) c.default * 100 else c.default
                add(saved ?: formatNumber(defaultShown))
            }
        }
    }

    var result by remember { mutableStateOf<Double?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var isCalculating by remember { mutableStateOf(false) }
    var calcTrigger by remember { mutableStateOf(0) }
    var isReadingPassport by remember { mutableStateOf(false) }
    var passportPreview by remember { mutableStateOf<PassportComposition?>(null) }
    var passportError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) { photos ->
        if (photos.isEmpty() || isReadingPassport) return@rememberLauncherForActivityResult
        isReadingPassport = true
        scope.launch {
            try {
                if (photos.size > 5) throw PassportImportException("Выберите до пяти фото страниц одного паспорта.")
                passportPreview = withContext(Dispatchers.IO) {
                    PassportPhotoReader.read(context.applicationContext, photos)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PassportImportException) {
                passportError = e.message
            } catch (e: Exception) {
                Log.w("ZCalculator", "Не удалось прочитать паспорт газа", e)
                passportError = "Не удалось обработать фото паспорта. Выберите чёткие фото страниц и повторите попытку."
            } finally {
                isReadingPassport = false
            }
        }
    }

    fun persist() {
        prefs.edit().apply {
            putString("tem", tem)
            putString("pres", pres)
            putBoolean("pct", usePercent)
            putBoolean("c6_plus", compositionHasC6Plus)
            COMPONENTS.forEachIndexed { i, c -> putString("comp_${c.key}", fieldValues[i]) }
            apply()
        }
    }

    passportError?.let { message ->
        AlertDialog(
            onDismissRequest = { passportError = null },
            title = { Text("Паспорт газа") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { passportError = null }) { Text("Закрыть") } }
        )
    }
    passportPreview?.let { composition ->
        val missing = remember(composition) { COMPONENTS.filter { it.key !in composition.shares } }
        val manualValues = remember(composition) { mutableStateMapOf<String, String>() }
        val manualShares = manualValues.mapNotNull { (key, input) ->
            GasPassport.manualShare(input)?.let { key to it }
        }.toMap()
        val shares = composition.shares + manualShares
        val total = GasPassport.totalPercent(shares.values)
        val complete = shares.size == COMPONENTS.size
        val validTotal = GasPassport.isAcceptableTotal(total)
        var usesC6Plus by remember(composition) { mutableStateOf(composition.usesC6Plus) }
        AlertDialog(
            onDismissRequest = { passportPreview = null },
            title = { Text("Проверьте состав") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Сверьте мольные проценты с паспортом. Импорт заменит текущий состав.")
                    if (missing.isNotEmpty()) {
                        Text("Введите пропущенные значения в мольных процентах. Для отсутствующего компонента укажите 0.")
                        for (component in missing) {
                            val input = manualValues[component.key].orEmpty()
                            OutlinedTextField(
                                value = input,
                                onValueChange = { manualValues[component.key] = it },
                                label = { Text(component.label) },
                                suffix = { Text("%") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                isError = input.isNotBlank() && component.key !in manualShares
                            )
                        }
                        if ("c6h14" !in composition.shares && !composition.usesC6Plus) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = usesC6Plus, onCheckedChange = { usesC6Plus = it })
                                Text("В паспорте указана группа C6+")
                            }
                        }
                    }
                    if (usesC6Plus) Text("Группа C6+ попадёт в поле «Гексан».")
                    if (composition.shares.values.any { it.belowLimit }) {
                        Text("Для следовых долей ниже предела измерения будет подставлен 0.")
                    }
                    if (complete) {
                        Text(
                            "Сумма ${total.stripTrailingZeros().toPlainString().replace('.', ',')} %." +
                                if (validTotal) "" else " Проверьте доли. Допустимая сумма от 99 до 101 %.",
                            color = if (validTotal) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                        )
                    }
                    for (component in COMPONENTS) {
                        val share = composition.shares[component.key] ?: continue
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(component.label, Modifier.weight(1f))
                            val limit = if (share.belowLimit) "< " else ""
                            Text("$limit${share.percent.toPlainString().replace('.', ',')} %")
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = complete && validTotal, onClick = {
                    COMPONENTS.forEachIndexed { index, component ->
                        fieldValues[index] = shares.getValue(component.key).asFieldValue(usePercent)
                    }
                    compositionHasC6Plus = usesC6Plus
                    persist()
                    result = null
                    errorMsg = null
                    passportPreview = null
                }) { Text("Заполнить") }
            },
            dismissButton = { TextButton(onClick = { passportPreview = null }) { Text("Отмена") } }
        )
    }

    val fractionsNow: List<Double> = fieldValues.map { v ->
        val d = v.toDoubleFlexible() ?: 0.0
        if (usePercent) d / 100.0 else d
    }
    val sum = fractionsNow.sum()
    val sumOk = kotlin.math.abs(sum - 1.0) < 0.001

    // Snapshot of the inputs that were valid at the moment "Рассчитать" was pressed.
    var pendingTem by remember { mutableStateOf(0.0) }
    var pendingPres by remember { mutableStateOf(0.0) }
    var pendingFractions by remember { mutableStateOf(DoubleArray(12)) }

    LaunchedEffect(calcTrigger) {
        if (calcTrigger == 0) return@LaunchedEffect
        isCalculating = true
        try {
            val z = withContext(Dispatchers.Default) {
                GasCompressibility.calculate(pendingTem, pendingPres, pendingFractions)
            }
            if (z.isFinite()) {
                result = z
                errorMsg = null
            } else {
                result = null
                errorMsg = "Расчёт не сошёлся (получено $z) — проверьте единицы T/P и состав."
            }
        } catch (e: Throwable) {
            Log.e("ZCalculator", "Ошибка расчёта Z", e)
            result = null
            errorMsg = "Ошибка расчёта: ${e.message ?: e::class.simpleName}"
        } finally {
            isCalculating = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF102E39),
            contentColor = Color.White
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_gas_z_mark),
                    contentDescription = null,
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    "Коэффициент сжимаемости газа",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        errorMsg?.let { msg ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(msg, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp)
            }
        }

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = tem,
                        onValueChange = { tem = it; persist() },
                        label = { Text("Температура T", style = MaterialTheme.typography.bodySmall) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = pres,
                        onValueChange = { pres = it; persist() },
                        label = { Text("Давление P", style = MaterialTheme.typography.bodySmall) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
            }
        }

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Компонентный состав", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TextButton(
                        onClick = {
                            focusManager.clearFocus()
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        enabled = !isReadingPassport && !isCalculating,
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Text(if (isReadingPassport) "Читаем фото…" else "Загрузить паспорт")
                    }
                }

                SingleChoiceSegmented(
                    options = listOf("Доли (0–1)", "% мол."),
                    selectedIndex = if (usePercent) 1 else 0,
                    onSelect = { idx ->
                        val newPercent = idx == 1
                        if (newPercent != usePercent) {
                            // convert currently entered values to the new unit
                            for (i in fieldValues.indices) {
                                val d = fieldValues[i].toDoubleFlexible() ?: 0.0
                                val fraction = if (usePercent) d / 100.0 else d
                                fieldValues[i] = formatNumber(if (newPercent) fraction * 100.0 else fraction)
                            }
                            usePercent = newPercent
                            persist()
                        }
                    }
                )

                COMPONENTS.indices.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { index ->
                            OutlinedTextField(
                                value = fieldValues[index],
                                onValueChange = {
                                    fieldValues[index] = it
                                    if (COMPONENTS[index].key == "c6h14") compositionHasC6Plus = false
                                    persist()
                                },
                                label = {
                                    Text(COMPONENTS[index].label, style = MaterialTheme.typography.bodySmall)
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                        }
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Сумма долей:", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (usePercent) "${"%.3f".format(sum * 100)} %" else "%.5f".format(sum),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (sumOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    focusManager.clearFocus()
                    errorMsg = null
                    result = null
                    val t = tem.toDoubleFlexible()
                    val p = pres.toDoubleFlexible()
                    if (t == null || p == null) {
                        errorMsg = "Проверьте значения температуры и давления."
                        return@Button
                    }
                    if (p == 0.0) {
                        errorMsg = "Давление не может быть равно нулю."
                        return@Button
                    }
                    if (kotlin.math.abs(sum - 1.0) > 0.01) {
                        errorMsg = "Сумма мольных долей должна быть близка к 1 (сейчас: " +
                            (if (usePercent) "${"%.2f".format(sum * 100)}%" else "%.4f".format(sum)) +
                            "). Проверьте состав перед расчётом."
                        return@Button
                    }
                    pendingTem = t
                    pendingPres = p
                    pendingFractions = fractionsNow.toDoubleArray()
                    calcTrigger++
                },
                enabled = !isCalculating && !isReadingPassport,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (isCalculating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Считаем…")
                } else {
                    Text("Рассчитать Z")
                }
            }

            OutlinedButton(
                onClick = {
                    tem = "293.15"
                    pres = "5"
                    usePercent = false
                    compositionHasC6Plus = false
                    for (i in COMPONENTS.indices) {
                        fieldValues[i] = formatNumber(COMPONENTS[i].default)
                    }
                    result = null
                    errorMsg = null
                    persist()
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Text("Сбросить")
            }
        }

        result?.let { z ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Коэффициент сжимаемости Z",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "%.4f".format(z),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SingleChoiceSegmented(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, label ->
            SegmentedButton(
                selected = i == selectedIndex,
                onClick = { onSelect(i) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size)
            ) {
                Text(label, fontSize = 13.sp)
            }
        }
    }
}

fun formatNumber(d: Double): String {
    return if (d == d.toLong().toDouble()) {
        d.toLong().toString()
    } else {
        // trim trailing zeros while keeping reasonable precision
        var s = "%.6f".format(d)
        while (s.contains('.') && (s.endsWith('0'))) s = s.dropLast(1)
        if (s.endsWith('.')) s = s.dropLast(1)
        s
    }
}

/**
 * Parses a number typed by the user, accepting both "." and ","
 * as the decimal separator (Russian-locale keyboards produce ",").
 */
fun String.toDoubleFlexible(): Double? = this.trim().replace(',', '.').toDoubleOrNull()
