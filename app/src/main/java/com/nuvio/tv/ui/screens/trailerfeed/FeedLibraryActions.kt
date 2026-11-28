package com.nuvio.tv.ui.screens.trailerfeed

import android.util.Log
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.ui.screens.detail.toLibraryEntryInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** My List for the feed: the default library list, keyed by the title's Meta id and type. */
class FeedLibraryActions @Inject constructor(
    private val repository: LibraryRepository
) {
    fun isInMyList(item: FeedItem): Flow<Boolean> =
        repository.isInLibrary(item.meta.id, item.meta.apiType)

    /**
     * Adds or removes [item]. Returns the toast to show, or null when nothing changed: the write
     * failed, or a tracking provider asks to confirm the removal (the feed has no confirm dialog,
     * the same as the home poster toggle).
     */
    suspend fun toggle(item: FeedItem, wasInMyList: Boolean): FeedToast? {
        val result = try {
            repository.toggleDefault(item.meta.toLibraryEntryInput(addonBaseUrl = null))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "My List toggle failed for ${item.key}", error)
            return null
        }
        if (result.requiresRemovalConfirmation) return null
        return if (wasInMyList) FeedToast.REMOVED else FeedToast.ADDED
    }

    private companion object {
        const val TAG = "FeedLibraryActions"
    }
}
