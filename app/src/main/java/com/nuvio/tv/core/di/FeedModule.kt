package com.nuvio.tv.core.di

import com.nuvio.tv.data.feed.CatalogFeedSource
import com.nuvio.tv.data.feed.HistoryFeedSeedProvider
import com.nuvio.tv.data.feed.LibraryFeedSource
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSeedProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dagger.multibindings.Multibinds

/**
 * Keyless trailer feed sources. The candidate source set is declared here so it exists even with no
 * remote source; FeedRemoteModule adds TMDB, Trakt and Simkl entries with @IntoSet.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class FeedModule {
    @Multibinds
    abstract fun feedCandidateSources(): Set<FeedCandidateSource>

    @Binds
    @IntoSet
    abstract fun bindCatalogFeedSource(source: CatalogFeedSource): FeedCandidateSource

    @Binds
    @IntoSet
    abstract fun bindLibraryFeedSource(source: LibraryFeedSource): FeedCandidateSource

    @Binds
    abstract fun bindFeedSeedProvider(provider: HistoryFeedSeedProvider): FeedSeedProvider
}
