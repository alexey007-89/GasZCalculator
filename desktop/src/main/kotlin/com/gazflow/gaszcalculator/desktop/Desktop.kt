package com.gazflow.gaszcalculator.desktop

import com.gazflow.gaszcalculator.*
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import java.math.BigDecimal
import java.math.RoundingMode
import javax.swing.*
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

fun main(args: Array<String>) {
    if (args.firstOrNull() == "--ocr-check") {
        require(args.size in 2..6) { "Укажите от одного до пяти файлов JPEG или PNG." }
        val checked = DesktopPassportReader.read(args.drop(1).map { java.nio.file.Path.of(it) })
        println("LOCAL_OCR fields=${checked.shares.size} conflicts=${checked.conflicts.size}")
        return
    }
    if (args.firstOrNull() == "--pdf-ocr-check") {
        require(args.size in 2..3) { "Укажите путь к PDF и, при необходимости, номер страницы." }
        val checked = DesktopPassportReader.readPdfReport(java.nio.file.Path.of(args[1]), args.getOrNull(2)?.toInt()).composition
        println("LOCAL_OCR fields=${checked.shares.size} conflicts=${checked.conflicts.size}")
        return
    }
    if (args.firstOrNull() == "--dew-result-check") {
        require(args.size == 3 + dewCompositionLabels.size) { "Укажите измеренную температуру, избыточное давление и мольные проценты." }
        val t = requireNotNull(finiteDecimal(args[1]))
        val p = requireNotNull(finiteDecimal(args[2]))
        println(formatDewPointResult(readDewComposition(args.drop(3)).convert(t, p)))
        return
    }
    SwingUtilities.invokeLater {
        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
        JFrame("GasZCalculator · настольный прототип").apply {
            defaultCloseOperation = JFrame.EXIT_ON_CLOSE
            contentPane.add(createTabs())
            minimumSize = Dimension(540, 420)
            size = Dimension(740, 650)
            setLocationRelativeTo(null)
            isVisible = true
        }
    }
}

internal fun createTabs(): JTabbedPane {
    val z = zTab()
    return JTabbedPane().apply {
        addTab("Расчёт Z", z.panel)
        addTab("Давление", pressureTab())
        addTab("Точка росы", dewTab(z.dewComposition))
    }
}

private data class ZPanel(val panel: JPanel, val dewComposition: () -> List<String>)

private fun zTab(): ZPanel {
    val form = CalculatorForm()
    val temperature = form.field("Температура, K", "293,15")
    val pressure = form.field("Давление, МПа (абс.)", "5")
    val modes = JComboBox(arrayOf("Доли (0–1)", "% мол.")).also { form.row("Единицы состава", it) }
    val importButton = JButton("Загрузить паспорт газа").also { form.row("Импорт", it) }
    val exportButton = JButton("Экспорт состава в Excel").also { form.row("Экспорт", it) }
    val parts = COMPONENTS.map { form.field(it.label, BigDecimal.valueOf(it.default).toPlainString()) }
    val c6Plus = JCheckBox("Поле «Гексан» содержит группу C6+").also { form.row("Тяжёлые компоненты", it) }
    importButton.addActionListener {
        choosePassport(importButton) { passport ->
            val shares = passport.shares
            c6Plus.isSelected = passport.usesC6Plus
            COMPONENTS.forEachIndexed { index, component ->
                parts[index].text = shares.getValue(component.key).asFieldValue(modes.selectedIndex == 1)
            }
            form.invalidateResult()
        }
    }
    var modeIndex = modes.selectedIndex
    modes.addActionListener {
        val next = modes.selectedIndex
        if (next != modeIndex) {
            val converted = convertDesktopComposition(parts.map { it.text }, modeIndex == 1)
            if (converted == null) {
                modes.selectedIndex = modeIndex
                form.show("Единицы не изменены: проверьте значения состава.")
            } else {
                modeIndex = next
                parts.zip(converted).forEach { (field, value) ->
                    field.text = value.stripTrailingZeros().toPlainString()
                }
                form.invalidateResult()
            }
        }
    }
    exportButton.addActionListener { chooseCompositionExport(exportButton, parts.map { it.text }, modeIndex == 1, c6Plus.isSelected) }
    form.onCalculate {
        val t = requireNotNull(parsePositiveZInput(temperature.text)) { "Введите положительную температуру в K." }
        val p = requireNotNull(parsePositiveZInput(pressure.text)) { "Введите положительное абсолютное давление в МПа." }
        val values = requireNotNull(readZComposition(parts.map { it.text }, modeIndex == 1).values) {
            "Проверьте состав: нужны конечные неотрицательные числа."
        }
        val total = assessZComposition(values)
        require(total.canCalculate) { "Сумма вне допуска ±1 %." }
        val job: () -> String = {
            val z = GasCompressibility.calculate(t, p, values.toDoubleArray())
            check(z.isFinite()) { "Не удалось получить конечное Z." }
            "Z = ${z.localized(4)}" + if (total.status == ZTotalStatus.WARNING) {
                "\nПроверьте состав: сумма ${(total.sum!! * 100).localized(3)} %."
            } else ""
        }
        job
    }
    return ZPanel(form.panel) { dewFieldsFromZ(parts.map { it.text }, modes.selectedIndex == 1, c6Plus.isSelected) }
}

