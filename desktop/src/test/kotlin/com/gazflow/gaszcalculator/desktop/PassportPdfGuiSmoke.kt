package com.gazflow.gaszcalculator.desktop

import java.awt.Component
import java.awt.Container
import java.awt.Dialog
import java.awt.Window
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import javax.swing.*

fun main(args: Array<String>) {
    val pdf = File(args.single()).absoluteFile
    require(pdf.isFile)
    try {
        Class.forName("com.gazflow.gaszcalculator.desktop.DesktopKt")
            .getMethod("main", Array<String>::class.java).invoke(null, emptyArray<String>() as Any)
        val frame = ui { JFrame.getFrames().first { it.isShowing } }
        val import = ui { components<JButton>(frame).first { it.text == "Загрузить паспорт газа" } }
        val work = ui { components<JTabbedPane>(frame).single().selectedComponent }
        val original = ui { components<JTextField>(work)[2].text }
        fun pick() {
            SwingUtilities.invokeLater(import::doClick)
            val chooser = awaitValue {
                Window.getWindows().filter { it.isShowing }.flatMap { components<JFileChooser>(it) }.firstOrNull()
            }
            SwingUtilities.invokeLater {
                chooser.selectedFiles = arrayOf(pdf)
                chooser.approveSelection()
            }
        }
        pick()
        val cancelled = awaitValue { findDialog("Страницы PDF") }
        ui {
            check(components<JRadioButton>(cancelled).first { it.text.startsWith("Все страницы") }.isSelected)
            cancelled.dispose()
        }
        awaitValue { import.isEnabled.takeIf { it } }
        check(ui { components<JTextField>(work)[2].text } == original)
        pick()
        val pages = awaitValue { findDialog("Страницы PDF") }
        SwingUtilities.invokeLater { accept(pages) }
        val conflicting = awaitValue { findDialog("Проверьте состав паспорта") }
        ui {
            check(components<JTextField>(conflicting)[0].text.isBlank())
            check(components<JTextField>(conflicting)[1].text.isBlank())
            check(components<JLabel>(conflicting).any { it.text.contains("разные паспорта") })
            conflicting.dispose()
        }
        awaitValue { import.isEnabled.takeIf { it } }
        check(ui { components<JTextField>(work)[2].text } == original)
        pick()
        val pageChoice = awaitValue { findDialog("Страницы PDF") }
        ui {
            components<JRadioButton>(pageChoice).first { it.text.startsWith("Только одна") }.doClick()
            components<JSpinner>(pageChoice).single().value = 2
        }
        SwingUtilities.invokeLater { accept(pageChoice) }
        val review = awaitValue { findDialog("Проверьте состав паспорта") }
        ui {
            val fields = components<JTextField>(review)
            check(fields[0].text.replace(',', '.').toBigDecimal().compareTo("95.50".toBigDecimal()) == 0)
            check(fields[1].text.replace(',', '.').toBigDecimal().compareTo("4.50".toBigDecimal()) == 0)
            check(components<JTextField>(work)[2].text == original)
            fields.filter { it.text.isBlank() }.forEach { it.text = "0" }
            components<JCheckBox>(review).first { it.text.startsWith("Я сверил") }.doClick()
        }
        SwingUtilities.invokeLater { accept(review) }
        awaitValue { import.isEnabled.takeIf { it } }
        check(ui { components<JTextField>(work)[2].text }.toBigDecimal().compareTo("0.955".toBigDecimal()) == 0)
        check(ui { components<JTextField>(work)[3].text }.toBigDecimal().compareTo("0.045".toBigDecimal()) == 0)
        println("Swing PDF picker: cancel preserved composition; all pages conflict remained blank; page 2 alone recognized, confirmed and applied")
        ui { frame.dispose() }
        kotlin.system.exitProcess(0)
    } catch (failure: Throwable) {
        failure.printStackTrace()
        kotlin.system.exitProcess(1)
    }
}

private fun accept(dialog: Dialog) {
    components<JOptionPane>(dialog).single().value = JOptionPane.OK_OPTION
}

private fun findDialog(name: String): Dialog? =
    Window.getWindows().filterIsInstance<Dialog>().firstOrNull { it.isShowing && it.title == name }

private inline fun <reified T : Component> components(root: Component): List<T> =
    walk(root).filterIsInstance<T>().toList()

private fun walk(root: Component): Sequence<Component> = sequence {
    yield(root)
    if (root is Container) for (child in root.components) yieldAll(walk(child))
}

private fun <T> ui(work: () -> T): T {
    val task = FutureTask(Callable(work))
    SwingUtilities.invokeAndWait(task)
    return task.get()
}

private fun <T : Any> awaitValue(test: () -> T?): T {
    repeat(220) {
        ui(test)?.let { return it }
        Thread.sleep(100)
    }
    error("Expected GUI state not reached.")
}
