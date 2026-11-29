package com.nuvio.tv.core.di

import com.nuvio.tv.core.player.feed.FeedDecoderGate
import com.nuvio.tv.core.player.feed.FeedPlayback
import com.nuvio.tv.core.player.feed.FeedPlayerHolder
import com.nuvio.tv.core.player.feed.PoolFeedDecoderGate
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class FeedPlayerModule {
    @Binds
    abstract fun bindFeedPlayback(holder: FeedPlayerHolder): FeedPlayback

    @Binds
    abstract fun bindFeedDecoderGate(gate: PoolFeedDecoderGate): FeedDecoderGate
}
