package com.nuvio.tv.domain.feed

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedScoredCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import java.time.Instant

/** 2026-06-15 12:00 UTC: the fixed "now" of the feed unit tests. */
val FEED_TEST_NOW: Long = Instant.parse("2026-06-15T12:00:00Z").toEpochMilli()

const val FEED_TEST_DAY_MS: Long = 86_400_000L

fun feedCandidate(
    id: String,
    genres: List<String> = listOf("drama"),
    type: String = "movie",
    year: Int? = 2000,
    rating: Float? = null,
    source: FeedSourceKind = FeedSourceKind.ADDON_CATALOG,
    sourceRank: Int = 0,
    sourceSize: Int = 0,
    seedName: String? = null,
    seedStrength: Double = 0.0,
    extraIds: Set<String> = emptySet(),
    genresInherited: Boolean = false
): FeedCandidate = FeedCandidate(
    ids = setOf(id) + extraIds,
    type = type,
    name = "Title $id",
    genres = genres,
    year = year,
    rating = rating,
    source = source,
    sourceRank = sourceRank,
    sourceSize = sourceSize,
    seedName = seedName,
    seedStrength = seedStrength,
    hasTrailerIds = true,
    genresInherited = genresInherited
)

fun scored(candidate: FeedCandidate, score: Double): FeedScoredCandidate = FeedScoredCandidate(candidate, score)
