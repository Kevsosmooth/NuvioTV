package com.nuvio.tv.data.feed.remote

import android.util.Log
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.source.FeedAliasResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "TmdbFeedAliasResolver"
private const val TMDB_PREFIX = "tmdb:"
private const val IMDB_PREFIX = "tt"

/** The recipe resolves the top of the ranked list only. */
internal const val FEED_ALIAS_RESOLVE_LIMIT = 40
private const val MAX_IN_FLIGHT = 4

/**
 * Adds the IMDb id to `tmdb:N` candidates (TMDB discover and related items, Simkl items without an
 * IMDb id) so they meet add-on and watch-history entries keyed by `tt...`. Uses TmdbService's cached
 * TMDB -> IMDb lookup, at most [MAX_IN_FLIGHT] at once, for the first [FEED_ALIAS_RESOLVE_LIMIT]
 * candidates. Same order and count out as in; ids only grow; with TMDB off, no key or a failed
 * lookup, a candidate comes back unchanged.
 */
@Singleton
class TmdbFeedAliasResolver @Inject constructor(
    private val tmdbService: TmdbService,
    private val tmdbSettingsDataStore: TmdbSettingsDataStore
) : FeedAliasResolver {
    override suspend fun resolve(candidates: List<FeedCandidate>): List<FeedCandidate> {
        if (candidates.isEmpty() || !tmdbUsable()) return candidates
        val permits = Semaphore(MAX_IN_FLIGHT)
        val head = coroutineScope {
            candidates.take(FEED_ALIAS_RESOLVE_LIMIT).map { candidate ->
                async { permits.withPermit { withImdbAlias(candidate) } }
            }.awaitAll()
        }
        return head + candidates.drop(FEED_ALIAS_RESOLVE_LIMIT)
    }

    private suspend fun tmdbUsable(): Boolean =
        tmdbSettingsDataStore.settings.first().enabled && tmdbService.apiKey().isNotBlank()

    private suspend fun withImdbAlias(candidate: FeedCandidate): FeedCandidate {
        if (candidate.ids.any { it.startsWith(IMDB_PREFIX) }) return candidate
        val tmdbId = candidate.ids.firstNotNullOfOrNull { id ->
            id.takeIf { it.startsWith(TMDB_PREFIX) }?.removePrefix(TMDB_PREFIX)?.toIntOrNull()
        } ?: return candidate
        val imdbId = lookupImdbId(tmdbId, candidate.type)
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.startsWith(IMDB_PREFIX) }
            ?: return candidate
        return candidate.copy(ids = candidate.ids + imdbId)
    }

    private suspend fun lookupImdbId(tmdbId: Int, type: String): String? = try {
        tmdbService.tmdbToImdb(tmdbId, type)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        Log.w(TAG, "IMDb alias lookup failed for tmdb:$tmdbId: ${e.message}")
        null
    }
}
