package com.gazflow.gaszcalculator

/** Field-only snapshot of one passport. Never contains filenames, image bytes, or URIs. */
internal data class PassportDraft(
    val recognized: PassportComposition,
    val edits: Map<String, String>,
    val usesC6Plus: Boolean,
) {
    fun withEdit(key: String, input: String): PassportDraft =
        if (input.length <= MAX_INPUT_LENGTH) copy(edits = edits + (key to input)) else this

    fun inputFor(key: String): String = edits[key]
        ?: recognized.shares[key]?.takeUnless { key in recognized.conflicts }
            ?.percent?.toPlainString()?.replace('.', ',').orEmpty()

    private fun resolvedShare(key: String): PassportShare? = when {
        key in edits -> GasPassport.manualShare(edits.getValue(key))
        key in recognized.conflicts -> null
        else -> recognized.shares[key]
    }

    fun resolvedShares(keys: List<String>): Map<String, PassportShare> =
        keys.mapNotNull { key -> resolvedShare(key)?.let { key to it } }.toMap()

    fun unfilledKeys(keys: List<String>): List<String> = keys.filter { resolvedShare(it) == null }

    fun toSavedFields(keys: List<String>): List<String> = buildList {
        add(FORMAT)
        add(recognized.usesC6Plus.toString())
        add(usesC6Plus.toString())
        add(recognized.scannedPages.toString())
        add(recognized.completeTablePages.joinToString(","))
        for (key in keys) {
            val share = recognized.shares[key]
            add(share?.percent?.toString().orEmpty())
            add((share?.belowLimit == true).toString())
            add((key in recognized.conflicts).toString())
            add((key in edits).toString())
            add(edits[key].orEmpty())
            add(recognized.sourcePages[key].orEmpty().joinToString(","))
        }
    }

    companion object {
        const val MAX_INPUT_LENGTH = 64
        private const val FORMAT = "passport-draft-2"
        private const val HEADER_SIZE = 5
        private const val ROW_SIZE = 6

        fun from(recognized: PassportComposition): PassportDraft =
            PassportDraft(recognized, emptyMap(), recognized.usesC6Plus)

        fun restoreFields(keys: List<String>, fields: List<String>): PassportDraft? {
            if (fields.size != HEADER_SIZE + keys.size * ROW_SIZE || fields.firstOrNull() != FORMAT) return null
            val detectedC6 = fields[1].toBooleanStrictOrNull() ?: return null
            val selectedC6 = fields[2].toBooleanStrictOrNull() ?: return null
            val pageCount = fields[3].toIntOrNull()?.takeIf { it in 0..100 } ?: return null
            fun pages(text: String): Set<Int>? {
                if (text.isEmpty()) return emptySet()
                return text.split(',').map { it.toIntOrNull()?.takeIf { p -> p in 1..pageCount } ?: return null }.toSet()
            }
            val fullTables = pages(fields[4]) ?: return null
            val sources = mutableMapOf<String, Set<Int>>()
            val shares = mutableMapOf<String, PassportShare>()
            val conflicts = mutableSetOf<String>()
            val edits = mutableMapOf<String, String>()
            for ((index, key) in keys.withIndex()) {
                val pos = HEADER_SIZE + index * ROW_SIZE
                val shareText = fields[pos]
                val belowLimit = fields[pos + 1].toBooleanStrictOrNull() ?: return null
                val conflict = fields[pos + 2].toBooleanStrictOrNull() ?: return null
                val edited = fields[pos + 3].toBooleanStrictOrNull() ?: return null
                val input = fields[pos + 4]
                val rowPages = pages(fields[pos + 5]) ?: return null
                if (rowPages.isNotEmpty()) sources[key] = rowPages
                if (shareText.isNotEmpty()) {
                    val percent = shareText.toBigDecimalOrNull() ?: return null
                    shares[key] = PassportShare(percent, belowLimit)
                }
                if (conflict) conflicts += key
                if (edited) {
                    if (input.length > MAX_INPUT_LENGTH) return null
                    edits[key] = input
                }
            }
            return PassportDraft(PassportComposition(shares, detectedC6, conflicts, sources, pageCount, fullTables), edits, selectedC6)
        }
    }
}
