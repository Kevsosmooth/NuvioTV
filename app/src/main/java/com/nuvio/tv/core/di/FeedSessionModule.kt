package com.nuvio.tv.core.di

import com.nuvio.tv.data.feed.session.DefaultFeedSession
import com.nuvio.tv.data.feed.session.FeedItemResolver
import com.nuvio.tv.data.feed.session.MetaFeedItemResolver
import com.nuvio.tv.domain.feed.session.FeedSession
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
}
