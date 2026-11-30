package com.nuvio.tv.ui.screens.trailerfeed

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The feed's self-hiding chrome: the info panel hides after [INFO_IDLE_MS] without a key (never
 * while [holdInfo] holds it, e.g. paused), the play/pause icon shows for [PLAY_ICON_MS] after a
 * press, and the progress bar stays expanded for [SEEK_EXPANDED_MS] after the last seek, adding up
 * the skip while it is open. The cast panel holds the info panel like [holdInfo]. The first idle hide also latches [TrailerFeedUiState.railHidden].
 */
internal class FeedChromeTimers(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<TrailerFeedUiState>
) {
    private var infoJob: Job? = null
    private var iconJob: Job? = null
    private var seekJob: Job? = null
    private var infoHeld = false

    fun showInfo() {
        state.update { it.copy(infoVisible = true) }
        infoJob?.cancel()
        infoJob = null
        if (infoHeld || state.value.mode == FeedMode.CAST) return
        infoJob = scope.launch {
            delay(INFO_IDLE_MS)
            state.update { it.copy(infoVisible = false, railHidden = true) }
        }
    }

    /** While [hold] the info panel stays up (reading a paused title); releasing restarts the idle timer. */
    fun holdInfo(hold: Boolean) {
        infoHeld = hold
        showInfo()
    }

    fun flashPlayIcon(icon: FeedPlayIcon) {
        state.update { it.copy(playIcon = icon) }
        iconJob?.cancel()
        iconJob = scope.launch {
            delay(PLAY_ICON_MS)
            state.update { it.copy(playIcon = null) }
        }
    }

    fun showSeek(deltaMs: Long) {
        val seconds = (deltaMs / MS_PER_SECOND).toInt()
        state.update { current ->
            val skip = (current.progress.skipSeconds ?: 0) + seconds
            current.copy(progress = current.progress.copy(expanded = true, skipSeconds = skip))
        }
        seekJob?.cancel()
        seekJob = scope.launch {
            delay(SEEK_EXPANDED_MS)
            collapseSeek()
        }
    }

    /** Stops every timer and puts the chrome back to its resting look. */
    fun reset() {
        infoJob?.cancel()
        iconJob?.cancel()
        seekJob?.cancel()
        infoJob = null
        iconJob = null
        seekJob = null
        infoHeld = false
        state.update { it.copy(infoVisible = true, playIcon = null, railHidden = false) }
        collapseSeek()
    }

    private fun collapseSeek() {
        state.update { it.copy(progress = it.progress.copy(expanded = false, skipSeconds = null)) }
    }

    companion object {
        const val INFO_IDLE_MS = 4_000L
        const val PLAY_ICON_MS = 1_000L
        const val SEEK_EXPANDED_MS = 1_500L
        private const val MS_PER_SECOND = 1_000L
    }
}
