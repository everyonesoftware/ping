package com.everyonesoftware.ping

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

// Main-thread scope of install taps for one composition of the update panel.
internal class UpdateInstallSession(private val lifecycle: Lifecycle) : LifecycleEventObserver {
    private var closed = false
    private var pauseGeneration = 0L

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        if (event == Lifecycle.Event.ON_PAUSE) pauseGeneration++
    }

    fun <T> onTap(launch: (T) -> Unit): (T) -> Boolean {
        val generationAtTap = pauseGeneration
        val resumedAtTap = lifecycle.currentState == Lifecycle.State.RESUMED
        return { handoff ->
            // Resumed now is not enough if validation crossed a pause/resume cycle.
            if (closed || !resumedAtTap || generationAtTap != pauseGeneration ||
                lifecycle.currentState != Lifecycle.State.RESUMED
            ) false
            else {
                launch(handoff)
                true
            }
        }
    }

    fun close() {
        closed = true
        lifecycle.removeObserver(this)
    }
}
