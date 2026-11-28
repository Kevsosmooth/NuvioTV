package com.nuvio.tv.core.player.feed

/** Hands the shared hardware decoders between the home trailer pool and the feed player. */
interface FeedDecoderGate {
    fun yieldPool()

    fun reclaimPool()
}

enum class FeedLifecyclePhase { IDLE, WARM, ACTIVE, PARKED, RELEASED }

/** What [FeedPlaybackLifecycle.activate] asks the player holder to do. */
enum class FeedActivation {
    /** No player exists: build the preload manager and player. */
    BUILD,

    /** The player was parked or warmed: show the saved window again from the saved position. */
    RESUME,

    /** Already active: only apply the new sound and caption settings. */
    REFRESH
}

/**
 * Pure IDLE / WARM / ACTIVE / PARKED / RELEASED state of the feed player. WARM means built and
 * preloading in the background without a decoder, so it never touches the pool. Every activation
 * yields the pool, even when already active, because other screens flip the pool's single flag;
 * every move out of ACTIVE reclaims it once, after the caller has freed the feed decoder.
 */
class FeedPlaybackLifecycle(private val gate: FeedDecoderGate) {
    var phase: FeedLifecyclePhase = FeedLifecyclePhase.IDLE
        private set

    fun activate(): FeedActivation {
        gate.yieldPool()
        val activation = when (phase) {
            FeedLifecyclePhase.IDLE, FeedLifecyclePhase.RELEASED -> FeedActivation.BUILD
            FeedLifecyclePhase.WARM, FeedLifecyclePhase.PARKED -> FeedActivation.RESUME
            FeedLifecyclePhase.ACTIVE -> FeedActivation.REFRESH
        }
        phase = FeedLifecyclePhase.ACTIVE
        return activation
    }

    /**
     * IDLE, RELEASED or WARM -> WARM, running [build] first when nothing is built yet. Returns false
     * (and does nothing) while the feed screen owns the player.
     */
    fun warm(build: () -> Unit): Boolean {
        when (phase) {
            FeedLifecyclePhase.ACTIVE, FeedLifecyclePhase.PARKED -> return false
            FeedLifecyclePhase.IDLE, FeedLifecyclePhase.RELEASED -> build()
            FeedLifecyclePhase.WARM -> Unit
        }
        phase = FeedLifecyclePhase.WARM
        return true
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
     * WARM, ACTIVE or PARKED -> RELEASED: runs [freePlayer]; reclaims the pool only when leaving
     * ACTIVE, since parking already gave it back and warming never took it. Returns false when there
     * was nothing to release.
     */
    fun release(freePlayer: () -> Unit): Boolean {
        val wasActive = phase == FeedLifecyclePhase.ACTIVE
        if (phase == FeedLifecyclePhase.IDLE || phase == FeedLifecyclePhase.RELEASED) return false
        phase = FeedLifecyclePhase.RELEASED
        freePlayer()
        if (wasActive) gate.reclaimPool()
        return true
    }
}
