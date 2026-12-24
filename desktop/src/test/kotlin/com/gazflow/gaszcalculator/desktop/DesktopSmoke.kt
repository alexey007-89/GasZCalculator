package com.gazflow.gaszcalculator.desktop

import com.gazflow.gaszcalculator.DewPointResult
import java.awt.Component
import java.awt.Container
import javax.swing.*

private fun Container.descendants(): List<Component> = components.flatMap {
    if (it is Container) listOf(it) + it.descendants() else listOf(it)
}

fun main() {
    val uncertaintyCases = listOf(
        Double.NEGATIVE_INFINITY to null, Double.NaN to null, Double.POSITIVE_INFINITY to null,
        Math.nextDown(1.5) to null, 1.5 to 1.5,
        Math.nextDown(500.0) to 1.5, 500.0 to 1.5, Math.nextUp(500.0) to 1.0,
        Math.nextDown(1000.0) to 1.0, 1000.0 to 1.0, Math.nextUp(1000.0) to 0.8,
        Math.nextDown(2000.0) to 0.8, 2000.0 to 0.8, Math.nextUp(2000.0) to 0.5,
        Math.nextDown(5000.0) to 0.5, 5000.0 to 0.5, Math.nextUp(5000.0) to 0.3,
        5736.0 to 0.3, Math.nextUp(5736.0) to null)
    uncertaintyCases.forEach { (water, expected) ->
        check(expandedDewUncertainty(water) == expected) { "Unexpected uncertainty for $water" }
    }
    val justAbove = formatDewPointResult(DewPointResult(2.0, Math.nextUp(500.0)))
    check("2,0 ± 1,0 °C" in justAbove && "500,00 мг/м³" in justAbove)
    for (water in listOf(Math.nextDown(1.5), Math.nextUp(5736.0), Double.NaN)) {
        val unavailable = formatDewPointResult(DewPointResult(-20.2, water))
        check("−20,2".replace('−', '-') in unavailable && "±" !in unavailable && "недоступна" in unavailable)
    }
    println("DEW_UNCERTAINTY_BOUNDARIES_OK cases=${uncertaintyCases.size}")
    lateinit var tabs: JTabbedPane
    SwingUtilities.invokeAndWait { tabs = createTabs() }
    check((0 until tabs.tabCount).map(tabs::getTitleAt) == listOf("Расчёт Z", "Давление", "Точка росы"))

    fun checkTab(index: Int, expected: List<String>, inputs: (List<JTextField>) -> Unit = {}) {
        lateinit var output: JTextArea
        lateinit var button: JButton
        SwingUtilities.invokeAndWait {
            tabs.selectedIndex = index
            val components = (tabs.getComponentAt(index) as Container).descendants()
            inputs(components.filterIsInstance<JTextField>())
            output = components.filterIsInstance<JTextArea>().single()
            button = components.filterIsInstance<JButton>().single { it.text == "Рассчитать" }
            button.doClick(0)
        }
        var result = ""
        val start = System.nanoTime()
        while (System.nanoTime() - start < 10_000_000_000L) {
            var done = false
            SwingUtilities.invokeAndWait {
                done = button.isEnabled
                if (done) result = output.text
            }
            if (done) break
            Thread.sleep(25)
        }
        check(expected.all(result::contains)) { "${tabs.getTitleAt(index)}: ${result.ifEmpty { "no result" }}" }
        println("${tabs.getTitleAt(index)}: ${result.replace('\n', ';')}")
    }

    checkTab(0, listOf("Z = 0,9117")) { fields ->
        fields[0].text = "293,15"
        fields[1].text = "5"
        fields.drop(2).forEachIndexed { index, field -> field.text = if (index == 0) "1" else "0" }
    }
    checkTab(1, listOf("101325 Па"))
    val mixtures = listOf(
        listOf("97,8429", "0,7", "0,26", "0,049", "0,058", "0,0006", "0,0126", "0,01", "0,0064", "0,002", "0,0005", "0,05", "1,008") to "29,10",
        listOf("94,1347", "2,34", "0,472", "0,053", "0,081", "0", "0,0182", "0,0162", "0,0219", "0", "0", "0,223", "2,64") to "29,06",
        listOf("90,227", "3,9064", "1,45", "0,311", "0,526", "0", "0,0192", "0,0159", "0,0145", "0", "0", "1,46", "2,07") to "28,37")
    for ((percentages, water) in mixtures) {
        checkTab(2, listOf("3,92 МПа (абс.): -20,2 ± 1,5 °C", water, "табл. 7", "k=2", "P≈0,95", "Не включает неопределённость измерений")) { fields ->
            fields[0].text = "-17,5"
            fields[1].text = "5,398675"
            check(fields.size == 17)
            fields.drop(2).zip(percentages + listOf("0", "0")).forEach { (field, input) -> field.text = input }
        }
    }
}
