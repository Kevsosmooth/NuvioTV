package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.domain.feed.source.FeedSeed
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.TmdbSettings
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow

fun seedMeta(
    id: String,
    name: String = "Seed $id",
    genres: List<String> = listOf("Crime", "Thriller"),
    type: ContentType = ContentType.MOVIE,
    imdbId: String? = null
): Meta = Meta(
    id = id,
    type = type,
    name = name,
    poster = null,
    posterShape = PosterShape.POSTER,
    background = null,
    logo = null,
    description = null,
    releaseInfo = null,
    imdbRating = null,
    genres = genres,
    runtime = null,
    director = emptyList(),
    cast = emptyList(),
    videos = emptyList(),
    country = null,
    awards = null,
    language = null,
    links = emptyList(),
    imdbId = imdbId
)

fun feedSeed(
    id: String,
    genres: List<String> = listOf("Crime", "Thriller"),
    strength: Double = 1.0,
    type: ContentType = ContentType.MOVIE
): FeedSeed = FeedSeed(meta = seedMeta(id, genres = genres, type = type), strength = strength, lastWatchedMs = 1L)

fun relatedPreview(
    id: String,
    genres: List<String> = emptyList(),
    imdbId: String? = null,
    year: String? = "2024",
    type: ContentType = ContentType.MOVIE
): MetaPreview = MetaPreview(
    id = id,
    type = type,
    name = "Related $id",
    poster = null,
    posterShape = PosterShape.LANDSCAPE,
    background = null,
    logo = null,
    description = null,
    releaseInfo = year,
    imdbRating = 7.5f,
    genres = genres,
    imdbId = imdbId
)

fun tmdbSettingsStore(enabled: Boolean = true, language: String = "en"): TmdbSettingsDataStore =
    mockk {
        every { settings } returns MutableStateFlow(TmdbSettings(enabled = enabled, language = language))
    }

fun tmdbServiceWithKey(apiKey: String = "test-key"): TmdbService = mockk {
    every { apiKey() } returns apiKey
}
