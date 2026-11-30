package com.nuvio.tv.data.local

import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedSeenEntry
import com.nuvio.tv.domain.feed.rank.FeedSeenOutcome
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedProfileCodecTest {

    private val full = FeedProfile(
        learnedGenreWeights = mapOf("crime" to 2.5, "comedy" to -1.25),
        typeAffinity = mapOf("movie" to 0.4, "series" to -0.7),
        eventCount = 42,
        seenAtMs = mapOf("tt1" to 1_700_000_000_000L, "tmdb:2" to 1_700_000_001_000L),
        hiddenIds = linkedSetOf("tt9", "tt8", "tmdb:7"),
        seedGenres = mapOf("tt5" to listOf("crime", "drama"), "tt6" to emptyList()),
        lastDecayMs = 1_699_999_999_999L,
        homeFocusDay = 20_400L,
        homeFocusGains = mapOf("horror" to 0.3),
        seenLog = mapOf(
            "tt1" to FeedSeenEntry(1_700_000_000_000L, FeedSeenOutcome.SHOWN),
            "tmdb:2" to FeedSeenEntry(1_700_000_001_000L, FeedSeenOutcome.SKIPPED),
            "tt3" to FeedSeenEntry(1_700_000_002_000L, FeedSeenOutcome.WATCHED),
            "tt4" to FeedSeenEntry(1_700_000_003_000L, FeedSeenOutcome.FINISHED)
        ),
        affinity = mapOf("p:jane doe" to 1.5, "f:matrix" to -0.25)
    )

    @Test
    fun `round trip keeps every field`() {
        assertEquals(full, FeedProfileCodec.decode(FeedProfileCodec.encode(full)))
    }

    @Test
    fun `round trip keeps hidden id order`() {
        val decoded = FeedProfileCodec.decode(FeedProfileCodec.encode(full))
        assertEquals(listOf("tt9", "tt8", "tmdb:7"), decoded.hiddenIds.toList())
    }

    @Test
    fun `empty profile round trips`() {
        assertEquals(FeedProfile(), FeedProfileCodec.decode(FeedProfileCodec.encode(FeedProfile())))
    }

    @Test
    fun `null blank and corrupt input decode to an empty profile`() {
        val inputs = listOf(null, "", "   ", "not json", "{", "[1,2,3]", "\"text\"", "42", "null", "{\"eventCount\":")
        inputs.forEach { assertEquals("input: $it", FeedProfile(), FeedProfileCodec.decode(it)) }
    }

    @Test
    fun `wrongly typed fields fall back to defaults and keep the rest`() {
        val raw = """
            {"learnedGenreWeights":"oops","typeAffinity":{"movie":0.5,"series":"bad"},
             "eventCount":"many","seenAtMs":[1],"hiddenIds":{"a":1},
             "seedGenres":{"tt1":["crime",3,null],"tt2":"x"},
             "lastDecayMs":7,"homeFocusDay":{"x":1},"homeFocusGains":null}
        """.trimIndent()
        val decoded = FeedProfileCodec.decode(raw)
        assertEquals(
            FeedProfile(
                typeAffinity = mapOf("movie" to 0.5),
                seedGenres = mapOf("tt1" to listOf("crime")),
                lastDecayMs = 7L
            ),
            decoded
        )
    }

    @Test
    fun `missing fields decode to defaults`() {
        assertEquals(FeedProfile(eventCount = 3), FeedProfileCodec.decode("""{"eventCount":3}"""))
    }

    @Test
    fun `non finite numbers are dropped on write`() {
        val profile = FeedProfile(
            learnedGenreWeights = mapOf("crime" to Double.NaN, "drama" to 1.0, "horror" to Double.POSITIVE_INFINITY)
        )
        val decoded = FeedProfileCodec.decode(FeedProfileCodec.encode(profile))
        assertEquals(mapOf("drama" to 1.0), decoded.learnedGenreWeights)
    }

    @Test
    fun `seen map keeps the newest entries when over the cap`() {
        val total = FeedProfileCodec.MAX_SEEN + 100
        val seen = (0 until total).associate { "id$it" to it.toLong() }
        val decoded = FeedProfileCodec.decode(FeedProfileCodec.encode(FeedProfile(seenAtMs = seen)))
        assertEquals(FeedProfileCodec.MAX_SEEN, decoded.seenAtMs.size)
        val expected = (100 until total).associate { "id$it" to it.toLong() }
        assertEquals(expected, decoded.seenAtMs)
    }

    @Test
    fun `seen map at the cap is kept whole`() {
        val seen = (0 until FeedProfileCodec.MAX_SEEN).associate { "id$it" to it.toLong() }
        val decoded = FeedProfileCodec.decode(FeedProfileCodec.encode(FeedProfile(seenAtMs = seen)))
        assertEquals(seen, decoded.seenAtMs)
    }

    @Test
    fun `hidden ids keep the last added entries when over the cap`() {
        val total = FeedProfileCodec.MAX_HIDDEN + 50
        val hidden = (0 until total).mapTo(LinkedHashSet()) { "id$it" }
        val decoded = FeedProfileCodec.decode(FeedProfileCodec.encode(FeedProfile(hiddenIds = hidden)))
        assertEquals(FeedProfileCodec.MAX_HIDDEN, decoded.hiddenIds.size)
        assertEquals((50 until total).map { "id$it" }, decoded.hiddenIds.toList())
    }

    @Test
    fun `json from before the seen ledger decodes to an empty ledger and affinity`() {
        val decoded = FeedProfileCodec.decode("""{"eventCount":3,"seenAtMs":{"tt1":5}}""")
        assertEquals(FeedProfile(eventCount = 3, seenAtMs = mapOf("tt1" to 5L)), decoded)
    }

    @Test
    fun `bad seen log entries are dropped and the rest kept`() {
        val raw = """
            {"seenLog":{"ok":[7,"W"],"code":[7,"X"],"short":[7],"text":"W","time":["x","F"]},
             "affinity":{"p:a":0.5,"p:b":"x"}}
        """.trimIndent()
        val decoded = FeedProfileCodec.decode(raw)
        assertEquals(mapOf("ok" to FeedSeenEntry(7L, FeedSeenOutcome.WATCHED)), decoded.seenLog)
        assertEquals(mapOf("p:a" to 0.5), decoded.affinity)
    }

    @Test
    fun `seen log keeps the newest entries when over the cap`() {
        val total = FeedProfileCodec.MAX_SEEN_LOG + 100
        val log = (0 until total).associate { "id$it" to FeedSeenEntry(it.toLong(), FeedSeenOutcome.SHOWN) }
        val decoded = FeedProfileCodec.decode(FeedProfileCodec.encode(FeedProfile(seenLog = log)))
        assertEquals((100 until total).associate { "id$it" to FeedSeenEntry(it.toLong(), FeedSeenOutcome.SHOWN) }, decoded.seenLog)
    }

    @Test
    fun `affinity keeps the largest magnitudes when over the cap`() {
        val total = FeedProfileCodec.MAX_AFFINITY + 20
        val affinity = (0 until total).associate { "p:$it" to if (it % 2 == 0) it.toDouble() else -it.toDouble() }
        val decoded = FeedProfileCodec.decode(FeedProfileCodec.encode(FeedProfile(affinity = affinity)))
        assertEquals(affinity.filterKeys { it.removePrefix("p:").toInt() >= 20 }, decoded.affinity)
    }
}
