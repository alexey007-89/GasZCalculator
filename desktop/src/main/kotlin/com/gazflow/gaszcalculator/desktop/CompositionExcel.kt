package com.gazflow.gaszcalculator.desktop

import com.gazflow.gaszcalculator.COMPONENTS
import com.gazflow.gaszcalculator.convertZComposition
import java.awt.Component
import java.io.OutputStream
import java.math.BigDecimal
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.swing.JFileChooser
import javax.swing.JOptionPane
import javax.swing.filechooser.FileNameExtensionFilter

// Exact conversion for the desktop unit selector: no binary Double roundtrip in the working text.
internal fun convertDesktopComposition(fields: List<String>, fromPercent: Boolean): List<BigDecimal>? {
    if (convertZComposition(fields, fromPercent).values == null) return null
    val result = ArrayList<BigDecimal>(fields.size)
    for (field in fields) {
        val raw = field.trim().replace(',', '.')
        if (raw.length > 512) return null
        val value = if (raw.isEmpty()) BigDecimal.ZERO else raw.toBigDecimalOrNull() ?: return null
        if (value.signum() != 0 && value.scale() !in -512..512) return null
        result += if (value.signum() == 0) BigDecimal.ZERO else if (fromPercent) value.movePointLeft(2) else value.movePointRight(2)
    }
    return result
}

internal data class ExcelCompositionRow(val label: String, val fraction: BigDecimal)

internal fun excelCompositionRows(fields: List<String>, percent: Boolean, usesC6Plus: Boolean = false): List<ExcelCompositionRow> {
    require(fields.size == COMPONENTS.size) { "Неверное количество компонентов." }
    val rows = COMPONENTS.zip(fields).map { (component, input) ->
        val raw = input.trim().replace(',', '.')
        require(raw.length <= 512) { "Слишком длинное значение: ${component.label}." }
        val value = if (raw.isEmpty()) BigDecimal.ZERO else raw.toBigDecimalOrNull()
        require(value != null && value.signum() >= 0 && value <= (if (percent) BigDecimal("100") else BigDecimal.ONE)) {
            "Проверьте значение: ${component.label}."
        }
        // Bound exponents before shifting or calling toPlainString; Excel cannot retain smaller nonzero values.
        require(value.signum() == 0 || (value.scale() in -512..512)) { "Слишком малая доля: ${component.label}." }
        val fraction = if (value.signum() == 0) BigDecimal.ZERO else if (percent) value.movePointLeft(2) else value
        require(fraction.signum() == 0 || fraction >= BigDecimal("2.2250738585072014E-308")) {
            "Доля слишком мала для числовой ячейки Excel: ${component.label}."
        }
        ExcelCompositionRow(if (component.key == "c6h14" && usesC6Plus) "C6+" else component.label, fraction)
    }
    val sum = rows.fold(BigDecimal.ZERO) { total, row -> total + row.fraction }
    require(sum >= BigDecimal("0.99") && sum <= BigDecimal("1.01")) { "Сумма состава должна быть от 0,99 до 1,01 (99–101 %)." }
    return rows
}

private fun xmlText(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

/** A minimal standalone OOXML workbook: first row headers, then the current unnormalised fractions as numeric cells. */
internal fun writeCompositionXlsx(output: OutputStream, rows: List<ExcelCompositionRow>) {
    fun inlineCell(ref: String, text: String) = "<c r=\"$ref\" t=\"inlineStr\"><is><t>${xmlText(text)}</t></is></c>"
    val sheet = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><cols><col min=\"1\" max=\"1\" width=\"30\" customWidth=\"1\"/><col min=\"2\" max=\"2\" width=\"25\" customWidth=\"1\"/></cols><sheetData>")
        append("<row r=\"1\">${inlineCell("A1", "Компонент")}${inlineCell("B1", "Молярная доля (0–1)")}</row>")
        rows.forEachIndexed { index, row ->
            val r = index + 2
            append("<row r=\"$r\">${inlineCell("A$r", row.label)}<c r=\"B$r\" t=\"n\"><v>${row.fraction.stripTrailingZeros().toPlainString()}</v></c></row>")
        }
        append("</sheetData></worksheet>")
    }
    ZipOutputStream(output).use { zip ->
        fun part(name: String, xml: String) {
            zip.putNextEntry(ZipEntry(name)); zip.write(xml.toByteArray(Charsets.UTF_8)); zip.closeEntry()
        }
        part("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
        part("_rels/.rels", """<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
        part("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Состав газа" sheetId="1" r:id="rId1"/></sheets></workbook>""")
        part("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
        part("xl/worksheets/sheet1.xml", sheet)
    }
}

/** Write the complete archive to a sibling temporary file first; never silently replace an existing destination. */
internal fun saveCompositionXlsx(target: Path, rows: List<ExcelCompositionRow>, overwrite: Boolean) {
    val destination = target.toAbsolutePath().normalize()
    require(!Files.exists(destination, NOFOLLOW_LINKS) || Files.isRegularFile(destination, NOFOLLOW_LINKS)) {
        "Выберите обычный файл, не каталог и не ссылку."
    }
    val temp = Files.createTempFile(destination.parent, ".gasz-composition-", ".xlsx")
    try {
        Files.newOutputStream(temp).use { writeCompositionXlsx(it, rows) }
        if (overwrite) {
            try { Files.move(temp, destination, ATOMIC_MOVE, REPLACE_EXISTING) }
            catch (_: AtomicMoveNotSupportedException) { Files.move(temp, destination, REPLACE_EXISTING) }
        } else {
            // ATOMIC_MOVE may overwrite even without REPLACE_EXISTING; avoid it when the user has not agreed.
            Files.move(temp, destination)
        }
    } finally { Files.deleteIfExists(temp) }
}

internal fun chooseCompositionExport(parent: Component, fields: List<String>, percent: Boolean, usesC6Plus: Boolean = false) {
    val rows = try { excelCompositionRows(fields, percent, usesC6Plus) }
    catch (error: IllegalArgumentException) {
        JOptionPane.showMessageDialog(parent, error.message, "Экспорт состава", JOptionPane.WARNING_MESSAGE); return
    }
    if (rows.any { it.fraction.stripTrailingZeros().precision() > 15 } && JOptionPane.showConfirmDialog(parent,
        "Excel хранит около 15 значащих цифр. Продолжить экспорт?", "Точность Excel",
        JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return
    val picker = JFileChooser().apply {
        dialogTitle = "Экспорт состава в Excel"
        fileFilter = FileNameExtensionFilter("Книга Excel (*.xlsx)", "xlsx")
        isAcceptAllFileFilterUsed = false
        selectedFile = java.io.File("Состав газа.xlsx")
    }
    if (picker.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return
    val selected = picker.selectedFile.toPath()
    val destination = if (selected.fileName.toString().endsWith(".xlsx", ignoreCase = true)) selected
        else selected.resolveSibling(selected.fileName.toString() + ".xlsx")
    val exists = Files.exists(destination, NOFOLLOW_LINKS)
    if (exists && JOptionPane.showConfirmDialog(parent, "Заменить существующий файл?\n$destination",
        "Экспорт состава", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return
    try {
        saveCompositionXlsx(destination, rows, exists)
        JOptionPane.showMessageDialog(parent, "Состав сохранён:\n$destination", "Экспорт состава", JOptionPane.INFORMATION_MESSAGE)
    } catch (error: Exception) {
        JOptionPane.showMessageDialog(parent, error.message ?: "Не удалось сохранить файл.", "Экспорт состава", JOptionPane.ERROR_MESSAGE)
    }
}
