package com.nuvio.tv.core.di

import com.nuvio.tv.core.player.feed.AndroidFeedDeviceLimits
import com.nuvio.tv.domain.feed.session.FeedDeviceLimits
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class FeedContractsModule {
    @Binds
    abstract fun bindFeedDeviceLimits(limits: AndroidFeedDeviceLimits): FeedDeviceLimits
}
