package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedWeights
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import kotlin.math.floor
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Follow-up bars over [SEEDS] sessions of [PLAYS] plays per persona. Triggers are read from the
 * simulator's follow-up fetch (it runs once per FOLLOW, inside the step, before the queue rebuild),
 * skips from the viewer's rules (a title the persona does not like, without "Not interested", is
 * left in under 4 s). The asserting bars are measured on the queue snapshot right after a trigger's
 * rebuild: the 5 planned slots after the pinned head, counting a trigger only when enough related
 * titles are placeable (not played, pinned or demoted, and within the genre share cap, which
 * outranks follow-up). The same bars measured on actual plays (the
 * 5 plays after the pinned head, a play counting for the anchor of the latest trigger at least 2
 * plays before it) are reported as `SIM play-based ...` lines only, since later re-ranks and viewer
 * skips move the plays away from the plan. A failing bar means tuning FeedFollowUpWeights, never a
 * lower bar.
 */
class FeedFollowUpSimulationTest {
    private val catalog = FeedFixtureCatalog.DEFAULT
    private val relations = FeedFixtureRelations(catalog)

    @Test
    fun `every trigger with 5 unplayed related fills 3 of the next 5 with related`() {
        val failures = FeedPersona.ALL.mapNotNull { persona ->
            val sessions = (1..SEEDS).map { seed ->
                playSession(persona, seed, relations::relatedTo, relations::relatedTo, MIN_RELATED)
            }
            barFailure(persona, sessions, "related", MIN_RELATED, MIN_RELATED_IN_WINDOW, relations::relatedTo)
        }
        assertNoFailures(failures)
    }

    @Test
    fun `a fast skip of a follow-up keeps its siblings out of the next 5`() {
        val failures = FeedPersona.ALL.mapNotNull { persona ->
            val sessions = (1..SEEDS).map { seed ->
                playSession(persona, seed, relations::relatedTo, relations::relatedTo, MIN_RELATED)
            }
            val skips = sessions.map { session -> siblingsAfterSkips(session) }
            seedValues("follow-up fast skips", persona, skips.map { it.size.toDouble() })
            val siblings = seedValues("siblings in next $WINDOW after a follow-up skip", persona, skips.map { it.sum().toDouble() })
            siblings.describe().takeUnless { siblings.max == 0.0 }
        }
        assertNoFailures(failures)
    }

    @Test
    fun `keyless trigger with 2 unplayed neighbours fills 2 of the next 5 with neighbours`() {
        val failures = FeedPersona.ALL.mapNotNull { persona ->
            val sessions = (1..SEEDS).map { seed -> playSession(persona, seed, { emptyList() }, ::neighboursOf, MIN_NEIGHBOURS) }
            barFailure(persona, sessions, "neighbours", MIN_NEIGHBOURS, MIN_NEIGHBOURS, ::neighboursOf)
        }
        assertNoFailures(failures)
    }

    /**
     * Reports one bar per seed on the queue snapshot (asserting) and on actual plays (informational)
     * and returns the snapshot misses when any seed has one.
     */
    private fun barFailure(
        persona: FeedPersona,
        sessions: List<Session>,
        label: String,
        minAvailable: Int,
        minInWindow: Int,
        relatedOf: (FeedCandidate) -> List<FeedCandidate>
    ): String? {
        val played = sessions.map { session -> windowCounts(session, minAvailable, relatedOf) }
        seedValues("play-based triggers with >= $minAvailable unplayed $label", persona, played.map { it.size.toDouble() })
        seedValues("play-based $label in next $WINDOW (mean per trigger)", persona, played.map { it.averageOrZero() })
        seedValues(
            "play-based triggers with < $minInWindow $label in next $WINDOW",
            persona,
            played.map { counts -> counts.count { it < minInWindow }.toDouble() }
        )
        val planned = sessions.map { it.snapshots }
        seedValues("snapshot triggers with >= $minAvailable unplayed $label", persona, planned.map { it.size.toDouble() })
        seedValues("snapshot $label in next $WINDOW (mean per trigger)", persona, planned.map { it.averageOrZero() })
        val misses = seedValues(
            "snapshot triggers with < $minInWindow $label in next $WINDOW",
            persona,
            planned.map { counts -> counts.count { it < minInWindow }.toDouble() }
        )
        return misses.describe().takeUnless { misses.max == 0.0 }
    }

    /**
     * One session: what played, which plays got "Not interested", the plays whose FOLLOW armed a
     * boost (an anchor with a related title not yet shown; otherwise the boost in force stays), and
     * per trigger with enough unshown related titles the related count in the planned window.
     */
    private class Session(
        val persona: FeedPersona,
        val plays: List<FeedCandidate>,
        val pressed: Set<Int>,
        val triggers: List<Int>,
        val snapshots: List<Int>
    ) {
        /** Index of the latest armed trigger at least 2 plays before [play], or null. */
        fun anchorFor(play: Int): Int? = triggers.lastOrNull { it <= play - 2 }

        fun fastSkip(play: Int): Boolean = !persona.likes(plays[play]) && play !in pressed
    }

    private fun playSession(
        persona: FeedPersona,
        seed: Int,
        fetch: (FeedCandidate) -> List<FeedCandidate>,
        relatedOf: (FeedCandidate) -> List<FeedCandidate>,
        minAvailable: Int
    ): Session {
        val anchors = mutableListOf<FeedCandidate>()
        var fired: FeedCandidate? = null
        val sim = FeedSimulator(persona, seed, catalog = catalog) { anchor ->
            anchors += anchor
            fired = anchor
            fetch(anchor)
        }
        val snapshots = mutableListOf<Int>()
        repeat(PLAYS) {
            fired = null
            sim.step()
            fired?.let { anchor -> snapshotCount(sim, anchor, minAvailable, relatedOf)?.let(snapshots::add) }
        }
        val plays = sim.played.toList()
        val triggers = anchors.map { anchor -> plays.indexOfLast { it.sharesAliasWith(anchor.ids) } }
            .distinct()
            .sorted()
            .filter { trigger ->
                val shownIds = plays.take(trigger + 1).flatMapTo(HashSet()) { it.ids }
                relatedOf(plays[trigger]).any { !it.sharesAliasWith(shownIds) }
            }
        return Session(persona, plays, sim.notInterestedAt.toSet(), triggers, snapshots)
    }

