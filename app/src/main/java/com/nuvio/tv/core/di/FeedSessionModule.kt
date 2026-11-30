package com.nuvio.tv.core.di

import com.nuvio.tv.data.feed.session.DefaultFeedFollowUpEngine
import com.nuvio.tv.data.feed.session.DefaultFeedSession
import com.nuvio.tv.data.feed.session.FeedFollowUpEngine
import com.nuvio.tv.data.feed.session.FeedItemResolver
import com.nuvio.tv.data.feed.session.MetaFeedItemResolver
import com.nuvio.tv.data.local.TrailerFeedSnapshotDataStore
import com.nuvio.tv.domain.feed.session.FeedSession
import com.nuvio.tv.domain.feed.session.FeedSnapshotStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** The trailer feed session engine. FeedSessionClock has its own @Inject constructor. */
@Module
@InstallIn(SingletonComponent::class)
abstract class FeedSessionModule {
    @Binds
    abstract fun bindFeedSession(session: DefaultFeedSession): FeedSession

    @Binds
    abstract fun bindFeedItemResolver(resolver: MetaFeedItemResolver): FeedItemResolver

    @Binds
    abstract fun bindFeedFollowUpEngine(engine: DefaultFeedFollowUpEngine): FeedFollowUpEngine

    @Binds
    abstract fun bindFeedSnapshotStore(store: TrailerFeedSnapshotDataStore): FeedSnapshotStore
}
