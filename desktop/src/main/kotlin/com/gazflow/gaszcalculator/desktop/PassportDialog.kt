package com.gazflow.gaszcalculator.desktop

import com.gazflow.gaszcalculator.*
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.GridLayout
import java.awt.Dialog
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.nio.file.Path
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.*
import javax.swing.filechooser.FileNameExtensionFilter

private const val IMPORT_TEXT = "Загрузить паспорт газа"

internal fun choosePassport(button: JButton, onConfirm: (PassportComposition) -> Unit) {
    val picker = JFileChooser().apply {
        dialogTitle = "Паспорт газа: до пяти фото или один PDF"
        isMultiSelectionEnabled = true
        fileFilter = FileNameExtensionFilter("Паспорт (JPEG, PNG, PDF)", "jpg", "jpeg", "png", "pdf")
        isAcceptAllFileFilterUsed = false
    }
    if (picker.showOpenDialog(button) != JFileChooser.APPROVE_OPTION) return
    val paths = picker.selectedFiles.map { it.toPath() }
    val pdfs = paths.filter { it.fileName.toString().endsWith(".pdf", ignoreCase = true) }
    val review: (PassportComposition) -> Unit = { reviewPassport(button, it)?.let(onConfirm) }
    if (pdfs.isNotEmpty()) {
        if (paths.size != 1) {
            JOptionPane.showMessageDialog(button, "Выберите один PDF без других файлов.",
                "Импорт паспорта", JOptionPane.WARNING_MESSAGE)
            return
        }
        val path = pdfs.single()
        passportWorker(button, "Проверяем PDF…", { DesktopPdfPassport.pageCount(path) }) { count ->
            val choice = choosePassportPdfPage(button, count)
            if (choice != null) {
                scanPdf(button, path, count, choice.singlePage) { report ->
                    reviewPassport(button, report.composition, report)?.let(onConfirm)
                }
            }
        }
        return
    }
    if (paths.size !in 1..5 || paths.any {
            it.fileName.toString().substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) !in setOf("jpg", "jpeg", "png")
        }) {
        JOptionPane.showMessageDialog(button, "Выберите до пяти фото JPEG или PNG страниц одного паспорта.",
            "Импорт паспорта", JOptionPane.WARNING_MESSAGE)
        return
    }
    passportWorker(button, "Распознаём фото…", { DesktopPassportReader.read(paths) }, review)
}

private data class PdfPageChoice(val singlePage: Int?)

