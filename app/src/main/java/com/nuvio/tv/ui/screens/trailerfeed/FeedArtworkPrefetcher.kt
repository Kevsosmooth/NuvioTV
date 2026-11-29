package com.nuvio.tv.ui.screens.trailerfeed

import android.content.Context
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.size.Scale
import com.nuvio.tv.domain.feed.session.FeedItem
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Loads feed titles' backdrops (at screen size, cropped like the slot cover) and logos into the app's
 * image cache ahead of time, so a title never opens on a black cover. Each title is fetched once.
 */
@Singleton
class FeedArtworkPrefetcher @Inject constructor(@ApplicationContext private val context: Context) {
    private val fetched = HashSet<String>()

    fun prefetch(items: List<FeedItem>) {
        val loader = SingletonImageLoader.get(context)
        val screen = context.resources.displayMetrics
        items.filter { fetched.add(it.key) }.forEach { item ->
            item.meta.backdropUrl?.let { url ->
                loader.enqueue(
                    ImageRequest.Builder(context)
                        .data(url)
                        .size(screen.widthPixels, screen.heightPixels)
                        .scale(Scale.FILL)
                        .build()
                )
            }
            item.meta.logo?.let { url -> loader.enqueue(ImageRequest.Builder(context).data(url).build()) }
        }
    }
}
