package com.gazflow.gaszcalculator

private fun label(text: String, y: Float) = PassportWord(text, .2f, y, .04f)
private fun value(text: String, y: Float) = PassportWord(text, .9f, y, .04f)
private fun parse(vararg pages: List<PassportWord>) = GasPassport.parse(pages.toList(), emptyMap())

fun main() {
    val methane = listOf(label("метан", .2f), value("50", .21f))
    val ethane = listOf(label("этан", .22f), value("50", .21f))
    val shared = parse(listOf(methane[0], ethane[0], methane[1]))
    check(shared.shares.isEmpty() && shared.conflicts == setOf("ch4", "c2h6"))
    check(parse(methane, ethane).shares.keys == setOf("ch4", "c2h6"))
    check(parse(methane, methane).shares.keys == setOf("ch4"))
    check(parse(methane + methane[0]).shares.keys == setOf("ch4"))
    val competing = parse(methane + value("45", .205f))
    check(competing.shares.isEmpty() && competing.conflicts == setOf("ch4"))
    check(GasPassport.mergePasses(competing, parse(methane)).shares.isEmpty())
    check(GasPassport.mergePasses(shared, parse(methane, ethane)).shares.isEmpty())

    val disagreement = listOf(label("метан", .2f), value("60", .2f))
    check(parse(methane, disagreement).conflicts == setOf("ch4"))
    val merged = GasPassport.mergePasses(parse(methane), parse(disagreement, ethane))
    check(merged.shares.keys == setOf("c2h6") && merged.conflicts == setOf("ch4"))
    check(GasPassport.mergePasses(parse(methane), parse(methane, ethane)).shares.keys == setOf("ch4", "c2h6"))

    val c6 = label("C6+", .4f)
    val hexane = listOf(label("гексан", .4f), value("0.5", .4f))
    check(!parse(methane + c6).usesC6Plus)
    val matchedC6 = parse(listOf(c6, value("0.5", .4f)))
    check(matchedC6.usesC6Plus && matchedC6.shares.containsKey("c6h14"))
    check(!parse(listOf(c6), hexane).usesC6Plus)
    check(parse(listOf(c6, value("0.5", .4f)), hexane).conflicts == setOf("c6h14"))
    check(GasPassport.mergePasses(matchedC6, parse(hexane)).let {
        !it.usesC6Plus && it.shares.isEmpty() && it.conflicts == setOf("c6h14")
    })

    val trace = parse(listOf(label("гелий", .4f), value("<0.01", .4f)))
    check(trace.shares.getValue("he").belowLimit && trace.shares.getValue("he").asFieldValue(true) == "0")
    check(parse(listOf(label("гелий", .4f), value("<0.05", .4f))).shares.isEmpty())
    check(runCatching { parse(listOf(label("неопентан", .4f), value("0.1", .4f))) }.exceptionOrNull() is PassportImportException)
    println("OCR safeguard fixtures passed")
}
