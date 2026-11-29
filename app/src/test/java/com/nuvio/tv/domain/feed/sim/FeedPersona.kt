package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.FEED_TEST_DAY_MS
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedPriorSeed

/**
 * A simulated viewer. A title is "liked" when its main genre is one of [liked]; [notInterested]
 * genres get "Not interested" on sight. [historyGenres] drive the watch-history prior (empty = no
 * history at all, the new-user case).
 */
data class FeedPersona(
    val name: String,
    val liked: List<String>,
    val notInterested: Set<String> = emptySet(),
    val historyGenres: List<String> = liked
) {
    fun likes(candidate: FeedCandidate): Boolean = candidate.mainGenre in liked

    /**
     * [HISTORY_SIZE] seeds cycling through [historyGenres] as main genre (the other history genres as
     * side genres), strengths finished / in list / in progress, one seed every [HISTORY_STEP_DAYS] days.
     */
    fun historySeeds(nowMs: Long): List<FeedPriorSeed> {
        if (historyGenres.isEmpty()) return emptyList()
        return List(HISTORY_SIZE) { index ->
            val main = historyGenres[index % historyGenres.size]
            FeedPriorSeed(
                genres = listOf(main) + (historyGenres - main),
                strength = SEED_STRENGTHS[index % SEED_STRENGTHS.size],
                lastActivityMs = nowMs - index * HISTORY_STEP_DAYS * FEED_TEST_DAY_MS
            )
        }
    }

    companion object {
        private const val HISTORY_SIZE = 8
        private const val HISTORY_STEP_DAYS = 6L
        private val SEED_STRENGTHS = listOf(1.0, 0.8, 0.6)

        val CRIME_THRILLER = FeedPersona("crime-thriller", liked = listOf("crime", "thriller"))
        val FAMILY_ANIMATION = FeedPersona("family-animation", liked = listOf("animation", "family"))
        val HORROR_HATER = FeedPersona(
            "horror-hater",
            liked = listOf("comedy", "drama", "action"),
            notInterested = setOf("horror")
        )
        val ECLECTIC = FeedPersona("eclectic", liked = listOf("documentary", "sci fi", "romance"))
        val NEW_USER = FeedPersona(
            "new-user",
            liked = listOf("action", "sci fi", "fantasy"),
            historyGenres = emptyList()
        )

        /** Crime history, but in the feed the viewer only enjoys comedy. */
        val COMEDY_CONVERT = FeedPersona(
            "comedy-convert",
            liked = listOf("comedy"),
            historyGenres = listOf("crime", "thriller")
        )

        val ALL: List<FeedPersona> = listOf(CRIME_THRILLER, FAMILY_ANIMATION, HORROR_HATER, ECLECTIC, NEW_USER)

        val WITH_HISTORY: List<FeedPersona> = ALL.filter { it.historyGenres.isNotEmpty() }
    }
}
