package com.nuvio.tv.data.local

import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.session.FeedSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedSnapshotCodecTest {

    private val full = feedCandidate(
        id = "tt1",
        genres = listOf("crime", "drama"),
        type = "series",
        year = 2019,
        rating = 8.25f,
        source = FeedSourceKind.RELATED_TRAKT,
        sourceRank = 3,
        sourceSize = 20,
        seedName = "Seed show",
        seedStrength = 0.75,
        extraIds = setOf("tmdb:11", "trakt:12"),
        genresInherited = true
    ).copy(
        hasTrailerIds = false,
        voteCount = 1234,
        directors = listOf("Jane Doe"),
        cast = listOf("A Actor", "B Actor"),
        franchise = "seed",
        followUpOf = "Anchor title"
    )

    private val sparse = feedCandidate("tt2", year = null, seedName = null)

    private val snapshot = FeedSnapshot(
        candidates = listOf(full, sparse),
        positionMs = 42_500L,
        savedAtMs = 1_700_000_000_000L
    )

    @Test
    fun `round trip keeps every candidate field and the order`() {
        assertEquals(snapshot, FeedSnapshotCodec.decode(FeedSnapshotCodec.encode(snapshot)))
    }

    @Test
    fun `round trip keeps id order`() {
        val decoded = requireNotNull(FeedSnapshotCodec.decode(FeedSnapshotCodec.encode(snapshot)))
        assertEquals(listOf("tt1", "tmdb:11", "trakt:12"), decoded.candidates.first().ids.toList())
    }

    @Test
    fun `encode keeps at most the first eight candidates`() {
        val many = (0 until 12).map { feedCandidate("tt$it") }
        val decoded = FeedSnapshotCodec.decode(FeedSnapshotCodec.encode(snapshot.copy(candidates = many)))
        assertEquals(many.take(FeedSnapshotCodec.MAX_ITEMS), decoded?.candidates)
    }

    @Test
    fun `null blank and corrupt input decode to null`() {
        val inputs = listOf(null, "", "   ", "not json", "{", "[1,2,3]", "\"text\"", "42", "null", "{\"v\":")
        inputs.forEach { assertNull("input: $it", FeedSnapshotCodec.decode(it)) }
    }

    @Test
    fun `unknown or missing version decodes to null`() {
        val body = FeedSnapshotCodec.encode(snapshot)
        assertNull(FeedSnapshotCodec.decode(body.replace("\"v\":1", "\"v\":2")))
        assertNull(FeedSnapshotCodec.decode(body.replace("\"v\":1,", "")))
    }

    @Test
    fun `missing saved time or no readable candidate decodes to null`() {
        assertNull(FeedSnapshotCodec.decode("""{"v":1,"positionMs":5,"items":[{"ids":["tt1"],"type":"movie","name":"A","source":"MY_LIST"}]}"""))
        assertNull(FeedSnapshotCodec.decode("""{"v":1,"savedAtMs":9,"positionMs":5,"items":[]}"""))
        assertNull(FeedSnapshotCodec.decode("""{"v":1,"savedAtMs":9,"positionMs":5,"items":"x"}"""))
        assertNull(FeedSnapshotCodec.decode("""{"v":1,"savedAtMs":9,"items":[{"ids":[],"type":"movie","name":"A","source":"MY_LIST"}]}"""))
    }

    @Test
    fun `a bad candidate is dropped and the rest kept`() {
        val raw = """
            {"v":1,"savedAtMs":9,"positionMs":5000,"items":[
              {"ids":["tt1"],"type":"movie","name":"A","source":"MY_LIST","rating":"high","genres":["crime",3]},
              {"ids":["tt2"],"type":"movie","name":"B","source":"NO_SUCH_SOURCE"},
              7
            ]}
        """.trimIndent()
        val decoded = requireNotNull(FeedSnapshotCodec.decode(raw))
        assertEquals(5_000L, decoded.positionMs)
        val head = decoded.candidates.single()
        assertEquals(setOf("tt1"), head.ids)
        assertNull(head.rating)
        assertEquals(listOf("crime"), head.genres)
        assertEquals(FeedSourceKind.MY_LIST, head.source)
    }

    @Test
    fun `a dropped head resets the position because it belonged to that title`() {
        val raw = """
            {"v":1,"savedAtMs":9,"positionMs":5000,"items":[
              {"ids":["tt1"],"type":"movie","source":"MY_LIST"},
              {"ids":["tt2"],"type":"movie","name":"B","source":"MY_LIST"}
            ]}
        """.trimIndent()
        val decoded = requireNotNull(FeedSnapshotCodec.decode(raw))
        assertEquals(0L, decoded.positionMs)
        assertEquals(setOf("tt2"), decoded.candidates.single().ids)
    }

    @Test
    fun `negative or missing position decodes to zero`() {
        val negative = FeedSnapshotCodec.decode(FeedSnapshotCodec.encode(snapshot.copy(positionMs = -10L)))
        assertEquals(0L, negative?.positionMs)
        val missing = FeedSnapshotCodec.decode("""{"v":1,"savedAtMs":9,"items":[{"ids":["tt1"],"type":"movie","name":"A","source":"MY_LIST"}]}""")
        assertEquals(0L, missing?.positionMs)
    }
}
