package com.nuvio.tv.domain.feed.rank

/**
 * The franchise key of a title, from its name alone (no network): titles of one series share a
 * key. For now no title has one.
 */
object FeedFranchise {
    fun keyOf(name: String): String? = null
}
