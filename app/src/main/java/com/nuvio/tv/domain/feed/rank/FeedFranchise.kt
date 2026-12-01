package com.nuvio.tv.domain.feed.rank

/**
 * The franchise key of a title, from its name alone (no network): titles of one series share a
 * key. The name is lowercased, its subtitle (after a colon or a spaced dash) cut, apostrophes
 * dropped and other punctuation turned into spaces; then trailing sequel marks go: numbers, roman
 * numerals and "part N". A single-word stem under [MIN_SINGLE_WORD] characters has no key, since
 * "Up" or "Saw" say nothing about a series.
 */
object FeedFranchise {
    private const val MIN_SINGLE_WORD = 4
    private val SUBTITLE = Regex(""":| [-–—] """)
    private val APOSTROPHES = Regex("""['’]""")
    private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")
    private const val NUMBER = """\d+|(?=[ivx])x{0,3}(?:ix|iv|v?i{0,3})"""
    private val SEQUEL_MARK = Regex("""\s+(?:part\s+(?:$NUMBER|one|two|three|four|five)|$NUMBER)$""")

    fun keyOf(name: String): String? {
        val title = name.lowercase().split(SUBTITLE, limit = 2).first()
        var stem = title.replace(APOSTROPHES, "").replace(NOT_WORD, " ").trim()
        while (true) {
            val shorter = stem.replace(SEQUEL_MARK, "")
            if (shorter == stem) break
            stem = shorter
        }
        val singleWord = ' ' !in stem
        return stem.takeUnless { it.isEmpty() || (singleWord && it.length < MIN_SINGLE_WORD) }
    }
}
