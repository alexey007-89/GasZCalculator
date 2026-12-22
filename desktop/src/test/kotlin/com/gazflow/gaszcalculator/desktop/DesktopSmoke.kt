package com.gazflow.gaszcalculator.desktop

import java.awt.Component
import java.awt.Container
import javax.swing.*

private fun Container.descendants(): List<Component> = components.flatMap {
    if (it is Container) listOf(it) + it.descendants() else listOf(it)
}

fun main() {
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
    checkTab(2, listOf("−20,2".replace('−', '-'), "29,10")) { fields ->
        fields[0].text = "-17,5"
        fields[1].text = "5,398675"
        val percentages = listOf("97,8429", "0,7", "0,26", "0,049", "0,058", "0,0006",
            "0,0126", "0,01", "0,0064", "0,002", "0,0005", "0,05", "1,008")
        check(fields.size == 17)
        fields.drop(2).zip(percentages).forEach { (field, input) -> field.text = input }
    }
}
