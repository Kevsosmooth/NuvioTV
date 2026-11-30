package com.nuvio.tv.core.di

import com.nuvio.tv.data.feed.remote.SimklRelatedFeedSource
import com.nuvio.tv.data.feed.remote.TmdbDiscoverFeedSource
import com.nuvio.tv.data.feed.remote.TmdbFeedAliasResolver
import com.nuvio.tv.data.feed.remote.TmdbRelatedFeedSource
import com.nuvio.tv.data.feed.remote.TmdbTrendingFeedSource
import com.nuvio.tv.data.feed.remote.TraktRelatedFeedSource
import com.nuvio.tv.domain.feed.source.FeedAliasResolver
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Remote trailer-feed sources (TMDB, Trakt, Simkl). The set itself is declared in FeedModule. */
@Module
@InstallIn(SingletonComponent::class)
abstract class FeedRemoteModule {
    @Binds
    @IntoSet
    abstract fun bindTmdbDiscoverSource(source: TmdbDiscoverFeedSource): FeedCandidateSource

    @Binds
    @IntoSet
    abstract fun bindTmdbTrendingSource(source: TmdbTrendingFeedSource): FeedCandidateSource

    @Binds
    @IntoSet
    abstract fun bindTmdbRelatedSource(source: TmdbRelatedFeedSource): FeedCandidateSource

    @Binds
    @IntoSet
    abstract fun bindTraktRelatedSource(source: TraktRelatedFeedSource): FeedCandidateSource

    @Binds
    @IntoSet
    abstract fun bindSimklRelatedSource(source: SimklRelatedFeedSource): FeedCandidateSource

    @Binds
    abstract fun bindFeedAliasResolver(resolver: TmdbFeedAliasResolver): FeedAliasResolver
}
