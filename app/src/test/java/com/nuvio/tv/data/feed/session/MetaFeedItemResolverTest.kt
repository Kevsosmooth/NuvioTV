package com.nuvio.tv.data.feed.session

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.trailer.TrailerPlaybackSource
import com.nuvio.tv.data.trailer.TrailerService
import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.model.MetaTrailer
import com.nuvio.tv.domain.repository.MetaRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MetaFeedItemResolverTest {
    private val metaRepository = mockk<MetaRepository>()
    private val trailerService = mockk<TrailerService>()
    private val resolver = MetaFeedItemResolver(metaRepository, trailerService)

    init {
        every { trailerService.isRateLimited() } returns false
    }

    @Test
    fun `youtube ids from meta come first and get the feed height`() = runTest {
        val candidate = feedCandidate("tt1", extraIds = setOf("tmdb:9"))
        val meta = feedTestMeta("tt1").copy(
            trailerYtIds = listOf("aaa"),
            trailers = listOf(MetaTrailer(ytId = "aaa"), MetaTrailer(ytId = "bbb"))
        )
        every { metaRepository.getCachedMeta("movie", "tt1") } returns meta
        coEvery {
            trailerService.getTrailerPlaybackSourceFromYouTubeUrl("https://www.youtube.com/watch?v=aaa", any(), any(), 720)
        } returns null
        coEvery {
            trailerService.getTrailerPlaybackSourceFromYouTubeUrl("https://www.youtube.com/watch?v=bbb", any(), any(), 720)
        } returns TrailerPlaybackSource(videoUrl = "https://v/bbb", audioUrl = "https://a/bbb", youtubeKey = "bbb")

        val item = resolver.resolve(candidate, maxHeight = 720)

        assertEquals("tt1", item?.key)
        assertEquals("https://v/bbb", item?.trailer?.videoUrl)
        assertEquals("https://a/bbb", item?.trailer?.audioUrl)
        assertEquals("bbb", item?.trailer?.youtubeKey)
        coVerify(exactly = 0) { trailerService.getTrailerPlaybackSource(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `no youtube ids falls back to tmdb lookup past the trailer gate`() = runTest {
        val candidate = feedCandidate("tt2", type = "series", year = 2021, extraIds = setOf("tmdb:42"))
        every { metaRepository.getCachedMeta("series", "tt2") } returns feedTestMeta("tt2")
        coEvery {
            trailerService.getTrailerPlaybackSource(candidate.name,"2021", "42", "series", true, 1080)
        } returns TrailerPlaybackSource(videoUrl = "https://v/tmdb")

        val item = resolver.resolve(candidate, maxHeight = 1080)

        assertEquals("https://v/tmdb", item?.trailer?.videoUrl)
        coVerify(exactly = 0) { trailerService.getTrailerPlaybackSourceFromYouTubeUrl(any(), any(), any(), any()) }
    }

    @Test
    fun `meta missing from cache is fetched by the lookup id`() = runTest {
        val candidate = feedCandidate("tmdb:7", extraIds = setOf("tt7"))
        every { metaRepository.getCachedMeta("movie", "tt7") } returns null
        every { metaRepository.getMetaFromAllAddons("movie", "tt7", null) } returns
            flowOf(NetworkResult.Loading, NetworkResult.Success(feedTestMeta("tt7").copy(trailerYtIds = listOf("ccc"))))
        coEvery { trailerService.getTrailerPlaybackSourceFromYouTubeUrl(any(), any(), any(), 720) } returns
            TrailerPlaybackSource(videoUrl = "https://v/ccc")

        val item = resolver.resolve(candidate, maxHeight = 720)

        assertEquals("tt7", item?.key)
        verify(exactly = 1) { metaRepository.getMetaFromAllAddons("movie", "tt7", null) }
    }

    @Test
    fun `the first five cast names and the directors of the meta land on the candidate`() = runTest {
        val candidate = feedCandidate("tt5")
        val meta = feedTestMeta("tt5").copy(
            trailerYtIds = listOf("ddd"),
            cast = listOf("A One", " B Two ", "", "C Three", "D Four", "E Five", "F Six"),
            director = listOf("Dana Director", " ")
        )
        every { metaRepository.getCachedMeta("movie", "tt5") } returns meta
        coEvery { trailerService.getTrailerPlaybackSourceFromYouTubeUrl(any(), any(), any(), 720) } returns
            TrailerPlaybackSource(videoUrl = "https://v/ddd")

        val item = resolver.resolve(candidate, maxHeight = 720)

        assertEquals(listOf("A One", "B Two", "C Three", "D Four", "E Five"), item?.candidate?.cast)
        assertEquals(listOf("Dana Director"), item?.candidate?.directors)
        assertEquals(candidate.ids, item?.candidate?.ids)
    }

    @Test
    fun `a meta without cast or directors keeps the facts the candidate already has`() = runTest {
        val candidate = feedCandidate("tt6").copy(cast = listOf("Known Actor"), directors = listOf("Known Director"))
        every { metaRepository.getCachedMeta("movie", "tt6") } returns feedTestMeta("tt6").copy(trailerYtIds = listOf("eee"))
        coEvery { trailerService.getTrailerPlaybackSourceFromYouTubeUrl(any(), any(), any(), 720) } returns
            TrailerPlaybackSource(videoUrl = "https://v/eee")

        val item = resolver.resolve(candidate, maxHeight = 720)

        assertEquals(listOf("Known Actor"), item?.candidate?.cast)
        assertEquals(listOf("Known Director"), item?.candidate?.directors)
    }

    @Test
    fun `no meta or no trailer means no item`() = runTest {
        val noMeta = feedCandidate("tt3")
        every { metaRepository.getCachedMeta("movie", "tt3") } returns null
        every { metaRepository.getMetaFromAllAddons("movie", "tt3", null) } returns
            flowOf(NetworkResult.Error("down"))
        assertNull(resolver.resolve(noMeta, maxHeight = 720))
        coVerify(exactly = 0) { trailerService.getTrailerPlaybackSource(any(), any(), any(), any(), any(), any()) }

        val noTrailer = feedCandidate("tt4")
        every { metaRepository.getCachedMeta("movie", "tt4") } returns feedTestMeta("tt4")
        coEvery { trailerService.getTrailerPlaybackSource(any(), any(), any(), any(), any(), any()) } returns null
        assertNull(resolver.resolve(noTrailer, maxHeight = 720))
    }
}
