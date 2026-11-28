package com.nuvio.tv.data.feed

import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogExtra
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.WatchProgress
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk

fun feedMetaPreview(
    id: String,
    type: ContentType = ContentType.MOVIE,
    genres: List<String> = listOf("Drama"),
    trailerYtIds: List<String> = listOf("yt-$id"),
    releaseInfo: String? = "2001"
): MetaPreview = MetaPreview(
    id = id,
    type = type,
    name = "Title $id",
    poster = null,
    posterShape = PosterShape.POSTER,
    background = null,
    logo = null,
    description = null,
    releaseInfo = releaseInfo,
    imdbRating = null,
    genres = genres,
    trailerYtIds = trailerYtIds
)

fun feedProgress(
    contentId: String,
    lastWatched: Long,
    contentType: String = "movie",
    position: Long = 40L,
    duration: Long = 100L
): WatchProgress = WatchProgress(
    contentId = contentId,
    contentType = contentType,
    name = contentId,
    poster = null,
    backdrop = null,
    logo = null,
    videoId = contentId,
    season = null,
    episode = null,
    episodeTitle = null,
    position = position,
    duration = duration,
    lastWatched = lastWatched
)

fun feedLibraryEntry(
    id: String,
    listedAt: Long,
    imdbId: String? = null,
    tmdbId: Int? = null,
    genres: List<String> = listOf("Comedy")
): LibraryEntry = LibraryEntry(
    id = id,
    type = "movie",
    name = "Listed $id",
    poster = null,
    background = null,
    logo = null,
    description = null,
    releaseInfo = "2010",
    imdbRating = null,
    genres = genres,
    addonBaseUrl = null,
    listedAt = listedAt,
    imdbId = imdbId,
    tmdbId = tmdbId
)

fun feedAddon(id: String, catalogs: List<CatalogDescriptor>, enabled: Boolean = true): Addon = Addon(
    id = id,
    name = id,
    version = "1.0.0",
    description = null,
    logo = null,
    baseUrl = "https://$id.example",
    catalogs = catalogs,
    types = listOf(ContentType.MOVIE),
    resources = emptyList(),
    enabled = enabled
)

fun feedCatalog(id: String, required: Boolean = false): CatalogDescriptor = CatalogDescriptor(
    type = ContentType.MOVIE,
    id = id,
    name = id,
    extra = listOf(CatalogExtra("skip"), CatalogExtra("genre", isRequired = required))
)

/**
 * A mock source holding [count] titles `<prefix>0..`. It honours limit and, when
 * [honoursExclude], excludeIds, like a well-behaved source.
 */
fun fakeFeedSource(
    sourceKind: FeedSourceKind,
    prefix: String,
    count: Int,
    available: Boolean = true,
    honoursExclude: Boolean = true,
    failure: Exception? = null
): FeedCandidateSource {
    val items = (0 until count).map { index -> feedCandidate("$prefix$index", source = sourceKind, sourceRank = index) }
    return fakeFeedSourceOf(sourceKind, items, available, honoursExclude, failure)
}

fun fakeFeedSourceOf(
    sourceKind: FeedSourceKind,
    items: List<FeedCandidate>,
    available: Boolean = true,
    honoursExclude: Boolean = true,
    failure: Exception? = null
): FeedCandidateSource = mockk {
    every { kind } returns sourceKind
    coEvery { isAvailable() } returns available
    coEvery { load(any()) } answers {
        failure?.let { throw it }
        val request = firstArg<FeedSourceRequest>()
        val visible = if (honoursExclude) items.filterNot { it.sharesAliasWith(request.excludeIds) } else items
        visible.take(request.limit)
    }
}
