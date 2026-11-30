package com.nuvio.tv.domain.feed.rank

/**
 * Where a feed candidate came from. [priority] decides which copy survives an alias merge: the
 * copy with the stronger source signal keeps its source fields.
 */
enum class FeedSourceKind(val priority: Int) {
    MY_LIST(6),
    RELATED_TMDB(5),
    RELATED_TRAKT(5),
    RELATED_SIMKL(5),
    TMDB_TRENDING(4),
    TMDB_DISCOVER_GENRE(3),
    TMDB_DISCOVER(2),
    ADDON_CATALOG(1);

    val isRelated: Boolean
        get() = this == RELATED_TMDB || this == RELATED_TRAKT || this == RELATED_SIMKL
}

/**
 * One title the feed may show.
 *
 * [ids] are lowercase aliases (add-on id, IMDb id, `tmdb:N`); dedupe, hidden and watched checks
 * match on any overlap. [genres] are already normalised by [FeedGenreNormalizer], main genre first.
 * [genresInherited] marks related items that carry their seed's genres instead of their own, which
 * the scorer and learner count at half strength. [sourceRank] is 0-based inside a list of
 * [sourceSize] items. [voteCount], [directors], [cast] and [franchise] (a [FeedFranchise] key) are
 * known facts about the title, when a source has them; [followUpOf] names the trailer a follow-up
 * fetch found this title for.
 */
data class FeedCandidate(
    val ids: Set<String>,
    val type: String,
    val name: String,
    val genres: List<String>,
    val year: Int?,
    val rating: Float?,
    val source: FeedSourceKind,
    val sourceRank: Int,
    val sourceSize: Int,
    val seedName: String?,
    val seedStrength: Double,
    val hasTrailerIds: Boolean,
    val genresInherited: Boolean = false,
    val voteCount: Int? = null,
    val directors: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val franchise: String? = null,
    val followUpOf: String? = null
) {
    val mainGenre: String?
        get() = genres.firstOrNull()
}

enum class FeedWatchState { NONE, IN_PROGRESS, FINISHED }

enum class FeedActionKind { WATCH_NOW, MY_LIST, DETAILS, NOT_INTERESTED }

/**
 * A learning signal. Genres on [HomeFocus] may be raw; the learner normalises them. [TrailerShown]
 * fires the moment a trailer becomes current.
 */
sealed interface FeedEvent {
    data class TrailerShown(
        val candidate: FeedCandidate
    ) : FeedEvent

    data class TrailerLeft(
        val candidate: FeedCandidate,
        val watchedFraction: Double,
        val watchedMs: Long
    ) : FeedEvent

    data class Action(
        val candidate: FeedCandidate,
        val kind: FeedActionKind
    ) : FeedEvent

    data class HomeFocus(
        val genres: List<String>,
        val dwellMs: Long
    ) : FeedEvent
}

/** How a title's last showing ended, for the seen ledger. */
enum class FeedSeenOutcome { SHOWN, SKIPPED, WATCHED, FINISHED }

/** One seen-ledger entry: when the title was last shown ([atMs], epoch ms) and how that ended. */
data class FeedSeenEntry(
    val atMs: Long,
    val outcome: FeedSeenOutcome
)

/**
 * On-device taste profile, one per app profile. Immutable: every change is a copy. Only plain
 * maps, sets and primitives so the store can encode it without custom adapters.
 *
 * - [learnedGenreWeights]: normalised genre -> learned weight.
 * - [typeAffinity]: lowercase api type ("movie", "series") -> affinity in -1..+1.
 * - [eventCount]: feed events learned so far (home focus excluded).
 * - [seenAtMs]: lowercase alias -> epoch ms the trailer was last left.
 * - [hiddenIds]: lowercase aliases of "Not interested" titles.
 * - [seedGenres]: seed id -> its normalised genres, so seeds need no Meta fetch next time.
 * - [lastDecayMs]: epoch ms of the last decay pass, 0 before the first feed open.
 * - [homeFocusDay] / [homeFocusGains]: UTC epoch day and per-genre gain from home focus that day,
 *   used for the daily cap.
 * - [seenLog]: lowercase alias -> its seen-ledger entry, applied at plan time across visits.
 * - [affinity]: decayed person / franchise key (`p:`, `d:`, `f:`) -> learned affinity.
 */
data class FeedProfile(
    val learnedGenreWeights: Map<String, Double> = emptyMap(),
    val typeAffinity: Map<String, Double> = emptyMap(),
    val eventCount: Int = 0,
    val seenAtMs: Map<String, Long> = emptyMap(),
    val hiddenIds: Set<String> = emptySet(),
    val seedGenres: Map<String, List<String>> = emptyMap(),
    val lastDecayMs: Long = 0L,
    val homeFocusDay: Long = 0L,
    val homeFocusGains: Map<String, Double> = emptyMap(),
    val seenLog: Map<String, FeedSeenEntry> = emptyMap(),
    val affinity: Map<String, Double> = emptyMap()
)

enum class FeedSlotKind { RANKED, EXPLORE, PROBE }

/**
 * A candidate with its score; [slot] says which assembly rule placed it. [lastResort] marks a title
 * the seen ledger admits only to fill a short pool (finished earlier): assembly places it only
 * when no other title passes no-repeat.
 */
data class FeedScoredCandidate(
    val candidate: FeedCandidate,
    val score: Double,
    val slot: FeedSlotKind = FeedSlotKind.RANKED,
    val lastResort: Boolean = false
)
