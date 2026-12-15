package com.vibelocal.app.core

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Build

/**
 * Real GPU model (e.g. "Mali-G610", "Adreno (TM) 750") for the
 * My Device GPU / NPU card and System Monitor.
 *
 * Primary source is the GLES renderer string, probed with a
 * one-shot EGL context. The first version of this probe used
 * the legacy javax.microedition EGL10 binding, a single
 * RGBA8888 pbuffer config, ignored eglMakeCurrent's result,
 * ran unsynchronised (the Settings prefetch and the My Device
 * page probe concurrently, so one could terminate the display
 * under the other) and cached a failure forever — on the
 * Nothing Phone (2a) that left the card at "Not detected"
 * for the whole process (user, 2026-12-15). Now:
 *
 * - the probe is serialised on a lock and only a success is
 *   cached; a failure is retried on the next visit;
 * - it uses the native EGL14 binding and tries several
 *   context shapes (ES 3 / ES 2, pbuffer and surfaceless,
 *   RGBA8888 / RGB565 / any config), checking every result;
 * - the shared default display is left initialised (HWUI
 *   uses the same display; terminating it from here is what
 *   made concurrent probes fail);
 * - if EGL still reports nothing, the GPU that is certain
 *   for this device's SoC is used ([gpuNameForSoc]) — the
 *   GPU is part of the SoC, so MT6886 is a Mali-G610 whether
 *   or not the driver answers a probe. Unknown SoC + failed
 *   probe stays null: never an invented name.
 *
 * Call off the main thread (EGL init can take a few ms).
 */
@Volatile
private var gpuNameCache: String? = null

private val gpuProbeLock = Any()

fun readGpuRenderer(): String? {
    gpuNameCache?.let { return it }
    synchronized(gpuProbeLock) {
        gpuNameCache?.let { return it }
        val probed = runCatching { probeEglRenderer() }.getOrNull()
            // reportedSocModel(), not Build.SOC_MODEL alone:
            // on the Nothing Phone (2a) SOC_MODEL is empty and
            // HARDWARE is the board codename, so the table
            // lookup missed MT6886 entirely and this fallback
            // never fired (user, 2026-12-15).
            ?: gpuNameForSoc(
                model = reportedSocModel(),
                hardware = Build.HARDWARE,
            )
        // Only cache a real answer; a transient EGL failure
        // must not pin "Not detected" for the process.
        if (probed != null) gpuNameCache = probed
        return probed
    }
}

private data class EglAttempt(
    val clientVersion: Int,
    val surfaceless: Boolean,
    val configAttribs: IntArray,
)

private fun configAttribs(
    clientVersion: Int,
    surfaceless: Boolean,
    red: Int,
    green: Int,
    blue: Int,
    alpha: Int,
): IntArray {
    // EGL_OPENGL_ES3_BIT (0x40) is not exposed by
    // android.opengl.EGL14; the ES2 bit is.
    val renderable = if (clientVersion >= 3) {
        0x40
    } else {
        EGL14.EGL_OPENGL_ES2_BIT
    }
    val attribs = mutableListOf(
        EGL14.EGL_RENDERABLE_TYPE, renderable,
    )
    if (!surfaceless) {
        attribs += EGL14.EGL_SURFACE_TYPE
        attribs += EGL14.EGL_PBUFFER_BIT
    }
    if (red > 0) {
        attribs += EGL14.EGL_RED_SIZE; attribs += red
        attribs += EGL14.EGL_GREEN_SIZE; attribs += green
        attribs += EGL14.EGL_BLUE_SIZE; attribs += blue
        attribs += EGL14.EGL_ALPHA_SIZE; attribs += alpha
    }
    attribs += EGL14.EGL_NONE
    return attribs.toIntArray()
}

private fun probeEglRenderer(): String? {
    val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    if (display == EGL14.EGL_NO_DISPLAY) return null
    val version = IntArray(2)
    if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null
    // Deliberately no eglTerminate: the default display is a
    // process-wide singleton shared with HWUI.
    EGL14.eglBindAPI(EGL14.EGL_OPENGL_ES_API)

    val attempts = listOf(
        EglAttempt(3, false, configAttribs(3, false, 8, 8, 8, 8)),
        EglAttempt(2, false, configAttribs(2, false, 8, 8, 8, 8)),
        EglAttempt(3, true, configAttribs(3, true, 8, 8, 8, 8)),
        EglAttempt(2, true, configAttribs(2, true, 8, 8, 8, 8)),
        EglAttempt(2, false, configAttribs(2, false, 5, 6, 5, 0)),
        EglAttempt(2, false, configAttribs(2, false, 0, 0, 0, 0)),
        EglAttempt(2, true, configAttribs(2, true, 0, 0, 0, 0)),
    )
    for (attempt in attempts) {
        val renderer = runCatching { tryEglAttempt(display, attempt) }
            .getOrNull()
        if (renderer != null) return renderer
    }
    return null
}

private fun tryEglAttempt(
    display: EGLDisplay,
    attempt: EglAttempt,
): String? {
    val configs = arrayOfNulls<EGLConfig>(1)
    val numConfigs = IntArray(1)
    val chosen = EGL14.eglChooseConfig(
        display, attempt.configAttribs, 0,
        configs, 0, 1, numConfigs, 0,
    )
    if (!chosen || numConfigs[0] == 0) return null
    val config = configs[0] ?: return null

    val contextAttribs = intArrayOf(
        EGL14.EGL_CONTEXT_CLIENT_VERSION, attempt.clientVersion,
        EGL14.EGL_NONE,
    )
    val context: EGLContext = EGL14.eglCreateContext(
        display, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0,
    )
    if (context == EGL14.EGL_NO_CONTEXT) return null

    var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    try {
        if (!attempt.surfaceless) {
            val surfaceAttribs = intArrayOf(
                EGL14.EGL_WIDTH, 1,
                EGL14.EGL_HEIGHT, 1,
                EGL14.EGL_NONE,
            )
            surface = EGL14.eglCreatePbufferSurface(
                display, config, surfaceAttribs, 0,
            )
            if (surface == EGL14.EGL_NO_SURFACE) return null
        }
        val current = EGL14.eglMakeCurrent(
            display, surface, surface, context,
        )
        if (!current) return null
        return GLES20.glGetString(GLES20.GL_RENDERER)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.takeUnless { it.equals("unknown", ignoreCase = true) }
    } finally {
        EGL14.eglMakeCurrent(
            display,
            EGL14.EGL_NO_SURFACE,
            EGL14.EGL_NO_SURFACE,
            EGL14.EGL_NO_CONTEXT,
        )
        if (surface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglDestroySurface(display, surface)
        }
        EGL14.eglDestroyContext(display, context)
    }
}
