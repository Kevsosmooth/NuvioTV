package com.nuvio.tv.ui.screens.trailerfeed

import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.model.isSeriesLikeType
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Which type badge a feed title wears. */
enum class FeedTypeLabel { MOVIE, SERIES }

/** How the skip label above the progress bar reads: [seconds] is always positive. */
data class FeedSkipLabel(val forward: Boolean, val seconds: Int)

/** The plain facts for the info panel's second row; each null field is left out. */
data class FeedInfoFacts(
    val type: FeedTypeLabel,
    val year: Int?,
    val runtime: String?,
    val seasons: Int?,
    val imdbRating: String?
)

/** Pure text rules for the feed chrome. No Android types, so it runs on the JVM. */
object FeedInfoFormatter {
    private val YEAR = Regex("""\b(19|20)\d{2}\b""")
    private val HOURS = Regex("""(\d+)\s*h""")
    private val MINUTES = Regex("""(\d+)\s*m""")
    const val MAX_GENRES = 3

    fun facts(meta: Meta, fallbackYear: Int?, locale: Locale = Locale.getDefault()): FeedInfoFacts {
        val series = isSeries(meta)
        return FeedInfoFacts(
            type = if (series) FeedTypeLabel.SERIES else FeedTypeLabel.MOVIE,
            year = year(meta.releaseInfo, meta.released) ?: fallbackYear,
            runtime = if (series) null else runtimeMinutes(meta.runtime)?.let(::runtimeLabel),
            seasons = if (series) seasonCount(meta.videos).takeIf { it > 0 } else null,
            imdbRating = ratingLabel(meta.imdbRating, locale)
        )
    }

    fun isSeries(meta: Meta): Boolean = isSeriesLikeType(meta.apiType)

    /** The first 19xx/20xx year in [releaseInfo], else in [released]. */
    fun year(releaseInfo: String?, released: String?): Int? =
        sequenceOf(releaseInfo, released)
            .mapNotNull { raw -> raw?.let { YEAR.find(it)?.value?.toIntOrNull() } }
            .firstOrNull()

    /** Minutes from "142", "142 min", "2h 22m" or "2:22"; null when unknown or zero. */
    fun runtimeMinutes(raw: String?): Int? {
        val text = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val total = when {
            ':' in text -> {
                val parts = text.split(':')
                (parts[0].toIntOrNull() ?: 0) * 60 + (parts.getOrNull(1)?.toIntOrNull() ?: 0)
            }
            HOURS.containsMatchIn(text) -> {
                val hours = HOURS.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val minutes = MINUTES.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                hours * 60 + minutes
            }
            else -> text.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
        return total.takeIf { it > 0 }
    }

    /** Same compact form as the detail hero: "2h 22m", "2h", "48m". */
    fun runtimeLabel(minutes: Int): String {
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours == 0 -> "${rest}m"
            rest == 0 -> "${hours}h"
            else -> "${hours}h ${rest}m"
        }
    }

    /** Distinct regular seasons (season 0 = specials is left out). */
    fun seasonCount(videos: List<Video>): Int =
        videos.mapNotNull { it.season }.filter { it > 0 }.distinct().size

    fun ratingLabel(rating: Float?, locale: Locale = Locale.getDefault()): String? =
        rating?.takeIf { it > 0f }?.let { String.format(locale, "%.1f", it) }

    /** Whole percent for a started movie, kept within 1..99 so it never reads 0 % or 100 %. */
    fun percentWatched(fraction: Float): Int = (fraction * 100f).roundToInt().coerceIn(1, 99)

    fun progressFraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    fun skipLabel(skipSeconds: Int?): FeedSkipLabel? =
        skipSeconds?.takeIf { it != 0 }?.let { FeedSkipLabel(forward = it > 0, seconds = abs(it)) }

    fun genres(genres: List<String>): List<String> =
        genres.map(String::trim).filter(String::isNotEmpty).distinct().take(MAX_GENRES)
}
