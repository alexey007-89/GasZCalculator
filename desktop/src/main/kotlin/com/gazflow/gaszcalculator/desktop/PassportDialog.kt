package com.gazflow.gaszcalculator.desktop

import com.gazflow.gaszcalculator.*
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.GridLayout
import javax.swing.*
import javax.swing.filechooser.FileNameExtensionFilter

internal fun choosePassport(button: JButton, onConfirm: (PassportComposition) -> Unit) {
    val picker = JFileChooser().apply {
        dialogTitle = "Фото одного паспорта газа (до пяти страниц)"
        isMultiSelectionEnabled = true
        fileFilter = FileNameExtensionFilter("Фото JPEG или PNG", "jpg", "jpeg", "png")
        isAcceptAllFileFilterUsed = false
    }
    if (picker.showOpenDialog(button) != JFileChooser.APPROVE_OPTION) return
    val paths = picker.selectedFiles.map { it.toPath() }
    if (paths.size !in 1..5) {
        JOptionPane.showMessageDialog(button, "Выберите до пяти фото страниц одного паспорта.")
        return
    }
    button.isEnabled = false
    button.text = "Распознаём фото…"
    object : SwingWorker<PassportComposition, Void>() {
        override fun doInBackground(): PassportComposition = DesktopPassportReader.read(paths)
        override fun done() {
            try {
                reviewPassport(button, get())?.let(onConfirm)
            } catch (error: Exception) {
                val cause = error.cause ?: error
                val message = if (cause is LinkageError) {
                    "Пакет распознавания предназначен для РЕД ОС 8 x86_64."
                } else cause.message ?: "Не удалось прочитать фото."
                JOptionPane.showMessageDialog(button, message, "Импорт паспорта", JOptionPane.ERROR_MESSAGE)
            } finally {
                button.text = "Загрузить фото паспорта"
                button.isEnabled = true
            }
        }
    }.execute()
}

private fun reviewPassport(parent: Component, composition: PassportComposition): PassportComposition? {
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
        grid.add(JLabel(component.label + note).apply { labelFor = fields.getValue(key) })
        grid.add(fields.getValue(key))
    }
    val footer = JPanel(GridLayout(0, 1)).apply { add(c6); add(confirmed) }
    val panel = JPanel(BorderLayout(8, 8)).apply {
        add(JLabel("Сверьте с фото. Пустое поле не считается нулём."), BorderLayout.NORTH)
        add(JScrollPane(grid).apply { preferredSize = Dimension(500, 300) }, BorderLayout.CENTER)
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
            !confirmed.isSelected -> "Подтвердите, что сверили все строки с оригиналом."
            else -> null
        }
        if (problem == null) return PassportComposition(shares, draft.usesC6Plus)
        JOptionPane.showMessageDialog(parent, problem, "Состав не изменён", JOptionPane.WARNING_MESSAGE)
    }
    return null
}
