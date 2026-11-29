package com.nuvio.tv.data.feed

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.util.isUnreleased
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.rank.dedupeByAlias
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import com.nuvio.tv.domain.feed.source.FeedCandidateMapper
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogExtra
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.model.skipStep
import com.nuvio.tv.domain.model.supportsExtra
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** One add-on catalog row of the feed and the items paged in so far. */
internal data class CatalogFeedRow(
    val addonId: String,
    val addonName: String,
    val addonBaseUrl: String,
    val catalog: CatalogDescriptor,
    val items: List<MetaPreview> = emptyList(),
    val nextSkip: Int = 0,
    val hasMore: Boolean = true
)

/**
 * The floor of the feed: the user's installed add-on catalog rows (home rows, no required extras)
 * interleaved, keeping only items that carry trailer ids. Cinemeta's popular rows stand in when no
 * installed add-on offers a usable catalog. Rows are paged with skip and kept for the feed session;
 * page 0 starts a new session.
 */
@Singleton
class CatalogFeedSource @Inject constructor(
    private val addonRepository: AddonRepository,
    private val catalogRepository: CatalogRepository,
    private val layoutPreferenceDataStore: LayoutPreferenceDataStore
) : FeedCandidateSource {
    override val kind: FeedSourceKind = FeedSourceKind.ADDON_CATALOG

    private val mutex = Mutex()
    private var rows: List<CatalogFeedRow> = emptyList()

    override suspend fun isAvailable(): Boolean = true

    override suspend fun load(request: FeedSourceRequest): List<FeedCandidate> = mutex.withLock {
        if (request.limit <= 0) return@withLock emptyList()
        if (request.pageIndex == 0 || rows.isEmpty()) rows = sessionRows()
        val hideUnreleased = layoutPreferenceDataStore.hideUnreleasedContent.first()
        var picked = pick(request, hideUnreleased)
        var rounds = 0
        while (picked.size < request.limit && rows.any { it.hasMore } && rounds < MAX_FETCH_ROUNDS) {
            rows = fetchNextPages(rows)
            picked = pick(request, hideUnreleased)
            rounds++
        }
        picked
    }

    private suspend fun sessionRows(): List<CatalogFeedRow> {
        val installed = addonRepository.getInstalledAddons().first().enabledAddons().feedRows()
        return installed.ifEmpty { cinemetaRows() }.take(MAX_ROWS)
    }

    private fun pick(request: FeedSourceRequest, hideUnreleased: Boolean): List<FeedCandidate> {
        val today = LocalDate.now()
        val pool = rows.map { it.items }.interleave()
            .filterNot { hideUnreleased && it.isUnreleased(today) }
        return pool
            .mapIndexed { index, item ->
                FeedCandidateMapper.fromMetaPreview(item, FeedSourceKind.ADDON_CATALOG, index, pool.size)
            }
            .filter { it.hasTrailerIds }
            .filterNot { it.sharesAliasWith(request.excludeIds) }
            .dedupeByAlias()
            .take(request.limit)
    }

    private suspend fun fetchNextPages(current: List<CatalogFeedRow>): List<CatalogFeedRow> = coroutineScope {
        current.map { row -> async { if (row.hasMore) fetchNextPage(row) else row } }.awaitAll()
    }

    private suspend fun fetchNextPage(row: CatalogFeedRow): CatalogFeedRow {
        val supportsSkip = row.catalog.supportsExtra("skip")
        val result = catalogRepository.getCatalog(
            addonBaseUrl = row.addonBaseUrl,
            addonId = row.addonId,
            addonName = row.addonName,
            catalogId = row.catalog.id,
            catalogName = row.catalog.name,
            type = row.catalog.apiType,
            skip = row.nextSkip,
            skipStep = row.catalog.skipStep(),
            supportsSkip = supportsSkip
        ).first { it !is NetworkResult.Loading }
        val page = (result as? NetworkResult.Success)?.data ?: return row.copy(hasMore = false)
        val known = row.items.mapTo(mutableSetOf()) { it.id }
        val fresh = page.items.filterNot { it.id in known }
        return row.copy(
            items = row.items + fresh,
            nextSkip = page.nextSkip,
            hasMore = supportsSkip && page.hasMore && fresh.isNotEmpty()
        )
    }

    private fun List<Addon>.feedRows(): List<CatalogFeedRow> = flatMap { addon ->
        addon.catalogs
            .filter { it.isFeedEligible() }
            .map { catalog -> CatalogFeedRow(addon.id, addon.displayName, addon.baseUrl, catalog) }
    }

    /** Same rule as the home rows (HomeViewModelCatalogUtils.shouldShowOnHome) minus required extras. */
    private fun CatalogDescriptor.isFeedEligible(): Boolean =
        extra.none { it.isRequired } && extraRequired.isEmpty() && !isSearchOnlyCatalog() &&
            (!hasExplicitShowInHome || showInHome)

    private fun cinemetaRows(): List<CatalogFeedRow> = listOf(ContentType.MOVIE, ContentType.SERIES).map { type ->
        CatalogFeedRow(
            addonId = CINEMETA_ID,
            addonName = CINEMETA_NAME,
            addonBaseUrl = CINEMETA_BASE_URL,
            catalog = CatalogDescriptor(
                type = type,
                id = CINEMETA_TOP_CATALOG,
                name = CINEMETA_TOP_NAME,
                extra = listOf(CatalogExtra("skip"))
            )
        )
    }

    private fun List<List<MetaPreview>>.interleave(): List<MetaPreview> {
        val longest = maxOfOrNull { it.size } ?: 0
        return (0 until longest).flatMap { index -> mapNotNull { it.getOrNull(index) } }
    }

    private companion object {
        const val MAX_ROWS = 8
        const val MAX_FETCH_ROUNDS = 3

        // Cinemeta is a default add-on (data/local/AddonPreferences.kt getDefaultAddons).
        const val CINEMETA_BASE_URL = "https://v3-cinemeta.strem.io"
        const val CINEMETA_ID = "com.linvo.cinemeta"
        const val CINEMETA_NAME = "Cinemeta"
        const val CINEMETA_TOP_CATALOG = "top"
        const val CINEMETA_TOP_NAME = "Popular"
    }
}
