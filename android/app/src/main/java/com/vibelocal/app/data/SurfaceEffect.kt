package com.vibelocal.app.data

/**
 * Floating-surface material (Settings -> Customization, user
 * 2026-12-13: two effects, switchable). GLASS is the default:
 * real backdrop blur with bevel refraction and prism fringing
 * where a backdrop exists (composer, top discs); menus, living
 * in popup windows with no backdrop, keep the frosted body.
 * FROSTED is that frosted body everywhere — near-opaque, no
 * backdrop recording, no shader — the lighter material, for
 * users who prefer it or want the CPU left to the model.
 * Stored as the enum name in [AppPrefs.surfaceEffect].
 */
enum class SurfaceEffect {
    GLASS,
    FROSTED,
}
