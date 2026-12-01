package com.nuvio.tv.domain.feed.rank

/** A title the viewer watched, listed or liked, for the reason line. [genres] are normalised. */
data class FeedReasonTitle(
    val ids: Set<String>,
    val name: String,
    val genres: List<String>
)

/**
 * The short line under the info panel saying why a title is in the feed. The UI maps each case to
 * a string resource; [englishText] is the English wording and the fallback.
 */
sealed interface FeedReason {
    val englishText: String

    data class BecauseYouWatched(val title: String) : FeedReason {
        override val englishText: String
            get() = "Because you watched $title"
    }

    data class MoreLike(val title: String) : FeedReason {
        override val englishText: String
            get() = "More like $title"
    }

    data object NewThisYear : FeedReason {
        override val englishText: String = "New this year"
    }

    data object PopularRightNow : FeedReason {
        override val englishText: String = "Popular right now"
    }

    companion object {
        /**
         * Follow-up titles say "More like" their trailer; related titles name their seed. Otherwise
         * the first of [watchedTitles] (most recent first) that shares this title's main genre,
         * excluding the title itself; then "New this year" for a release in the current UTC year;
         * else "Popular right now".
         */
        fun forCandidate(
            candidate: FeedCandidate,
            nowMs: Long,
            watchedTitles: List<FeedReasonTitle> = emptyList()
        ): FeedReason {
            candidate.followUpOf?.takeIf(String::isNotBlank)?.let { return MoreLike(it) }
            candidate.seedName?.takeIf(String::isNotBlank)?.let { return BecauseYouWatched(it) }
            val mainGenre = candidate.mainGenre
            val match = mainGenre?.let { genre ->
                watchedTitles.firstOrNull { title ->
                    genre in title.genres && !candidate.sharesAliasWith(title.ids)
                }
            }
            if (match != null) return BecauseYouWatched(match.name)
            if (candidate.year == FeedTime.yearOf(nowMs)) return NewThisYear
            return PopularRightNow
        }
    }
}
