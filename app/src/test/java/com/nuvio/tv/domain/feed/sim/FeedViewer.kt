package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.rank.FeedActionKind
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import kotlin.random.Random

/** What the viewer did with one trailer: the learning events and how long it played. */
data class FeedReaction(val events: List<FeedEvent>, val watchedMs: Long) {
    val notInterested: Boolean
        get() = events.any { it is FeedEvent.Action && it.kind == FeedActionKind.NOT_INTERESTED }
}

/**
 * Persona behaviour, driven by an injected [Random]: liked trailers play past 50% (sometimes 90%+)
 * and now and then get My List or Details; everything else is skipped under 4 s; a [rejected] main
 * genre gets "Not interested" after a second or two.
 */
class FeedViewer(private val persona: FeedPersona, private val random: Random) {
    fun react(candidate: FeedCandidate, rejected: Set<String>): FeedReaction = when {
        candidate.mainGenre in rejected -> dismiss(candidate)
        persona.likes(candidate) -> enjoy(candidate)
        else -> skip(candidate)
    }

    private fun dismiss(candidate: FeedCandidate): FeedReaction = FeedReaction(
        events = listOf(FeedEvent.Action(candidate, FeedActionKind.NOT_INTERESTED)),
        watchedMs = random.nextLong(DISMISS_MIN_MS, DISMISS_MAX_MS)
    )

    private fun enjoy(candidate: FeedCandidate): FeedReaction {
        val fraction = if (random.nextDouble() < LOVE_CHANCE) {
            LOVE_FROM + random.nextDouble() * (1.0 - LOVE_FROM)
        } else {
            LIKE_FROM + random.nextDouble() * (LIKE_UNTIL - LIKE_FROM)
        }
        val watchedMs = (fraction * TRAILER_MS).toLong()
        val left = FeedEvent.TrailerLeft(candidate, fraction, watchedMs)
        val roll = random.nextDouble()
        val action = when {
            roll < MY_LIST_CHANCE -> FeedActionKind.MY_LIST
            roll < MY_LIST_CHANCE + DETAILS_CHANCE -> FeedActionKind.DETAILS
            else -> null
        }
        return FeedReaction(listOfNotNull(left, action?.let { FeedEvent.Action(candidate, it) }), watchedMs)
    }

    private fun skip(candidate: FeedCandidate): FeedReaction {
        val watchedMs = random.nextLong(SKIP_MIN_MS, SKIP_MAX_MS)
        val fraction = watchedMs.toDouble() / TRAILER_MS
        return FeedReaction(listOf(FeedEvent.TrailerLeft(candidate, fraction, watchedMs)), watchedMs)
    }

    private companion object {
        const val TRAILER_MS = 150_000L
        const val LOVE_CHANCE = 0.3
        const val LOVE_FROM = 0.9
        const val LIKE_FROM = 0.5
        const val LIKE_UNTIL = 0.89
        const val MY_LIST_CHANCE = 0.08
        const val DETAILS_CHANCE = 0.07
        const val SKIP_MIN_MS = 800L
        const val SKIP_MAX_MS = 3_800L
        const val DISMISS_MIN_MS = 1_000L
        const val DISMISS_MAX_MS = 3_000L
    }
}
