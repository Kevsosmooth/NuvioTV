package com.nuvio.tv.data.local

import com.nuvio.tv.domain.feed.rank.FeedProfile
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
        homeFocusGains = mapOf("horror" to 0.3)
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
}
