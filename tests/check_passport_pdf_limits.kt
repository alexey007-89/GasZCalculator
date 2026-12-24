package com.gazflow.gaszcalculator

fun main() {
    for (n in listOf(-1L, 0L, PassportPdfLimits.MAX_BYTES + 1)) check(runCatching { PassportPdfLimits.validateBytes(n) }.isFailure)
    PassportPdfLimits.validateBytes(PassportPdfLimits.MAX_BYTES)
    for (n in listOf(0, 101)) check(runCatching { PassportPdfLimits.validatePageCount(n) }.isFailure)
    check(PassportPdfLimits.validatePageCount(100) == 100)
    check(PassportPdfLimits.pageIndex("2", 100) == 1)
    check(PassportPdfLimits.pageIndex("100", 100) == 99)
    for (s in listOf("", "0", "101", "-1", "abc", "1.5", "999999999999999")) check(PassportPdfLimits.pageIndex(s, 100) == null)
    for ((w, h) in listOf(595 to 842, 842 to 595, 1200 to 620, 3200 to 3200, Int.MAX_VALUE to Int.MAX_VALUE)) {
        val d = PassportPdfLimits.rasterSize(w, h)
        check(d.width in 64..PassportPdfLimits.MAX_EDGE && d.height in 64..PassportPdfLimits.MAX_EDGE)
        check(d.width.toLong() * d.height <= PassportPdfLimits.MAX_PIXELS)
    }
    check(runCatching { PassportPdfLimits.rasterSize(0, 10) }.isFailure)
    check(runCatching { PassportPdfLimits.rasterSize(1, Int.MAX_VALUE) }.isFailure)
    println("PASSPORT_PDF_LIMITS_OK")
}
