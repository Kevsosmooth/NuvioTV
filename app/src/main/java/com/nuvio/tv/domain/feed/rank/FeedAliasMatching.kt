package com.nuvio.tv.domain.feed.rank

/**
 * Identity rules of the feed: a title is known by several lowercase aliases (add-on id, IMDb id,
 * `tmdb:N`) and two entries are the same title when ANY alias overlaps. Dedupe, hidden, seen and
 * watched lookups all go through here.
 */
fun feedAliasesOf(vararg ids: String?): Set<String> = ids
    .mapNotNull { id -> id?.trim()?.lowercase()?.takeIf(String::isNotEmpty) }
    .toSet()

fun FeedCandidate.sharesAliasWith(aliases: Set<String>): Boolean = ids.any(aliases::contains)

fun List<FeedCandidate>.withoutAliases(aliases: Set<String>): List<FeedCandidate> =
    if (aliases.isEmpty()) this else filterNot { it.sharesAliasWith(aliases) }

/** Latest time any alias of this title was seen, or null when never seen. */
fun FeedCandidate.lastSeenMs(seenAtMs: Map<String, Long>): Long? = ids.mapNotNull(seenAtMs::get).maxOrNull()

/** Watch state over all aliases; finished beats in progress. */
fun FeedCandidate.watchStateIn(states: Map<String, FeedWatchState>): FeedWatchState {
    val found = ids.mapNotNull(states::get)
    return when {
        FeedWatchState.FINISHED in found -> FeedWatchState.FINISHED
        FeedWatchState.IN_PROGRESS in found -> FeedWatchState.IN_PROGRESS
        else -> FeedWatchState.NONE
    }
}

/**
 * Merges entries that share any alias (transitively) into one, kept at the first entry's position.
 * The copy from the stronger source keeps its source fields; aliases are united and missing
 * genres, year and rating are filled from the other copy.
 */
fun List<FeedCandidate>.dedupeByAlias(): List<FeedCandidate> {
    val groups = mutableListOf<FeedCandidate>()
    forEach { candidate ->
        val overlapping = groups.indices.filter { groups[it].sharesAliasWith(candidate.ids) }
        if (overlapping.isEmpty()) {
            groups += candidate
            return@forEach
        }
        val merged = overlapping.map(groups::get).fold(candidate) { acc, group -> mergeSameTitle(group, acc) }
        groups[overlapping.first()] = merged
        overlapping.drop(1).asReversed().forEach(groups::removeAt)
    }
    return groups
}

private fun mergeSameTitle(first: FeedCandidate, second: FeedCandidate): FeedCandidate {
    val winner = if (second.source.priority > first.source.priority) second else first
    val other = if (winner === first) second else first
    val ownGenres = listOf(winner, other).firstOrNull { it.genres.isNotEmpty() && !it.genresInherited }
    val genreDonor = ownGenres ?: listOf(winner, other).firstOrNull { it.genres.isNotEmpty() } ?: winner
    return winner.copy(
        ids = first.ids + second.ids,
        genres = genreDonor.genres,
        genresInherited = genreDonor.genresInherited,
        year = winner.year ?: other.year,
        rating = winner.rating ?: other.rating,
        hasTrailerIds = first.hasTrailerIds || second.hasTrailerIds
    )
}
