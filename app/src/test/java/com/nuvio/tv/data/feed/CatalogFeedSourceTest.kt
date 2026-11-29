package com.nuvio.tv.data.feed

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogFeedSourceTest {
    private val catalogRepository = mockk<CatalogRepository>()
    private val layoutPreferences = mockk<LayoutPreferenceDataStore> {
        every { hideUnreleasedContent } returns flowOf(false)
    }

    /** [pages] maps catalog id -> all its items; the fake serves [pageSize] items per skip. */
    private fun source(addons: List<Addon>, pages: Map<String, List<MetaPreview>>, pageSize: Int = 50): CatalogFeedSource {
        every {
            catalogRepository.getCatalog(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } answers {
            val catalogId = arg<String>(3)
            val skip = arg<Int>(6)
            val items = pages[catalogId].orEmpty().drop(skip).take(pageSize)
            flowOf(
                NetworkResult.Loading,
                NetworkResult.Success(
                    CatalogRow(
                        addonId = arg(1),
                        addonName = arg(2),
                        addonBaseUrl = arg(0),
                        catalogId = catalogId,
                        catalogName = arg(4),
                        type = ContentType.MOVIE,
                        items = items,
                        hasMore = items.isNotEmpty(),
                        nextSkip = skip + items.size
                    )
                )
            )
        }
        val addonRepository = mockk<AddonRepository> { every { getInstalledAddons() } returns flowOf(addons) }
        return CatalogFeedSource(addonRepository, catalogRepository, layoutPreferences)
    }

    private fun ids(prefix: String, count: Int, noTrailer: Set<Int> = emptySet()) = (0 until count).map { index ->
        feedMetaPreview("$prefix$index", trailerYtIds = if (index in noTrailer) emptyList() else listOf("yt"))
    }

    @Test
    fun `rows are interleaved and items without trailer ids are skipped`() = runTest {
        val addon = feedAddon("cinemeta", listOf(feedCatalog("a"), feedCatalog("b")))
        val feed = source(listOf(addon), mapOf("a" to ids("a", 5, noTrailer = setOf(1)), "b" to ids("b", 5)))

        val page = feed.load(FeedSourceRequest(limit = 4))

        assertEquals(listOf("a0", "b0", "b1", "a2"), page.map { it.ids.single() })
        assertTrue(page.all { it.source == FeedSourceKind.ADDON_CATALOG && it.hasTrailerIds })
    }

    @Test
    fun `catalogs with required extras and disabled add-ons are not used`() = runTest {
        val addons = listOf(
            feedAddon("main", listOf(feedCatalog("ok"), feedCatalog("needsGenre", required = true))),
            feedAddon("off", listOf(feedCatalog("disabled")), enabled = false)
        )
        val feed = source(addons, mapOf("ok" to ids("ok", 5), "needsGenre" to ids("g", 5), "disabled" to ids("d", 5)))

        val page = feed.load(FeedSourceRequest(limit = 10))

        assertEquals(5, page.size)
        assertTrue(page.all { it.ids.single().startsWith("ok") })
        verify(exactly = 0) {
            catalogRepository.getCatalog(any(), any(), any(), "needsGenre", any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun `a short row is paged with skip until the limit is met`() = runTest {
        val addon = feedAddon("cinemeta", listOf(feedCatalog("top")))
        val feed = source(listOf(addon), mapOf("top" to ids("t", 10)), pageSize = 3)

        val page = feed.load(FeedSourceRequest(limit = 7))

        assertEquals((0 until 7).map { "t$it" }, page.map { it.ids.single() })
        verify { catalogRepository.getCatalog(any(), any(), any(), "top", any(), any(), 3, any(), any(), any(), any()) }
        verify { catalogRepository.getCatalog(any(), any(), any(), "top", any(), any(), 6, any(), any(), any(), any()) }
    }

    @Test
    fun `later pages skip excluded titles and reuse the fetched rows`() = runTest {
        val addon = feedAddon("cinemeta", listOf(feedCatalog("top")))
        val feed = source(listOf(addon), mapOf("top" to ids("t", 20)))
        val first = feed.load(FeedSourceRequest(limit = 5))

        val second = feed.load(
            FeedSourceRequest(limit = 5, pageIndex = 1, excludeIds = first.flatMap { it.ids }.toSet())
        )

        assertEquals((5 until 10).map { "t$it" }, second.map { it.ids.single() })
        verify(exactly = 1) {
            catalogRepository.getCatalog(any(), any(), any(), "top", any(), any(), 0, any(), any(), any(), any())
        }
    }

    @Test
    fun `Cinemeta is the floor when no installed add-on has a usable catalog`() = runTest {
        val feed = source(emptyList(), mapOf("top" to ids("c", 5)))

        val page = feed.load(FeedSourceRequest(limit = 3))

        assertEquals(3, page.size)
        verify {
            catalogRepository.getCatalog(
                "https://v3-cinemeta.strem.io", any(), any(), "top", any(), any(), any(), any(), any(), any(), any()
            )
        }
    }
}
