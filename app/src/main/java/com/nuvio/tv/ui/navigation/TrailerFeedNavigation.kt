package com.nuvio.tv.ui.navigation

import androidx.navigation.NavController
import com.nuvio.tv.ui.screens.trailerfeed.FeedDetailTrip

/** Opens Detail for a feed title; Watch now arrives with playOnLoad so Detail starts playback. */
internal fun NavController.openFeedDetailTrip(trip: FeedDetailTrip) {
    navigate(
        Screen.Detail.createRoute(
            itemId = trip.itemId,
            itemType = trip.itemType,
            playOnLoad = trip.playOnLoad
        )
    )
}
