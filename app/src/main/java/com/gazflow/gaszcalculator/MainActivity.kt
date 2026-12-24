package com.gazflow.gaszcalculator

import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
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

private data class PdfSelection(val uri: Uri, val pageCount: Int)

private val passportComponentKeys = COMPONENTS.map { it.key }
private val passportDraftSaver = listSaver<PassportDraft?, String>(
    save = { draft -> draft?.toSavedFields(passportComponentKeys).orEmpty() },
    restore = { fields -> PassportDraft.restoreFields(passportComponentKeys, fields) },
)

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
    var invalidInputEpoch by remember { mutableStateOf(0) }
    var conversionIssues by remember { mutableStateOf(emptySet<Int>()) }
    var compositionActionError by remember { mutableStateOf<String?>(null) }
    var isReadingPassport by remember { mutableStateOf(false) }
    var passportDraft by rememberSaveable(stateSaver = passportDraftSaver) {
        mutableStateOf<PassportDraft?>(null)
    }
    var passportError by remember { mutableStateOf<String?>(null) }
    var pdfSelection by remember { mutableStateOf<PdfSelection?>(null) }
    var pdfJob by remember { mutableStateOf<Job?>(null) }
    var pdfProgress by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) { photos ->
        if (photos.isEmpty() || isReadingPassport) return@rememberLauncherForActivityResult
        isReadingPassport = true
        scope.launch {
            try {
                if (photos.size > 5) throw PassportImportException("Выберите до пяти фото страниц одного паспорта.")
                val parsed = withContext(Dispatchers.IO) {
                    PassportPhotoReader.read(context.applicationContext, photos)
                }
                passportDraft = PassportDraft.from(parsed)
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

    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || isReadingPassport) return@rememberLauncherForActivityResult
        isReadingPassport = true
        scope.launch {
            try {
                val count = withContext(Dispatchers.IO) { PassportPdfReader.pageCount(context.applicationContext, uri) }
                pdfSelection = PdfSelection(uri, count)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PassportImportException) {
                passportError = e.message
            } catch (e: Exception) {
                Log.w("ZCalculator", "Не удалось открыть PDF паспорта", e)
                passportError = "Не удалось открыть PDF. Проверьте файл и повторите попытку."
            } finally {
                isReadingPassport = false
            }
        }
    }

    fun readPdfPage(selection: PdfSelection, index: Int?) {
        if (isReadingPassport) return
        pdfSelection = null
        isReadingPassport = true
        pdfProgress = "Читаем PDF…"
        pdfJob = scope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    val workerContext = coroutineContext
                    if (index == null) PassportPdfReader.readAll(context.applicationContext, selection.uri, selection.pageCount) { page ->
                        workerContext.ensureActive()
                        scope.launch { pdfProgress = "Страница $page из ${selection.pageCount}" }
                    } else PassportPdfReader.readPage(context.applicationContext, selection.uri, index, selection.pageCount)
                }
                passportDraft = PassportDraft.from(parsed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PassportImportException) {
                passportError = e.message
            } catch (e: Exception) {
                Log.w("ZCalculator", "Не удалось прочитать PDF", e)
                passportError = "Не удалось обработать PDF. Проверьте документ или используйте чёткое фото."
            } finally {
                isReadingPassport = false
                pdfJob = null
                pdfProgress = ""
            }
        }
    }

    fun invalidateZResult() {
        invalidInputEpoch++
        result = null
        errorMsg = null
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

    pdfSelection?.let { selection ->
        var selectedPage by remember(selection) { mutableStateOf("1") }
        var allPages by remember(selection) { mutableStateOf(true) }
        val index = PassportPdfLimits.pageIndex(selectedPage, selection.pageCount)
        AlertDialog(
            onDismissRequest = { pdfSelection = null },
            title = { Text("Паспорт PDF") },
            text = {
                Column(Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("В документе страниц: ${selection.pageCount}. По умолчанию распознаются все страницы одного паспорта.")
                    Text("Не объединяйте разные паспорта. Если документ содержит несколько паспортов, выберите нужную страницу.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = allPages, onCheckedChange = { allPages = it })
                        Text("Все страницы")
                    }
                    if (!allPages) OutlinedTextField(
                        value = selectedPage,
                        onValueChange = { if (it.length <= 3 && it.all(Char::isDigit)) selectedPage = it },
                        label = { Text("Номер страницы (1–${selection.pageCount})") },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        isError = index == null,
                    )
                }
            },
            confirmButton = {
                Button(enabled = allPages || index != null, onClick = { readPdfPage(selection, if (allPages) null else index) }) { Text("Распознать") }
            },
            dismissButton = { TextButton(onClick = { pdfSelection = null }) { Text("Отмена") } }
        )
    }

    if (pdfJob != null) AlertDialog(
        onDismissRequest = { pdfJob?.cancel() },
        title = { Text("Распознавание PDF") },
        text = { Text(pdfProgress) },
        confirmButton = { TextButton(onClick = { pdfJob?.cancel(); pdfProgress = "Отмена…" }) { Text("Отмена") } },
    )

    passportError?.let { message ->
        AlertDialog(
            onDismissRequest = { passportError = null },
            title = { Text("Паспорт газа") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { passportError = null }) { Text("Закрыть") } }
        )
    }
    passportDraft?.let { draft ->
        // After Activity recreation, keep the fields but explicitly ask to confirm again.
        var checkedAgainstPassport by remember { mutableStateOf(false) }
        val shares = draft.resolvedShares(passportComponentKeys)
        val missing = draft.unfilledKeys(passportComponentKeys)
        val total = GasPassport.totalPercent(shares.values)
        val complete = missing.isEmpty()
        val validTotal = GasPassport.isAcceptableTotal(total)
        val draftList = rememberLazyListState()
        val firstMissing = missing.firstOrNull()?.let { passportComponentKeys.indexOf(it) }

        AlertDialog(
            onDismissRequest = { passportDraft = null },
            title = { Text("Проверьте состав") },
            text = {
                Column(Modifier.imePadding()) {
                    if (firstMissing != null) {
                        Text("Незаполненных или неверных полей: ${missing.size}")
                        TextButton(onClick = {
                            scope.launch { draftList.animateScrollToItem(firstMissing + 1) }
                        }) { Text("К первому полю") }
                    }
                    LazyColumn(
                        state = draftList,
                        modifier = Modifier.heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item {
                            Column {
                                Text("Сверьте каждую строку с паспортом. Здесь нужны мольные проценты, а не доли от 0 до 1. Импорт заменит текущий состав.")
                                Text("Заполните пустые поля. Если в паспорте указано 0, введите 0.")
                                if (draft.recognized.scannedPages > 0) {
                                    Text("Обработано страниц PDF: ${draft.recognized.scannedPages}.")
                                    if (draft.recognized.conflicts.isNotEmpty() || draft.recognized.completeTablePages.size > 1) {
                                        Text("Возможно, PDF содержит разные паспорта. Сверьте все строки с одним паспортом; при необходимости отмените импорт и выберите одну страницу.", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                        items(COMPONENTS, key = { it.key }) { component ->
                            val key = component.key
                            val conflict = key in draft.recognized.conflicts
                            val recognized = if (conflict) null else draft.recognized.shares[key]
                            val edited = key in draft.edits
                            val input = draft.inputFor(key)
                            val invalid = shares[key] == null
                            val pageRefs = draft.recognized.sourcePages[key].orEmpty().sorted().joinToString(", ")
                            val pageHint = if (pageRefs.isNotEmpty()) "Стр. $pageRefs. " else ""
                            val rowHint = when {
                                invalid && input.isNotBlank() -> "Введите число от 0 до 100 %."
                                invalid && conflict -> "${pageHint}Разные значения. Сверьте с паспортом."
                                invalid -> "Значение не заполнено."
                                recognized?.belowLimit == true && !edited ->
                                    "В паспорте указано «менее». Без правки в расчёт попадёт 0."
                                recognized?.belowLimit == true ->
                                    "Введённое вручную число будет использовано как точное, без признака «менее»."
                                pageHint.isNotEmpty() -> pageHint.trim()
                                else -> null
                            }
                            OutlinedTextField(
                                value = input,
                                onValueChange = { value ->
                                    if (value != input && value.length <= PassportDraft.MAX_INPUT_LENGTH) {
                                        passportDraft = (passportDraft ?: draft).withEdit(key, value)
                                        checkedAgainstPassport = false
                                    }
                                },
                                label = { Text(component.label) },
                                suffix = { Text("%") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                isError = invalid && input.isNotBlank(),
                                supportingText = if (rowHint != null) { { Text(rowHint) } } else null
                            )
                        }
                        item {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = draft.usesC6Plus, onCheckedChange = {
                                        passportDraft = (passportDraft ?: draft).copy(usesC6Plus = it)
                                        checkedAgainstPassport = false
                                    })
                                    Text("В паспорте указана группа C6+ вместо гексана")
                                }
                                if (draft.usesC6Plus) Text("Группа C6+ попадёт в поле «Гексан».")
                                if (complete) {
                                    Text(
                                        "Сумма " + total.stripTrailingZeros().toPlainString().replace('.', ',') + " %." +
                                            if (validTotal) "" else " Проверьте доли. Допустимая сумма от 99 до 101 %.",
                                        color = if (validTotal) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                                    )
                                } else {
                                    Text("Сумма будет показана, когда все поля заполнены.")
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = checkedAgainstPassport, onCheckedChange = { checkedAgainstPassport = it })
                                    Text("Подтверждаю: в паспорте мольные проценты, все строки сверены.")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = complete && validTotal && checkedAgainstPassport, onClick = {
                    COMPONENTS.forEachIndexed { index, component ->
                        fieldValues[index] = shares.getValue(component.key).asFieldValue(usePercent)
                    }
                    compositionHasC6Plus = draft.usesC6Plus
                    conversionIssues = emptySet()
                    compositionActionError = null
                    persist()
                    invalidateZResult()
                    passportDraft = null
                }) { Text("Заполнить") }
            },
            dismissButton = { TextButton(onClick = { passportDraft = null }) { Text("Отмена") } }
        )
    }

    val composition = readZComposition(fieldValues, usePercent)
    val fractionsNow = composition.values
    val total = assessZComposition(fractionsNow)
    val temperatureK = parsePositiveZInput(tem)
    val absolutePressureMpa = parsePositiveZInput(pres)
    val totalColor = when (total.status) {
        ZTotalStatus.OK -> MaterialTheme.colorScheme.primary
        ZTotalStatus.WARNING -> MaterialTheme.colorScheme.tertiary
        ZTotalStatus.REJECTED -> MaterialTheme.colorScheme.error
    }

    // Snapshot of the inputs that were valid at the moment "Рассчитать" was pressed.
    var pendingTem by remember { mutableStateOf(0.0) }
    var pendingPres by remember { mutableStateOf(0.0) }
    var pendingFractions by remember { mutableStateOf(DoubleArray(12)) }
    var pendingInputEpoch by remember { mutableStateOf(0) }

    LaunchedEffect(calcTrigger) {
        if (calcTrigger == 0) return@LaunchedEffect
        isCalculating = true
        val inputEpoch = pendingInputEpoch
        try {
            val z = withContext(Dispatchers.Default) {
                GasCompressibility.calculate(pendingTem, pendingPres, pendingFractions)
            }
            if (inputEpoch != invalidInputEpoch) return@LaunchedEffect
            if (z.isFinite()) {
                result = z
                errorMsg = null
            } else {
                result = null
                errorMsg = "Расчёт не сошёлся (получено $z) — проверьте единицы T/P и состав."
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (inputEpoch != invalidInputEpoch) return@LaunchedEffect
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
                        onValueChange = { tem = it; invalidateZResult(); persist() },
                        label = { Text("Температура, K", style = MaterialTheme.typography.bodySmall) },
                        isError = temperatureK == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = pres,
                        onValueChange = { pres = it; invalidateZResult(); persist() },
                        label = { Text("Давление, МПа (абс.)", style = MaterialTheme.typography.bodySmall) },
                        isError = absolutePressureMpa == null,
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
                        Text("Фото")
                    }
                    TextButton(
                        onClick = {
                            focusManager.clearFocus()
                            pdfPicker.launch(arrayOf("application/pdf"))
                        },
                        enabled = !isReadingPassport && !isCalculating,
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) { Text("PDF") }
                }
                Text(
                    if (isReadingPassport) "Читаем паспорт…" else "Импорт паспорта: до 5 фото или PDF целиком или одна страница (до 25 МБ, до 100 страниц).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                SingleChoiceSegmented(
                    options = listOf("Доли (0–1)", "% мол."),
                    selectedIndex = if (usePercent) 1 else 0,
                    onSelect = { idx ->
                        val newPercent = idx == 1
                        if (newPercent != usePercent) {
                            val conversion = convertZComposition(fieldValues, usePercent)
                            val values = conversion.values
                            if (values == null) {
                                conversionIssues = conversion.invalidRows
                                compositionActionError = "Единицы не изменены. Проверьте отмеченные поля."
                            } else {
                                val formatted = values.map(::formatNumber)
                                formatted.forEachIndexed { index, value -> fieldValues[index] = value }
                                conversionIssues = emptySet()
                                compositionActionError = null
                                usePercent = newPercent
                                invalidateZResult()
                                persist()
                            }
                        }
                    }
                )

                compositionActionError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                COMPONENTS.indices.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { index ->
                            val issue = when (index) {
                                in composition.invalidRows -> "Введите конечное число ≥ 0"
                                in conversionIssues -> "Значение не переводится"
                                else -> null
                            }
                            OutlinedTextField(
                                value = fieldValues[index],
                                onValueChange = {
                                    fieldValues[index] = it
                                    conversionIssues = conversionIssues - index
                                    compositionActionError = null
                                    invalidateZResult()
                                    if (COMPONENTS[index].key == "c6h14") compositionHasC6Plus = false
                                    persist()
                                },
                                label = {
                                    Text(COMPONENTS[index].label, style = MaterialTheme.typography.bodySmall)
                                },
                                isError = issue != null,
                                supportingText = if (issue != null) { { Text(issue) } } else null,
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
                        total.sum?.let { sum ->
                            if (usePercent) "${"%.3f".format(sum * 100)} %" else "%.5f".format(sum)
                        } ?: "—",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = totalColor
                    )
                }
                total.deviation?.let { deviation ->
                    val detail = if (usePercent) "%+.3f п. п.".format(deviation * 100) else "%+.5f".format(deviation)
                    Text("Отклонение: $detail", fontSize = 12.sp, color = totalColor)
                }
                val totalMessage = when (total.status) {
                    ZTotalStatus.OK -> null
                    ZTotalStatus.WARNING -> "Расчёт доступен, но сумма отличается от нормы. Проверьте состав."
                    ZTotalStatus.REJECTED -> if (total.sum == null) null else "Сумма вне допуска ±1 %. Проверьте состав."
                }
                totalMessage?.let { Text(it, fontSize = 12.sp, color = totalColor) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    focusManager.clearFocus()
                    errorMsg = null
                    result = null
                    if (fractionsNow == null) {
                        compositionActionError = "Расчёт не выполнен. Проверьте отмеченные поля."
                        return@Button
                    }
                    compositionActionError = null
                    if (!total.canCalculate) {
                        errorMsg = if (total.sum == null) "Проверьте состав: сумма должна быть конечной."
                        else "Проверьте состав: сумма вне допуска ±1 %."
                        return@Button
                    }
                    if (temperatureK == null || absolutePressureMpa == null) {
                        errorMsg = "Введите температуру в K и абсолютное давление в МПа: оба значения должны быть больше нуля."
                        return@Button
                    }
                    pendingTem = temperatureK
                    pendingPres = absolutePressureMpa
                    pendingFractions = fractionsNow.toDoubleArray()
                    pendingInputEpoch = invalidInputEpoch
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
                    conversionIssues = emptySet()
                    compositionActionError = null
                    for (i in COMPONENTS.indices) {
                        fieldValues[i] = formatNumber(COMPONENTS[i].default)
                    }
                    invalidateZResult()
                    persist()
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Text("Сбросить")
            }
        }

        result?.takeIf { total.canCalculate && temperatureK != null && absolutePressureMpa != null }?.let { z ->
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
