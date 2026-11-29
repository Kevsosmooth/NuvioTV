package com.nuvio.tv.domain.feed.rank

/**
 * The feed queue policy: after every event the queue ahead is rebuilt from the whole ranked pool,
 * so learning shows up in the very next unbuffered slot. The [pinned] head (current and buffered
 * trailers) never changes; a "Not interested" main genre is kept out of the next 5 slots after it.
 */
class FeedQueuePlanner(
    feedWeights: FeedWeights = FeedWeights.DEFAULT,
    private val assembler: FeedPageAssembler = FeedPageAssembler(feedWeights)
) {
    private val weights = feedWeights.assembly

    /**
     * [pinned] followed by a page of slots assembled from [ranked] (minus the pinned titles), with
     * [played] and [pinned] as the slots before it. [context] previous is replaced.
     */
    fun rebuild(
        ranked: List<FeedScoredCandidate>,
        played: List<FeedCandidate>,
        pinned: List<FeedScoredCandidate>,
        context: FeedAssemblyContext
    ): List<FeedScoredCandidate> {
        val pinnedIds = pinned.flatMapTo(HashSet()) { it.candidate.ids }
        val previous = played + pinned.map { it.candidate }
        val ahead = assembler.assemble(
            ranked.filterNot { it.candidate.sharesAliasWith(pinnedIds) },
            context.copy(previous = previous),
            startPosition = previous.size,
            count = weights.pageSize
        )
        return pinned + ahead
    }

    /**
     * The block for the next rebuild: a fresh one after a "Not interested" on [notInterestedGenre],
     * else [current] one slot shorter (null once used up), since one more title has left the queue.
     */
    fun nextBlock(current: FeedGenreBlock?, notInterestedGenre: String?): FeedGenreBlock? =
        notInterestedGenre?.let { FeedGenreBlock(it, weights.notInterestedBlockSlots) }
            ?: current?.let { it.copy(slots = it.slots - 1) }?.takeIf { it.slots > 0 }
}
