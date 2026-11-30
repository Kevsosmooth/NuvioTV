package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.sharesAliasWith

/**
 * Stand-in for the follow-up fetch over a fixture catalog: per anchor, [SAME_GENRE] titles of its
 * main genre plus [PER_OTHER_GENRE] each from [OTHER_GENRES] other genres (the anchor's side genres
 * first, then the genres after its main genre in [FeedFixtureCatalog.GENRES]), so a follow-up spans
 * genres the way real related lists do. Titles are taken in catalog order after the anchor and
 * tagged with [FeedCandidate.followUpOf] like the real fetch.
 */
class FeedFixtureRelations(private val catalog: FeedFixtureCatalog = FeedFixtureCatalog.DEFAULT) {
    fun relatedTo(anchor: FeedCandidate): List<FeedCandidate> {
        val main = anchor.mainGenre ?: return emptyList()
        val titles = catalog.titles
        val start = titles.indexOfFirst { it.sharesAliasWith(anchor.ids) } + 1
        val after = (titles.drop(start) + titles.take(start)).filterNot { it.sharesAliasWith(anchor.ids) }
        val sameGenre = after.filter { it.mainGenre == main }.take(SAME_GENRE)
        val otherGenre = otherGenres(anchor, main).flatMap { genre ->
            after.filter { it.mainGenre == genre }.take(PER_OTHER_GENRE)
        }
        return (sameGenre + otherGenre).map { it.copy(followUpOf = anchor.name) }
    }

    private fun otherGenres(anchor: FeedCandidate, main: String): List<String> {
        val genres = FeedFixtureCatalog.GENRES
        val mainIndex = genres.indexOf(main)
        val following = genres.indices.map { offset -> genres[(mainIndex + 1 + offset) % genres.size] }
        return (anchor.genres.drop(1) + following).filter { it != main }.distinct().take(OTHER_GENRES)
    }

    private companion object {
        const val SAME_GENRE = 4
        const val OTHER_GENRES = 2
        const val PER_OTHER_GENRE = 2
    }
}
