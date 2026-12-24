package com.gazflow.gaszcalculator

fun main() {
    fun share(value: String, below: Boolean = false) = PassportShare(value.toBigDecimal(), below)
    fun page(vararg values: Pair<String, PassportShare>, c6: Boolean = false, conflicts: Set<String> = emptySet()) =
        PassportComposition(values.toMap(), c6, conflicts)
    val distributed = PassportPdfMerge(4).apply {
        add(1, page("ch4" to share("98.50")))
        add(2, page())
        add(3, page("c2h6" to share("1.50")))
        add(4, page("ch4" to share("98.5")))
    }.result()
    check(distributed.conflicts.isEmpty())
    check(distributed.shares.size == 2)
    check(GasPassport.totalPercent(distributed.shares.values).compareTo("100".toBigDecimal()) == 0)
    check(distributed.sourcePages["ch4"] == setOf(1,4))
    check(distributed.sourcePages["c2h6"] == setOf(3))
    check(distributed.scannedPages == 4)
    val conflict = PassportPdfMerge(3).apply {
        add(1, page("ch4" to share("98.5"), "he" to share("0.01", true), "c6h14" to share("0.05"), c6 = true))
        add(2, page("ch4" to share("97"), "he" to share("0.01"), "c6h14" to share("0.05")))
        add(3, page("ch4" to share("98.5"), "c2h6" to share("1.5")))
    }.result()
    check(conflict.conflicts == setOf("ch4", "he", "c6h14"))
    check(conflict.shares.keys == setOf("c2h6"))
    check(conflict.sourcePages["ch4"] == setOf(1,2,3))
    check(!conflict.usesC6Plus)
    val draft = PassportDraft.from(conflict)
    val keys = listOf("ch4","he","c6h14","c2h6","n2")
    check(draft.inputFor("ch4") == "" && draft.inputFor("n2") == "")
    check(draft.unfilledKeys(keys) == listOf("ch4","he","c6h14","n2"))
    check(PassportDraft.restoreFields(keys, draft.toSavedFields(keys)) == draft)
    check(draft.withEdit("ch4", "98,5").inputFor("ch4") == "98,5")
    val full = PassportPdfMerge(2).apply {
        repeat(2) { add(it+1, page("ch4" to share("98.5"), "c2h6" to share("1.5"))) }
    }.result()
    check(full.completeTablePages == setOf(1,2) && full.conflicts.isEmpty())
    val ambiguous = PassportPdfMerge(2).apply {
        add(1, page(conflicts=setOf("ch4"))); add(2, page("ch4" to share("98.5")))
    }.result()
    check(ambiguous.shares.isEmpty() && ambiguous.conflicts == setOf("ch4"))
    println("PASSPORT_PDF_MERGE_OK distributed, duplicates, conflicts, provenance, review, complete tables")
}