private fun pressureTab(): JPanel {
    val form = CalculatorForm()
    val value = form.field("Давление", "1")
    val units = PressureUnit.entries
    val source = JComboBox(units.map { it.label }.toTypedArray()).apply { selectedIndex = PressureUnit.ATMOSPHERE.ordinal }
    val target = JComboBox(units.map { it.label }.toTypedArray()).apply { selectedIndex = PressureUnit.PASCAL.ordinal }
    form.row("Из единицы", source)
    form.row("В единицу", target)
    source.addActionListener { form.invalidateResult() }
    target.addActionListener { form.invalidateResult() }
    form.onCalculate {
        val input = requireNotNull(parsePressure(value.text)) { "Введите корректное давление." }
        val from = units[source.selectedIndex]
        val to = units[target.selectedIndex]
        val job: () -> String = { "${displayPressure(from.convert(input, to))} ${to.label}" }
        job
    }
    return form.panel
}

private fun dewTab(zComposition: () -> List<String>): JPanel {
    val form = CalculatorForm(resultRows = 5)
    val temperature = form.field("Измеренная точка росы, °C")
    val pressure = form.field("Давление измерения, МПа (изб.)")
    form.row("Пересчёт к", JLabel("3,92 МПа (абс.), мольные доли состава в %"))
    val copy = JButton("Взять состав из первой вкладки").also { form.row("Состав газа", it) }
    val parts = dewCompositionLabels.map { form.field(it) }
    copy.addActionListener {
        val fields = try { zComposition() } catch (e: IllegalArgumentException) {
            form.show(e.message ?: "Проверьте состав на вкладке «Расчёт Z».")
            return@addActionListener
        }
        if (parts.zip(fields).any { (field, value) -> field.text.isNotBlank() && field.text != value } &&
            JOptionPane.showConfirmDialog(copy, "Заменить текущий состав? Введённые здесь доли будут заменены.",
                "Заменить состав", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
            return@addActionListener
        }
        parts.zip(fields).forEach { (field, value) -> field.text = value }
        val invalid = runCatching { readDewComposition(fields) }.exceptionOrNull()
        form.show(if (invalid == null) "Состав перенесён в мольных процентах. Не представленные в Z поля оставлены пустыми."
        else "Состав перенесён. Проверьте его для расчёта точки росы: ${invalid.message ?: "состав вне диапазона."}")
    }
    form.onCalculate {
        val t = requireNotNull(finiteDecimal(temperature.text)) { "Введите измеренную точку росы." }
        val p = requireNotNull(finiteDecimal(pressure.text)) { "Введите избыточное давление измерения." }
        val fields = parts.map { it.text }
        val job: () -> String = {
            formatDewPointResult(readDewComposition(fields).convert(t, p))
        }
        job
    }
    return form.panel
}

private fun finiteDecimal(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

private fun Double.localized(scale: Int): String =
    BigDecimal.valueOf(this).setScale(scale, RoundingMode.HALF_UP).toPlainString().replace('.', ',')

// ГОСТ 34807-2021, Изменение № 1, § 9.3, таблица 7: расширенная
// неопределённость расчёта температуры точки росы по детальному методу, k=2.
// Границы сравниваются с НЕОКРУГЛЁННЫМ влагосодержанием.
internal fun expandedDewUncertainty(waterMgM3: Double): Double? = when {
    !waterMgM3.isFinite() || waterMgM3 < 1.5 || waterMgM3 > 5736.0 -> null
    waterMgM3 <= 500.0 -> 1.5
    waterMgM3 <= 1000.0 -> 1.0
    waterMgM3 <= 2000.0 -> 0.8
    waterMgM3 <= 5000.0 -> 0.5
    else -> 0.3
}

internal fun formatDewPointResult(result: DewPointResult): String {
    val uncertainty = expandedDewUncertainty(result.waterMgM3)
    val temperature = result.temperatureC.takeIf { it.isFinite() }?.localized(1) ?: "недоступно"
    val water = result.waterMgM3.takeIf { it.isFinite() }?.localized(2) ?: "недоступно"
    val value = if (uncertainty != null && result.temperatureC.isFinite()) "$temperature ± ${uncertainty.localized(1)} °C"
        else if (result.temperatureC.isFinite()) "$temperature °C" else temperature
    val detail = if (uncertainty != null && result.temperatureC.isFinite())
        "± — расширенная неопределённость расчёта по ГОСТ 34807-2021 (изм. 1), табл. 7; k=2, P≈0,95. Не включает неопределённость измерений."
    else "Расширенная неопределённость расчёта по табл. 7 недоступна: вне диапазона детального метода или некорректный результат."
    return "Точка росы при ${TARGET_DEW_POINT_ABSOLUTE_MPA.localized(2)} МПа (абс.): $value\n" +
        "Влагосодержание: $water мг/м³ (20 °C, 0,101325 МПа абс.)\n" + detail
}

private class CalculatorForm(resultRows: Int = 3) {
    val panel = JPanel(BorderLayout(8, 8)).apply {
        border = BorderFactory.createEmptyBorder(10, 10, 10, 10)
    }
    private val grid = JPanel(GridBagLayout())
    private val result = JTextArea(resultRows, 32).apply {
        isEditable = false
        lineWrap = true
        wrapStyleWord = true
    }
    private val button = JButton("Рассчитать")
    private var line = 0
    private var revision = 0

    init {
        panel.add(JScrollPane(JPanel(BorderLayout()).apply { add(grid, BorderLayout.NORTH) }), BorderLayout.CENTER)
        panel.add(JPanel(BorderLayout(6, 6)).apply {
            add(button, BorderLayout.NORTH)
            add(JScrollPane(result), BorderLayout.CENTER)
        }, BorderLayout.SOUTH)
    }

    fun row(label: String, input: JComponent) {
        val row = line++
        val caption = JLabel(label).apply { labelFor = input }
        grid.add(caption, GridBagConstraints().apply {
            gridx = 0; gridy = row; anchor = GridBagConstraints.LINE_START
            insets = Insets(4, 4, 4, 12)
        })
        grid.add(input, GridBagConstraints().apply {
            gridx = 1; gridy = row; weightx = 1.0; fill = GridBagConstraints.HORIZONTAL
            insets = Insets(4, 0, 4, 4)
        })
    }

    fun field(label: String, initial: String = "") = JTextField(initial, 16).also { field ->
        row(label, field)
        field.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(event: DocumentEvent) = invalidateResult()
            override fun removeUpdate(event: DocumentEvent) = invalidateResult()
            override fun changedUpdate(event: DocumentEvent) = invalidateResult()
        })
    }

    fun show(message: String) { result.text = message }
    fun invalidateResult() { revision++; show("") }

    fun onCalculate(snapshot: () -> (() -> String)) {
        button.addActionListener {
            invalidateResult()
            val atStart = revision
            val job = try { snapshot() } catch (e: IllegalArgumentException) {
                show(e.message ?: "Проверьте исходные данные.")
                return@addActionListener
            }
            button.isEnabled = false
            object : SwingWorker<String, Void>() {
                override fun doInBackground(): String = job()
                override fun done() {
                    try {
                        if (atStart == revision) show(get())
                    } catch (e: Exception) {
                        if (atStart == revision) show(e.cause?.message ?: e.message ?: "Не удалось выполнить расчёт.")
                    } finally {
                        button.isEnabled = true
                    }
                }
            }.execute()
        }
    }
}
