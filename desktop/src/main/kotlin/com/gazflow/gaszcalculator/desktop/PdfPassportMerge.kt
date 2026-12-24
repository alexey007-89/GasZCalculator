package com.gazflow.gaszcalculator.desktop

import com.gazflow.gaszcalculator.GasPassport
import com.gazflow.gaszcalculator.PassportComposition
import com.gazflow.gaszcalculator.PassportShare

/** Transient sources for review only. No images, original PDF, or filename are kept. */
internal data class PdfPassportReport(
    val composition: PassportComposition,
    val pagesByComponent: Map<String, List<Int>>,
    val scannedPages: List<Int>,
    val emptyPages: List<Int>,
    val suspectedDifferentPassports: Boolean,
)

internal fun mergePdfPages(pages: List<Pair<Int, PassportComposition>>): PdfPassportReport {
    val candidates = mutableMapOf<String, Pair<PassportShare, Boolean>>()
    val pageRefs = mutableMapOf<String, MutableList<Int>>()
    val conflicts = mutableSetOf<String>()
    val crossPageConflicts = mutableSetOf<String>()
    val completePages = mutableSetOf<Int>()
    val emptyPages = mutableListOf<Int>()
    for ((number, composition) in pages) {
        if (composition.shares.isEmpty() && composition.conflicts.isEmpty()) emptyPages += number
        if (composition.conflicts.isEmpty() && GasPassport.isAcceptableTotal(GasPassport.totalPercent(composition.shares.values))) completePages += number
        for (key in composition.shares.keys + composition.conflicts) {
            if (pageRefs[key]?.isNotEmpty() == true && (key in conflicts || key in composition.conflicts)) crossPageConflicts += key
            pageRefs.getOrPut(key) { mutableListOf() } += number
        }
        conflicts += composition.conflicts
        for ((key, share) in composition.shares) {
            val value = share to (key == "c6h14" && composition.usesC6Plus)
            val previous = candidates[key]
            if (previous != null && (previous.first.percent.compareTo(share.percent) != 0 ||
                        previous.first.belowLimit != share.belowLimit || previous.second != value.second)) {
                conflicts += key
                crossPageConflicts += key
            } else if (previous == null) candidates[key] = value
        }
    }
    val shares = candidates.filterKeys { it !in conflicts }.mapValues { it.value.first }
    val c6Plus = "c6h14" in shares && candidates.getValue("c6h14").second
    val suspicious = crossPageConflicts.size >= 2 || crossPageConflicts.any { key ->
        pageRefs[key].orEmpty().any { it in completePages }
    }
    return PdfPassportReport(PassportComposition(shares, c6Plus, conflicts),
        pageRefs.mapValues { it.value.distinct() }, pages.map { it.first }, emptyPages, suspicious)
}
