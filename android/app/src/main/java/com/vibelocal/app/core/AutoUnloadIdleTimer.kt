package com.vibelocal.app.core

import android.os.SystemClock
import com.vibelocal.app.data.AppPrefs
import com.vibelocal.app.data.VibeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Guard #4 — idle auto-unload.
 *
 * Coroutine countdown, default 300 s, configurable 60–1800 s from the UI.
 * Every chat/load interaction calls [touch].
 *
 * The countdown only runs while the app is in the background: a model
 * that unloads five minutes into a conversation is a bug, not a
 * feature — the user loads once and chats whenever. While the app is
 * in the foreground the native engine's idle timer is synced to
 * [FOREGROUND_IDLE_SECS] (86 400 s, the most the engine accepts), so
 * neither timer can fire. When the app is backgrounded the user's
 * configured timeout applies (and the native timer is synced to it as
 * a backstop), so RAM is still returned after the app is left alone.
 * [arm] after a successful load, [disarm] after an explicit unload.
 *
 * An active generation is never idle (user, 2026-12-14:
 * cropping a screenshot mid-thinking errored the reply and
 * unloaded the model): while one runs, the countdown does
 * not advance and the native timer stays at effectively
 * never, however long the thinking takes. The countdown
 * starts from when the generation ENDS, not from when the
 * message was sent.
 *
 * Cost, stated plainly: a loaded model stays resident in RAM while
 * the app is open. On a 12 GB phone with a ~1 GB model that is fine;
 * the user unloads from the sheet, and the system can still reclaim
 * memory under pressure.
 */
class AutoUnloadIdleTimer(
    private val repository: VibeRepository,
    private val scope: CoroutineScope,
    private val prefs: AppPrefs,
) {

    private val _timeoutSecs = MutableStateFlow(prefs.idleTimeoutSecs)
    val timeoutSecs: StateFlow<Int> = _timeoutSecs.asStateFlow()

    private val _armed = MutableStateFlow(false)
    val armed: StateFlow<Boolean> = _armed.asStateFlow()

    /**
     * True only after THIS timer actually unloaded a loaded model
     * for inactivity, in this process (user, 2026-12-13). This is
     * the one and only thing that arms the Zzz wake state: a fresh
     * install / fresh process starts false, and merely leaving and
     * returning to the app never sets it. Cleared when a model
     * loads again ([arm]) or is explicitly unloaded ([disarm]).
     * Never persisted — closing the app ends it with the process.
     */
    private val _idleUnloaded = MutableStateFlow(false)
    val idleUnloaded: StateFlow<Boolean> = _idleUnloaded.asStateFlow()

    private var job: Job? = null

    @Volatile
    private var lastActivity: Long = SystemClock.elapsedRealtime()

    /** True once the app is backgrounded; the countdown only runs then. */
    @Volatile
    private var inBackground = false

    /** A reply failed while away: do not sleep before the
     * user returns and sees the error / can retry. Cleared
     * on foreground, load and explicit unload. */
    @Volatile
    private var holdAfterFailure = false

    init {
        // Generation edges: starting one pins the native timer
        // at effectively-never even if the app is already
        // backgrounded; ending one is the activity the idle
        // countdown measures from, and re-arms it in the
        // background. The initial false is not an edge.
        scope.launch {
            var wasActive = false
            repository.generationActive.collect { active ->
                if (active) {
                    syncNative()
                } else if (wasActive) {
                    lastActivity = SystemClock.elapsedRealtime()
                    syncNative()
                    if (_armed.value && inBackground) restart()
                }
                wasActive = active
            }
        }
    }

    /** Syncs the native engine's idle timer to the effective timeout:
     * the user's configured value in the background, effectively never
     * while the app is in the foreground or a generation runs. */
    private fun syncNative() {
        val effective = if (
            inBackground && !repository.generationActive.value &&
            !holdAfterFailure
        ) {
            _timeoutSecs.value
        } else {
            FOREGROUND_IDLE_SECS
        }
        scope.launch { repository.setIdleTimeout(effective) }
    }

    /** The app went to the background: start the idle countdown with the
     * user's configured timeout, so RAM is returned after the app is
     * left alone. */
    fun onAppBackgrounded() {
        inBackground = true
        // The countdown measures time in the BACKGROUND: reading
        // a reply in the foreground longer than the timeout must
        // not unload the model the moment the app is left.
        lastActivity = SystemClock.elapsedRealtime()
        syncNative()
        if (_armed.value) restart()
    }

    /** The app came to the foreground: stop counting; the model stays
     * loaded while the app is open. */
    fun onAppForegrounded() {
        inBackground = false
        holdAfterFailure = false
        job?.cancel()
        job = null
        syncNative()
    }

    fun setTimeout(seconds: Int) {
        val clamped = seconds.coerceIn(AppPrefs.MIN_IDLE_TIMEOUT, AppPrefs.MAX_IDLE_TIMEOUT)
        prefs.idleTimeoutSecs = clamped
        _timeoutSecs.value = clamped
        syncNative()
        if (_armed.value) touch()
    }

    /** Start counting down (call after a model load succeeded). In the
     * foreground this only syncs the native timer — the countdown
     * itself starts when the app is backgrounded. */
    fun arm() {
        holdAfterFailure = false
        _idleUnloaded.value = false
        _armed.value = true
        lastActivity = SystemClock.elapsedRealtime()
        syncNative()
        if (inBackground) restart()
    }

    /** Stop counting (call after an explicit unload). */
    fun disarm() {
        holdAfterFailure = false
        _idleUnloaded.value = false
        _armed.value = false
        job?.cancel()
        job = null
    }

    /** Reset the countdown; call on every chat/load interaction. Only
     * restarts the countdown in the background — in the foreground
     * there is nothing counting down. */
    fun touch() {
        lastActivity = SystemClock.elapsedRealtime()
        if (_armed.value && inBackground) restart()
    }

    fun noteGenerationFailed() {
        if (inBackground) {
            holdAfterFailure = true
            job?.cancel()
            job = null
            syncNative()
        }
    }

    private fun restart() {
        job?.cancel()
        job = scope.launch {
            while (_armed.value && isActive) {
                if (repository.generationActive.value || holdAfterFailure) {
                    // Thinking is activity, however long it
                    // takes and wherever the user went
                    // meanwhile (screenshot crop included):
                    // the countdown does not advance, and the
                    // model is never unloaded under it.
                    lastActivity = SystemClock.elapsedRealtime()
                    delay(TICK_MS)
                    continue
                }
                val timeoutMs = _timeoutSecs.value * 1000L
                val elapsed = SystemClock.elapsedRealtime() - lastActivity
                val remaining = timeoutMs - elapsed
                if (remaining <= 0L) {
                    repository.setIdleTimeout(_timeoutSecs.value)
                    if (!repository.unloadModelIfIdle()) {
                        // A generation started in the race
                        // window: defer, never kill it.
                        lastActivity = SystemClock.elapsedRealtime()
                        delay(TICK_MS)
                        continue
                    }
                    _armed.value = false
                    // The model really was loaded and inactivity
                    // unloaded it: only now may the Zzz show.
                    _idleUnloaded.value = true
                    break
                }
                delay(minOf(remaining, TICK_MS))
            }
        }
    }

    companion object {
        private const val TICK_MS = 1_000L

        /** Native idle timeout while the app is in the foreground: 24 h,
         * the most the engine accepts — effectively never. */
        private const val FOREGROUND_IDLE_SECS = 86_400
    }
}