    /**
     * Right after a trigger's rebuild: null when fewer than [minAvailable] of [relatedOf] the anchor
     * are placeable (neither played, pinned nor demoted, since siblings of an earlier fast-skipped
     * follow-up stay out for the session, and within the share cap), else how many of the [WINDOW]
     * planned slots after the pinned head hold one.
     */
    private fun snapshotCount(
        sim: FeedSimulator,
        anchor: FeedCandidate,
        minAvailable: Int,
        relatedOf: (FeedCandidate) -> List<FeedCandidate>
    ): Int? {
        val recent = sim.played + sim.upcoming.take(FeedSimulator.PINNED)
        val shownIds = recent.flatMapTo(HashSet()) { it.ids }
        val demoted = sim.followUpSignals.demotions.keys
        val related = relatedOf(anchor)
        val unshown = related.filterNot { it.sharesAliasWith(shownIds) || it.sharesAliasWith(demoted) }
        if (placeable(unshown, recent) < minAvailable) return null
        val relatedIds = related.flatMapTo(HashSet()) { it.ids }
        return sim.upcoming.drop(FeedSimulator.PINNED).take(WINDOW).count { it.sharesAliasWith(relatedIds) }
    }

    /**
     * How many of [titles] the genre share cap (outranks follow-up) still lets into the slots after
     * [recent]: per main genre, at most the cap minus that genre's count in the share window.
     */
    private fun placeable(titles: List<FeedCandidate>, recent: List<FeedCandidate>): Int {
        val shares = recent.takeLast(ASSEMBLY.pageSize - 1).groupingBy { it.mainGenre }.eachCount()
        val cap = floor(ASSEMBLY.maxGenreShare * ASSEMBLY.pageSize).toInt()
        return titles.groupBy { it.mainGenre }.entries.sumOf { (genre, group) ->
            if (genre == null) group.size else minOf(group.size, maxOf(0, cap - (shares[genre] ?: 0)))
        }
    }

    /**
     * For each trigger with a full window and at least [minAvailable] of [relatedOf] its anchor still
     * unplayed after the pinned head, how many of the next [WINDOW] plays count (chain counting).
     */
    private fun windowCounts(
        session: Session,
        minAvailable: Int,
        relatedOf: (FeedCandidate) -> List<FeedCandidate>
    ): List<Int> = session.triggers
        .filter { trigger -> trigger + WINDOW + 1 < session.plays.size }
        .filter { trigger ->
            val playedIds = session.plays.take(trigger + 2).flatMapTo(HashSet()) { it.ids }
            relatedOf(session.plays[trigger]).count { !it.sharesAliasWith(playedIds) } >= minAvailable
        }
        .map { trigger ->
            (trigger + 2..trigger + WINDOW + 1).count { play ->
                val anchor = session.anchorFor(play) ?: return@count false
                val ids = relatedOf(session.plays[anchor]).flatMapTo(HashSet()) { it.ids }
                session.plays[play].sharesAliasWith(ids)
            }
        }

    /**
     * For each fast skip of a title related to the anchor of the latest armed trigger before it (a
     * follow-up), how many of its siblings (the anchor's other related titles) play in the [WINDOW]
     * after the pinned head.
     */
    private fun siblingsAfterSkips(session: Session): List<Int> = session.plays.indices
        .filter { play -> session.fastSkip(play) && play + WINDOW + 1 < session.plays.size }
        .mapNotNull { skip ->
            val skipped = session.plays[skip]
            val anchor = session.triggers.lastOrNull { it < skip } ?: return@mapNotNull null
            val members = relations.relatedTo(session.plays[anchor])
            if (members.none { it.sharesAliasWith(skipped.ids) }) return@mapNotNull null
            val siblingIds = members.filterNot { it.sharesAliasWith(skipped.ids) }.flatMapTo(HashSet()) { it.ids }
            session.plays.subList(skip + 2, skip + WINDOW + 2).count { it.sharesAliasWith(siblingIds) }
        }

    /** Same main genre plus one more shared genre (fixture titles carry no franchise). */
    private fun neighboursOf(anchor: FeedCandidate): List<FeedCandidate> = catalog.titles.filter { other ->
        !other.sharesAliasWith(anchor.ids) && other.mainGenre == anchor.mainGenre &&
            anchor.genres.drop(1).any { it in other.genres.drop(1) }
    }

    private fun List<Int>.averageOrZero(): Double = if (isEmpty()) 0.0 else average()

    private fun seedValues(metric: String, persona: FeedPersona, values: List<Double>): FeedSeedValues =
        FeedSeedValues(metric, persona.name, values).report()

    private fun assertNoFailures(failures: List<String>) =
        assertTrue("follow-up simulation bar missed:\n" + failures.joinToString("\n"), failures.isEmpty())

    private companion object {
        val ASSEMBLY = FeedWeights.DEFAULT.assembly
        const val SEEDS = 20
        const val PLAYS = 60
        const val WINDOW = 5
        const val MIN_RELATED = 5
        const val MIN_RELATED_IN_WINDOW = 3
        const val MIN_NEIGHBOURS = 2
    }
}
