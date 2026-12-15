package com.vibelocal.app.core

import android.opengl.EGL14
import android.opengl.GLES20
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext

/**
 * Real GPU model from the GLES renderer string (e.g.
 * "Mali-G610", "Adreno (TM) 750"), probed once per process
 * with a one-shot EGL pbuffer context and cached — the GPU
 * does not change while the app runs. Returns null when EGL
 * cannot be initialised or reports nothing: unknown stays
 * unknown, never an invented name (the My Device GPU / NPU
 * card showed "Not detected" on a Mali phone because it only
 * ever asked about the NPU, user 2026-12-15).
 *
 * The EGL10 interface lives in javax.microedition.khronos.egl,
 * not android.opengl (there is no android.opengl.EGL10), and
 * it is obtained from EGLContext.getEGL(), not
 * android.opengl.EGLContext.getEGL() (hidden).
 * EGL_OPENGL_ES2_BIT and EGL_CONTEXT_CLIENT_VERSION are
 * EGL 1.3 bits the EGL10 binding does not declare, so they
 * come from EGL14.
 *
 * Call off the main thread (EGL init can take a few ms).
 */
@Volatile
private var gpuRendererCache: String? = null

@Volatile
private var gpuRendererProbed: Boolean = false

fun readGpuRenderer(): String? {
    if (gpuRendererProbed) return gpuRendererCache
    val probed = runCatching {
        val egl = EGLContext.getEGL() as EGL10
        val display = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (!egl.eglInitialize(display, version)) return@runCatching null
        try {
            val configAttribs = intArrayOf(
                EGL10.EGL_SURFACE_TYPE, EGL10.EGL_PBUFFER_BIT,
                EGL10.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!egl.eglChooseConfig(
                    display, configAttribs, configs, 1, numConfigs,
                ) || numConfigs[0] == 0 || configs[0] == null
            ) {
                return@runCatching null
            }
            val surfaceAttribs = intArrayOf(
                EGL10.EGL_WIDTH, 1,
                EGL10.EGL_HEIGHT, 1,
                EGL10.EGL_NONE,
            )
            val surface =
                egl.eglCreatePbufferSurface(display, configs[0], surfaceAttribs)
            val contextAttribs = intArrayOf(
                EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                EGL10.EGL_NONE,
            )
            val context = egl.eglCreateContext(
                display, configs[0], EGL10.EGL_NO_CONTEXT, contextAttribs,
            )
            if (surface == EGL10.EGL_NO_SURFACE ||
                context == EGL10.EGL_NO_CONTEXT
            ) {
                return@runCatching null
            }
            try {
                egl.eglMakeCurrent(display, surface, surface, context)
                GLES20.glGetString(GLES20.GL_RENDERER)
                    ?.takeIf { it.isNotBlank() }
            } finally {
                egl.eglMakeCurrent(
                    display,
                    EGL10.EGL_NO_SURFACE,
                    EGL10.EGL_NO_SURFACE,
                    EGL10.EGL_NO_CONTEXT,
                )
                egl.eglDestroySurface(display, surface)
                egl.eglDestroyContext(display, context)
            }
        } finally {
            egl.eglTerminate(display)
        }
    }.getOrNull()
    gpuRendererCache = probed
    gpuRendererProbed = true
    return probed
}
