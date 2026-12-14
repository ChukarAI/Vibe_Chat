package com.vibelocal.app.core

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Guard #1 — lmkd-aware memory protection.
 *
 * Polls ActivityManager.MemoryInfo every 2 seconds while the
 * app is foreground (5 s in the background with a model loaded,
 * asleep otherwise — nothing unseen may eat the model's CPU)
 * and exposes a [StateFlow]
 * the UI observes. Model loads must pass [canLoadModel]: free RAM has to cover
 * the model size plus a 512 MB safety margin, otherwise Android's low-memory
 * killer would likely terminate us mid-inference.
 *
 * Also registers ComponentCallbacks2: at a genuinely critical
 * trim (or a global onLowMemory) the loaded model is unloaded
 * via [onCriticalTrim] — which itself defers while a
 * generation is in flight, so backgrounding mid-thinking
 * (screenshot crop) never errors the reply.
 */
class LmkdMemoryGuard(
    private val context: Context,
    private val scope: CoroutineScope,
    private val appForeground: StateFlow<Boolean>,
    private val modelLoaded: StateFlow<Boolean?>,
    private val onCriticalTrim: () -> Unit,
) : ComponentCallbacks2 {

    data class MemoryState(
        val availMem: Long,
        val totalMem: Long,
        val threshold: Long,
        val lowMemory: Boolean,
    ) {
        val availMb: Long get() = availMem / (1024L * 1024L)

        fun canLoadModel(sizeBytes: Long): Boolean =
            availMem >= sizeBytes + MARGIN_BYTES
    }

    private val activityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    private val _state = MutableStateFlow(readMemoryInfo())
    val state: StateFlow<MemoryState> = _state.asStateFlow()

    private var job: Job? = null

    fun start() {
        if (job != null) return
        context.registerComponentCallbacks(this)
        job = scope.launch {
            while (isActive) {
                // Sleep until visible or guarding a loaded
                // model; refresh immediately on that edge. The
                // critical-trim callback stays registered
                // throughout — event-driven, free at rest, and
                // it is the real lmkd protection.
                combine(appForeground, modelLoaded) { fg, loaded ->
                    fg || loaded == true
                }.first { it }
                val fresh = readMemoryInfo()
                val current = _state.value
                // Publish only meaningful changes: free RAM
                // jitters constantly and every publish
                // recomposes its readers for nothing.
                if (fresh.lowMemory != current.lowMemory ||
                    kotlin.math.abs(fresh.availMem - current.availMem) >= PUBLISH_DELTA_BYTES
                ) {
                    _state.value = fresh
                }
                delay(
                    if (appForeground.value) POLL_INTERVAL_MS
                    else BACKGROUND_POLL_INTERVAL_MS,
                )
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        runCatching { context.unregisterComponentCallbacks(this) }
    }

    /** Fresh read (not the cached flow value) for load-time decisions. */
    fun canLoadModel(sizeBytes: Long): Boolean = readMemoryInfo().canLoadModel(sizeBytes)

    private fun readMemoryInfo(): MemoryState {
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        return MemoryState(
            availMem = info.availMem,
            totalMem = info.totalMem,
            threshold = info.threshold,
            lowMemory = info.lowMemory,
        )
    }

    override fun onTrimMemory(level: Int) {
        // The trim levels are NOT one scale: RUNNING_* (5/10/15)
        // describe a foreground app, UI_HIDDEN (20) fires on
        // every backgrounding, and BACKGROUND/MODERATE/COMPLETE
        // (40/60/80) describe a cached app. The old
        // `level >= RUNNING_CRITICAL` therefore unloaded the
        // model on UI_HIDDEN — i.e. the moment the user left
        // to crop a screenshot, mid-generation included. Only
        // a running-critical app or a background app first in
        // line to be killed is a real emergency.
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        ) {
            _state.value = readMemoryInfo()
            onCriticalTrim()
        }
    }

    override fun onLowMemory() {
        _state.value = readMemoryInfo()
        onCriticalTrim()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        // No-op: configuration changes do not affect memory policy.
    }

    companion object {
        /** Extra headroom required on top of the model file size. */
        const val MARGIN_BYTES = 512L * 1024L * 1024L
        private const val POLL_INTERVAL_MS = 2_000L
        private const val BACKGROUND_POLL_INTERVAL_MS = 5_000L
        private const val PUBLISH_DELTA_BYTES = 4L * 1024L * 1024L
    }
}