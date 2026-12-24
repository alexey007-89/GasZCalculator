package com.gazflow.gaszcalculator

/** Merge already independently recognized pages, never OCR coordinates or sums. */
internal class PassportPdfMerge(private val pageCount: Int) {
    private val shares = linkedMapOf<String, PassportShare>()
    private val conflicts = linkedSetOf<String>()
    private val sources = linkedMapOf<String, MutableSet<Int>>()
    private val fullTables = linkedSetOf<Int>()
    private var c6Plus = false

    fun add(pageNumber: Int, parsed: PassportComposition) {
        require(pageNumber in 1..pageCount)
        // A second plausible complete composition deserves explicit user attention even if equal.
        if (parsed.conflicts.isEmpty() && GasPassport.isAcceptableTotal(GasPassport.totalPercent(parsed.shares.values))) {
            fullTables += pageNumber
        }
        for (key in parsed.shares.keys + parsed.conflicts) {
            sources.getOrPut(key) { linkedSetOf() } += pageNumber
            val value = parsed.shares[key]
            val previous = shares[key]
            val differs = previous != null && value != null &&
                (previous.percent.compareTo(value.percent) != 0 || previous.belowLimit != value.belowLimit ||
                    (key == "c6h14" && c6Plus != parsed.usesC6Plus))
            if (key in parsed.conflicts || differs) {
                conflicts += key
                shares.remove(key)
            } else if (key !in conflicts && value != null) {
                shares[key] = value
                if (key == "c6h14") c6Plus = parsed.usesC6Plus
            }
        }
    }

    fun result(): PassportComposition = PassportComposition(
        shares.toMap(), "c6h14" in shares && c6Plus, conflicts.toSet(),
        sources.mapValues { it.value.toSet() }, pageCount, fullTables.toSet(),
    )
}
