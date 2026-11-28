package com.nuvio.tv.core.player.feed

/** Hands the shared hardware decoders between the home trailer pool and the feed player. */
interface FeedDecoderGate {
    fun yieldPool()

    fun reclaimPool()
}

enum class FeedLifecyclePhase { IDLE, ACTIVE, PARKED, RELEASED }

/** What [FeedPlaybackLifecycle.activate] asks the player holder to do. */
enum class FeedActivation {
    /** No player exists: build the preload manager and player. */
    BUILD,

    /** The player was parked: show the saved window again from the saved position. */
    RESUME,

    /** Already active: only apply the new sound and caption settings. */
    REFRESH
}

/**
 * Pure IDLE / ACTIVE / PARKED / RELEASED state of the feed player. Every activation yields the pool,
 * even when already active, because other screens flip the pool's single flag; every move out of
 * ACTIVE reclaims it once, after the caller has freed the feed decoder.
 */
class FeedPlaybackLifecycle(private val gate: FeedDecoderGate) {
    var phase: FeedLifecyclePhase = FeedLifecyclePhase.IDLE
        private set

    fun activate(): FeedActivation {
        gate.yieldPool()
        val activation = when (phase) {
            FeedLifecyclePhase.IDLE, FeedLifecyclePhase.RELEASED -> FeedActivation.BUILD
            FeedLifecyclePhase.PARKED -> FeedActivation.RESUME
            FeedLifecyclePhase.ACTIVE -> FeedActivation.REFRESH
        }
        phase = FeedLifecyclePhase.ACTIVE
        return activation
    }

    /** ACTIVE -> PARKED: runs [stopPlayer], then reclaims the pool. Returns false when not active. */
    fun park(stopPlayer: () -> Unit): Boolean {
        if (phase != FeedLifecyclePhase.ACTIVE) return false
        phase = FeedLifecyclePhase.PARKED
        stopPlayer()
        gate.reclaimPool()
        return true
    }

    /**
     * ACTIVE or PARKED -> RELEASED: runs [freePlayer]; reclaims the pool only when leaving ACTIVE,
     * since parking already gave it back. Returns false when there was nothing to release.
     */
    fun release(freePlayer: () -> Unit): Boolean {
        val wasActive = phase == FeedLifecyclePhase.ACTIVE
        if (phase != FeedLifecyclePhase.ACTIVE && phase != FeedLifecyclePhase.PARKED) return false
        phase = FeedLifecyclePhase.RELEASED
        freePlayer()
        if (wasActive) gate.reclaimPool()
        return true
    }
}
