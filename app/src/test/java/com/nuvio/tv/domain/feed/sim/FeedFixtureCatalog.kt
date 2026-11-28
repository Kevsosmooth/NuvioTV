package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The frozen simulation catalog: [SIZE] generated add-on catalog titles over 12 genres, years
 * 1995-2026, ratings 4.5-9.0, built from a fixed seed. Main genres are spread evenly (every genre
 * leads 16 or 17 titles) so a persona's random baseline is just its share of main genres; each
 * title adds 0-2 side genres. Catalog order is the generated order, so [FeedCandidate.sourceRank]
 * is random with respect to taste.
 */
class FeedFixtureCatalog private constructor(val titles: List<FeedCandidate>) {
    val meanRating: Double = titles.mapNotNull { it.rating?.toDouble() }.average()

    /** Share of catalog titles whose main genre is in [genres]: the liked share of a random feed. */
    fun shareWithMainGenre(genres: Collection<String>): Double =
        titles.count { it.mainGenre in genres }.toDouble() / titles.size

    companion object {
        const val FIXTURE_SEED = 20_261_127
        const val SIZE = 200
        const val MIN_YEAR = 1995
        const val MAX_YEAR = 2026
        const val MIN_RATING = 4.5
        const val MAX_RATING = 9.0
        private const val MAX_SIDE_GENRES = 2
        private const val SERIES_PERCENT = 30

        val GENRES: List<String> = listOf(
            "action", "animation", "comedy", "crime", "documentary", "drama",
            "family", "fantasy", "horror", "romance", "sci fi", "thriller"
        )

        val DEFAULT: FeedFixtureCatalog by lazy { generate(FIXTURE_SEED) }

        fun generate(seed: Int, size: Int = SIZE): FeedFixtureCatalog {
            val random = Random(seed)
            val mainGenres = List(size) { GENRES[it % GENRES.size] }.shuffled(random)
            return FeedFixtureCatalog(mainGenres.mapIndexed { index, main -> title(index, main, size, random) })
        }

        private fun title(index: Int, mainGenre: String, size: Int, random: Random): FeedCandidate {
            val sideGenres = (GENRES - mainGenre).shuffled(random).take(random.nextInt(0, MAX_SIDE_GENRES + 1))
            val rating = MIN_RATING + random.nextDouble() * (MAX_RATING - MIN_RATING)
            return FeedCandidate(
                ids = setOf("sim:$index", "tt${9_000_000 + index}"),
                type = if (random.nextInt(100) < SERIES_PERCENT) "series" else "movie",
                name = "Sim title $index",
                genres = listOf(mainGenre) + sideGenres,
                year = random.nextInt(MIN_YEAR, MAX_YEAR + 1),
                rating = ((rating * 10).roundToInt() / 10.0).toFloat(),
                source = FeedSourceKind.ADDON_CATALOG,
                sourceRank = index,
                sourceSize = size,
                seedName = null,
                seedStrength = 0.0,
                hasTrailerIds = true
            )
        }
    }
}
