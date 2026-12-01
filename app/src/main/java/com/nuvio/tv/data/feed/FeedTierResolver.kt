package com.nuvio.tv.data.feed

import com.nuvio.tv.data.local.MoreLikeThisSourcePreference
import com.nuvio.tv.data.local.TraktAuthDataStore
import com.nuvio.tv.data.local.TraktSettingsDataStore
import com.nuvio.tv.data.simkl.SimklAuthRepository
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Candidate mix of one feed page of 30, per the recipe table. Every number is a cap: a source that
 * falls short spills its slots related -> discover -> catalog. Every tier takes [TRENDING_SLOTS]
 * trending slots out of what used to be its discover quota.
 */
enum class FeedTier(val related: Int, val myList: Int, val trending: Int, val discover: Int, val catalog: Int) {
    /** Cold: no local history, no tracker. */
    A_COLD(related = 0, myList = 0, trending = TRENDING_SLOTS, discover = 9, catalog = 18),

    /** Local history only: related from TMDB. */
    B_LOCAL(related = 11, myList = 4, trending = TRENDING_SLOTS, discover = 3, catalog = 9),

    /** Trakt connected. */
    C_TRAKT(related = 14, myList = 4, trending = TRENDING_SLOTS, discover = 2, catalog = 7),

    /** Simkl connected. */
    D_SIMKL(related = 14, myList = 4, trending = TRENDING_SLOTS, discover = 2, catalog = 7),

    /** Trakt and Simkl both connected. */
    E_BOTH(related = 14, myList = 4, trending = TRENDING_SLOTS, discover = 2, catalog = 7);

    val total: Int
        get() = related + myList + trending + discover + catalog
}

/** Slots of one page given to TMDB's weekly trending list in every tier. */
const val TRENDING_SLOTS = 3

/**
 * The tier of a feed session plus the related providers to try, best first; the mixer moves to the
 * next provider only when the previous one returns nothing.
 */
data class FeedTierPlan(
    val tier: FeedTier,
    val relatedOrder: List<FeedSourceKind>
)

/** Picks the feed tier from local history, tracker logins and the "More like this" preference. */
@Singleton
class FeedTierResolver @Inject constructor(
    private val traktAuthDataStore: TraktAuthDataStore,
    private val simklAuthRepository: SimklAuthRepository,
    private val traktSettingsDataStore: TraktSettingsDataStore
) {
    /** [hasLocalHistory] is true when the seed provider returned at least one seed. */
    suspend fun resolve(hasLocalHistory: Boolean): FeedTierPlan {
        val traktConnected = traktAuthDataStore.isAuthenticated.first()
        val simklConnected = simklAuthRepository.state.value.isAuthenticated
        val preference = if (traktConnected && simklConnected) {
            traktSettingsDataStore.moreLikeThisSource.first()
        } else {
            MoreLikeThisSourcePreference.TRAKT
        }
        return planFor(hasLocalHistory, traktConnected, simklConnected, preference)
    }

    companion object {
        /**
         * Pure tier rule. Without history there is nothing to relate to, so the tier is cold even
         * with a tracker connected. TMDB related stays the last resort of every tracker tier.
         */
        fun planFor(
            hasLocalHistory: Boolean,
            traktConnected: Boolean,
            simklConnected: Boolean,
            preference: MoreLikeThisSourcePreference
        ): FeedTierPlan = when {
            !hasLocalHistory -> FeedTierPlan(FeedTier.A_COLD, emptyList())
            traktConnected && simklConnected -> FeedTierPlan(FeedTier.E_BOTH, bothOrder(preference))
            traktConnected -> FeedTierPlan(
                FeedTier.C_TRAKT,
                listOf(FeedSourceKind.RELATED_TRAKT, FeedSourceKind.RELATED_TMDB)
            )
            simklConnected -> FeedTierPlan(
                FeedTier.D_SIMKL,
                listOf(FeedSourceKind.RELATED_SIMKL, FeedSourceKind.RELATED_TMDB)
            )
            else -> FeedTierPlan(FeedTier.B_LOCAL, listOf(FeedSourceKind.RELATED_TMDB))
        }

        private fun bothOrder(preference: MoreLikeThisSourcePreference): List<FeedSourceKind> = when (preference) {
            MoreLikeThisSourcePreference.TRAKT ->
                listOf(FeedSourceKind.RELATED_TRAKT, FeedSourceKind.RELATED_SIMKL, FeedSourceKind.RELATED_TMDB)
            MoreLikeThisSourcePreference.SIMKL ->
                listOf(FeedSourceKind.RELATED_SIMKL, FeedSourceKind.RELATED_TRAKT, FeedSourceKind.RELATED_TMDB)
            MoreLikeThisSourcePreference.TMDB ->
                listOf(FeedSourceKind.RELATED_TMDB, FeedSourceKind.RELATED_TRAKT, FeedSourceKind.RELATED_SIMKL)
        }
    }
}
