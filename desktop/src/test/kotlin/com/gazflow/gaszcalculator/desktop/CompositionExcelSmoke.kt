package com.gazflow.gaszcalculator.desktop

import com.gazflow.gaszcalculator.COMPONENTS
import com.gazflow.gaszcalculator.DewGas
import com.gazflow.gaszcalculator.dewDryGases
import com.gazflow.gaszcalculator.readDewComposition
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

fun main(args: Array<String>) {
    val percent = List(COMPONENTS.size) { when (it) { 0 -> "98,5"; 1 -> "1.5"; else -> "0" } }
    val fraction = List(COMPONENTS.size) { when (it) { 0 -> "0.985"; 1 -> "0,015"; else -> "" } }
    check(excelCompositionRows(percent, true).map { it.fraction.stripTrailingZeros() } ==
        excelCompositionRows(fraction, false).map { it.fraction.stripTrailingZeros() })
    val dewFractions = dewFieldsFromZ(fraction, false, false)
    check(dewFractions == dewFieldsFromZ(percent, true, false))
    check(dewFractions[dewDryGases.indexOf(DewGas.METHANE)] == "98,5")
    check(dewFractions[dewDryGases.indexOf(DewGas.HEPTANE)].isEmpty())
    check(dewFractions[dewDryGases.indexOf(DewGas.OCTANE)].isEmpty())
    check(readDewComposition(dewFractions).convert(-30.0, 3.0).temperatureC.isFinite())
    val heavyInput = percent.toMutableList().apply { set(0, "98,3"); set(7, "0,1"); set(10, "0,04"); set(11, "0,06") }
    val grouped = dewFieldsFromZ(heavyInput, true, true)
    check(grouped[dewDryGases.indexOf(DewGas.HEXANE)].isEmpty())
    check(grouped[dewDryGases.size] == "0,1" && grouped.last() == "0,1")
    val ungrouped = dewFieldsFromZ(heavyInput, true, false)
    check(ungrouped[dewDryGases.indexOf(DewGas.HEXANE)] == "0,1" && ungrouped[dewDryGases.size].isEmpty())
    check(runCatching { dewFieldsFromZ(percent.toMutableList().apply { set(0, "NaN") }, true, false) }.isFailure)
    val exact = fraction.toMutableList().apply { set(0, "0.985123456789012345"); set(1, "0.014876543210987655") }
    val exactPercent = checkNotNull(convertDesktopComposition(exact, false)).map { it.stripTrailingZeros().toPlainString() }
    val convertedBack = checkNotNull(convertDesktopComposition(exactPercent, true))
    check(convertedBack[0].toPlainString() == exact[0])
    check(convertDesktopComposition(listOf("NaN"), true) == null)
    val rows = excelCompositionRows(exact, false)
    check(rows.first().fraction.toPlainString() == exact[0])
    check(excelCompositionRows(fraction, false, true).first { it.label == "C6+" }.fraction.signum() == 0)
    val notNormalised = fraction.toMutableList().apply { set(0, "0.98") }
    check(excelCompositionRows(notNormalised, false).first().fraction.toPlainString() == "0.98")
    for (invalid in listOf("-0.1", "NaN", "Infinity", ".", "1.0001", "1e-1000000000", "", "0.8")) {
        val invalidInput = fraction.toMutableList().apply { set(0, invalid) }
        check(runCatching { excelCompositionRows(invalidInput, false) }.isFailure) { "Accepted invalid $invalid" }
    }
    val dir = Files.createTempDirectory("gasz-xlsx-test-")
    val path = dir.resolve("composition.xlsx")
    try {
        saveCompositionXlsx(path, excelCompositionRows(percent, true), false)
        val original = Files.readAllBytes(path)
        check(runCatching { saveCompositionXlsx(path, rows, false) }.isFailure)
        check(Files.readAllBytes(path).contentEquals(original))
        saveCompositionXlsx(path, rows, true)
        ZipFile(path.toFile()).use { zip ->
            val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
            val doc = zip.getInputStream(zip.getEntry("xl/worksheets/sheet1.xml")).use { factory.newDocumentBuilder().parse(it) }
            val numeric = (0 until doc.getElementsByTagNameNS(ns, "c").length).map { doc.getElementsByTagNameNS(ns, "c").item(it) }
                .filter { it.attributes.getNamedItem("t")?.nodeValue == "n" }
            check(numeric.size == COMPONENTS.size)
            check(numeric.first().attributes.getNamedItem("r").nodeValue == "B2")
            check(numeric.first().textContent == exact[0]); check(numeric.last().textContent == "0")
        }
        if (args.isNotEmpty()) saveCompositionXlsx(Path.of(args.single()), excelCompositionRows(percent, true), false)
        println("XLSX_SMOKE_OK numeric=12 exactDecimal=true noOverwrite=true")
    } finally {
        Files.deleteIfExists(path)
        Files.deleteIfExists(dir)
    }
}
