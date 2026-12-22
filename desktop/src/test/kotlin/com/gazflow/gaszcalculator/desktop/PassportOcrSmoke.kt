package com.gazflow.gaszcalculator.desktop

import java.awt.Color
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

fun main(args: Array<String>) {
    check(GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.isNotEmpty())
    val path = if (args.isEmpty()) Files.createTempFile("gasz-synthetic-passport-", ".png") else Path.of(args.single())
    val sample = BufferedImage(1200, 620, BufferedImage.TYPE_INT_RGB)
    sample.createGraphics().let { g ->
        try {
            g.color = Color.WHITE
            g.fillRect(0, 0, sample.width, sample.height)
            g.color = Color.BLACK
            g.font = Font("SansSerif", Font.PLAIN, 42)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.drawString("метан", 170, 195)
            g.drawString("98.50", 995, 195)
            g.drawString("этан", 170, 372)
            g.drawString("1.50", 995, 372)
        } finally { g.dispose() }
    }
    try {
        check(ImageIO.write(sample, "png", path.toFile()))
        val fields = DesktopPassportReader.read(listOf(path))
        check(fields.conflicts.isEmpty()) { fields.toString() }
        check(fields.shares.getValue("ch4").percent.compareTo("98.50".toBigDecimal()) == 0) { fields.toString() }
        check(fields.shares.getValue("c2h6").percent.compareTo("1.50".toBigDecimal()) == 0) { fields.toString() }
        println("Local Russian OCR: synthetic PNG, methane 98.50, ethane 1.50")
    } finally {
        if (args.isEmpty()) Files.deleteIfExists(path)
    }
}
