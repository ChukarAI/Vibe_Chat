package com.vibelocal.app.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.kimiSoftShadow

/**
 * Frosted-glass material for floating surfaces (dropdown menus,
 * composer). Technique after modern liquid-glass materials:
 * a heavily frosted, saturation-tinted body, a bright rim that
 * catches light at the top edge and falls to a hairline at the
 * bottom, and a soft diffuse shadow.
 *
 * Readability first (user, 2026-12-13: glassiness good, text
 * unreadable especially in light): a dropdown lives in its own
 * popup window, so there is no backdrop to blur behind it on
 * every API level — the frost itself must do the work. Light
 * glass is therefore 97% opaque white frost (text behind ghosts
 * at 3%, menu text at full contrast); dark glass, which already
 * read well, stays glassier at 93%. The accent pastel is mixed
 * in at a few percent for the saturated tint real frosted glass
 * picks up from its surroundings.
 *
 * The composer capsule is the one surface with a real backdrop:
 * bubbles scroll under it and (API 31+) are blurred behind it,
 * so it may run glassier — it passes lower body alphas. Menus
 * keep the near-opaque defaults above.
 */
class VibeGlass internal constructor(
    val container: Color,
    val sheen: Brush,
    val rim: Brush,
)

@Composable
fun rememberVibeGlass(
    bodyAlphaLight: Float = 0.97f,
    bodyAlphaDark: Float = 0.93f,
): VibeGlass {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalVibeDark.current
    return remember(scheme, dark, bodyAlphaLight, bodyAlphaDark) {
        val body = if (dark) {
            lerp(scheme.surface, scheme.primaryContainer, 0.06f)
                .copy(alpha = bodyAlphaDark)
        } else {
            lerp(Color.White, scheme.primaryContainer, 0.07f)
                .copy(alpha = bodyAlphaLight)
        }
        VibeGlass(
            container = body,
            sheen = Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = if (dark) 0.10f else 0.55f),
                    0.38f to Color.Transparent,
                    1f to scheme.onSurface.copy(alpha = if (dark) 0.10f else 0.04f),
                ),
            ),
            rim = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (dark) 0.28f else 0.75f),
                    scheme.onSurface.copy(alpha = if (dark) 0.16f else 0.12f),
                ),
            ),
        )
    }
}

/** Soft shadow + rim light for a glass surface of [shape]. */
@Composable
fun Modifier.vibeGlassEdge(glass: VibeGlass, shape: Shape): Modifier =
    this
        .then(kimiSoftShadow(shape, 28.dp))
        .border(width = 0.75.dp, brush = glass.rim, shape = shape)

/** Inner sheen layer: paint over the glass body, under content. */
fun Modifier.vibeGlassSheen(glass: VibeGlass, shape: Shape): Modifier =
    this.background(brush = glass.sheen, shape = shape)