private fun choosePassportPdfPage(parent: Component, count: Int): PdfPageChoice? {
    if (count == 1) return PdfPageChoice(null)
    val all = JRadioButton("Все страницы PDF ($count)", true)
    val one = JRadioButton("Только одна страница:")
    ButtonGroup().apply { add(all); add(one) }
    val pages = JSpinner(SpinnerNumberModel(1, 1, count, 1)).apply {
        accessibleContext.accessibleName = "Номер страницы PDF"
        (editor as JSpinner.DefaultEditor).textField.isEditable = false
        isEnabled = false
    }
    all.addActionListener { pages.isEnabled = false }
    one.addActionListener { pages.isEnabled = true }
    val panel = JPanel(GridLayout(0, 1, 8, 8)).apply {
        add(JLabel("Все страницы должны относиться к одному паспорту газа."))
        add(all)
        add(JPanel(BorderLayout(8, 8)).apply { add(one, BorderLayout.WEST); add(pages, BorderLayout.CENTER) })
    }
    return if (JOptionPane.showConfirmDialog(parent, panel, "Страницы PDF",
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
        PdfPageChoice(if (one.isSelected) pages.value as Int else null)
    } else null
}

private fun scanPdf(button: JButton, path: Path, count: Int, page: Int?, onResult: (PdfPassportReport) -> Unit) {
    val cancelled = AtomicBoolean(false)
    val loading = "Распознаём PDF…"
    button.text = loading
    button.isEnabled = false
    val dialog = JDialog(SwingUtilities.getWindowAncestor(button), "Распознавание PDF", Dialog.ModalityType.APPLICATION_MODAL)
    val progress = JProgressBar(0, count).apply { isStringPainted = true; string = "Подготовка…" }
    val cancelButton = JButton("Отменить")
    fun cancel() {
        cancelled.set(true)
        cancelButton.isEnabled = false
        progress.string = "Отмена после текущей страницы…"
    }
    cancelButton.addActionListener { cancel() }
    dialog.defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
    dialog.addWindowListener(object : WindowAdapter() { override fun windowClosing(e: WindowEvent) { cancel() } })
    dialog.contentPane = JPanel(BorderLayout(10, 10)).apply {
        border = BorderFactory.createEmptyBorder(15, 15, 15, 15)
        add(progress, BorderLayout.CENTER)
        add(cancelButton, BorderLayout.SOUTH)
        preferredSize = Dimension(410, 110)
    }
    val worker = object : SwingWorker<PdfPassportReport, Pair<Int, Int>>() {
        override fun doInBackground(): PdfPassportReport {
            // Do not call SwingWorker.cancel: native OCR may still be using its current image.
            // Keep the dialog until the worker has released those resources.
            return DesktopPassportReader.readPdfReport(path, page) { number, total ->
                if (cancelled.get()) throw CancellationException()
                publish(number to total)
            }.also { if (cancelled.get()) throw CancellationException() }
        }
        override fun process(chunks: MutableList<Pair<Int, Int>>) {
            if (cancelled.get()) return
            val (number, total) = chunks.last()
            progress.maximum = total
            progress.value = number
            progress.string = "Страница $number из $total"
        }
        override fun done() {
            dialog.dispose()
            try {
                if (!cancelled.get()) onResult(get())
            } catch (error: Exception) {
                if (!cancelled.get()) {
                    val cause = error.cause ?: error
                    val message = if (cause is LinkageError) "Пакет распознавания предназначен для РЕД ОС 8 x86_64."
                        else cause.message ?: "Не удалось прочитать PDF."
                    JOptionPane.showMessageDialog(button, message, "Импорт паспорта", JOptionPane.ERROR_MESSAGE)
                }
            } finally {
                button.text = IMPORT_TEXT
                button.isEnabled = true
            }
        }
    }
    dialog.pack()
    dialog.setLocationRelativeTo(button)
    worker.execute()
    dialog.isVisible = true
}

private fun <T> passportWorker(button: JButton, loading: String, work: () -> T, done: (T) -> Unit) {
    button.isEnabled = false
    button.text = loading
    object : SwingWorker<T, Void>() {
        override fun doInBackground(): T = work()
        override fun done() {
            try {
                done(get())
            } catch (error: Exception) {
                val cause = error.cause ?: error
                val message = if (cause is LinkageError) {
                    "Пакет распознавания предназначен для РЕД ОС 8 x86_64."
                } else cause.message ?: "Не удалось прочитать паспорт газа."
                JOptionPane.showMessageDialog(button, message, "Импорт паспорта", JOptionPane.ERROR_MESSAGE)
            } finally {
                // Проверка PDF может запустить следующее чтение. Не включаем кнопку поверх него.
                if (button.text == loading) {
                    button.text = IMPORT_TEXT
                    button.isEnabled = true
                }
            }
        }
    }.execute()
}

private fun reviewPassport(parent: Component, composition: PassportComposition, report: PdfPassportReport? = null): PassportComposition? {
    val original = PassportDraft.from(composition)
    val keys = COMPONENTS.map { it.key }
    val fields = COMPONENTS.associate { it.key to JTextField(original.inputFor(it.key), 12) }
    val c6 = JCheckBox("В паспорте указана группа C6+ вместо гексана", original.usesC6Plus)
    val confirmed = JCheckBox("Я сверил все доли с оригиналом и подтверждаю мольные проценты")
    val grid = JPanel(GridLayout(0, 2, 8, 4))
    COMPONENTS.forEach { component ->
        val key = component.key
        val note = when {
            key in composition.conflicts -> " (неоднозначно)"
            composition.shares[key]?.belowLimit == true -> " («менее»)"
            key !in composition.shares -> " (пропуск)"
            else -> ""
        }
        val sourcePages = report?.pagesByComponent?.get(key).orEmpty()
        val suffix = if (sourcePages.isEmpty()) "" else " (стр. ${sourcePages.take(6).joinToString(", ")}${if (sourcePages.size > 6) "…" else ""})"
        grid.add(JLabel(component.label + note + suffix).apply {
            labelFor = fields.getValue(key)
            if (sourcePages.isNotEmpty()) toolTipText = "Страницы: ${sourcePages.joinToString(", ")}"
        })
        grid.add(fields.getValue(key))
    }
    val multiPage = report != null && report.scannedPages.size > 1
    val samePassport = JCheckBox("Я проверил: все выбранные страницы одного паспорта газа")
    val footer = JPanel(GridLayout(0, 1)).apply { add(c6); if (multiPage) add(samePassport); add(confirmed) }
    val panel = JPanel(BorderLayout(8, 8)).apply {
        val hints = JPanel(GridLayout(0, 1)).apply {
            add(JLabel(if (report == null) "Сверьте с фото. Пустое поле не считается нулём."
                else "Сверьте с PDF. Совпадения не суммируются; пустое поле не считается нулём."))
            report?.let {
                add(JLabel("Страниц проверено: ${it.scannedPages.size}; без строк состава: ${it.emptyPages.size}."))
                if (it.suspectedDifferentPassports) add(JLabel("<html><b>Возможно, в PDF разные паспорта!</b> Отмените и выберите одну страницу,<br>либо убедитесь, что все строки относятся к одному паспорту.</html>"))
                if ("c6h14" in it.composition.conflicts) add(JLabel("Конфликт Гексан/C6+: проверьте вид компонента по оригиналу."))
            }
        }
        add(hints, BorderLayout.NORTH)
        add(JScrollPane(grid).apply { preferredSize = Dimension(if (report != null) 650 else 500, 300) }, BorderLayout.CENTER)
        add(footer, BorderLayout.SOUTH)
    }
    val confirmationListener = object : javax.swing.event.DocumentListener {
        override fun insertUpdate(e: javax.swing.event.DocumentEvent) { confirmed.isSelected = false }
        override fun removeUpdate(e: javax.swing.event.DocumentEvent) { confirmed.isSelected = false }
        override fun changedUpdate(e: javax.swing.event.DocumentEvent) { confirmed.isSelected = false }
    }
    fields.values.forEach { it.document.addDocumentListener(confirmationListener) }
    c6.addActionListener { confirmed.isSelected = false }
    while (JOptionPane.showConfirmDialog(parent, panel, "Проверьте состав паспорта",
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
        var draft = original.copy(usesC6Plus = c6.isSelected)
        for ((key, field) in fields) {
            if (field.text != original.inputFor(key)) draft = draft.withEdit(key, field.text)
        }
        val missing = draft.unfilledKeys(keys)
        val shares = draft.resolvedShares(keys)
        val problem = when {
            fields.values.any { it.text.length > PassportDraft.MAX_INPUT_LENGTH } -> "Одно из полей слишком длинное."
            missing.isNotEmpty() -> "Проверьте незаполненные или неверные поля: ${missing.size}."
            !GasPassport.isAcceptableTotal(GasPassport.totalPercent(shares.values)) -> "Сумма должна быть от 99 до 101 %."
            multiPage && !samePassport.isSelected -> "Подтвердите, что выбранные страницы относятся к одному паспорту газа."
            !confirmed.isSelected -> "Подтвердите, что сверили все строки с оригиналом."
            else -> null
        }
        if (problem == null) return PassportComposition(shares, draft.usesC6Plus)
        JOptionPane.showMessageDialog(parent, problem, "Состав не изменён", JOptionPane.WARNING_MESSAGE)
    }
    return null
}
