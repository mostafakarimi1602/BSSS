package com.example.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Lifecycle-aware autosave scheduler that runs on an exact interval (default 5 minutes)
 * ONLY while the app is active in the foreground. Pauses on background and flushes dirty
 * changes immediately when transitioning out of the foreground to avoid data loss and
 * unnecessary background battery drain.
 */
class AutosaveScheduler(
    private val scope: CoroutineScope,
    private val intervalMs: Long = DEFAULT_INTERVAL_MS,
    private val isDirty: () -> Boolean,
    private val onSave: suspend () -> Unit
) {
    private var tickJob: Job? = null
    private var active: Boolean = false

    val isForegroundActive: Boolean
        get() = active

    val isScheduled: Boolean
        get() = tickJob?.isActive == true

    fun startOrResume() {
        active = true
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive && active) {
                delay(intervalMs)
                if (active && isDirty()) {
                    onSave()
                }
            }
        }
    }

    fun pauseAndFlushIfDirty() {
        active = false
        tickJob?.cancel()
        tickJob = null
        if (isDirty()) {
            scope.launch {
                onSave()
            }
        }
    }

    fun stop() {
        active = false
        tickJob?.cancel()
        tickJob = null
    }

    companion object {
        const val DEFAULT_INTERVAL_MS = 5 * 60 * 1000L // 5 minutes
    }
}
