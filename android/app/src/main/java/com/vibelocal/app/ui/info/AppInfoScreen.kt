package com.vibelocal.app.ui.info

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibelocal.app.R
import com.vibelocal.app.ui.common.BackTopBar
import com.vibelocal.app.ui.common.EaseOutQuint
import com.vibelocal.app.ui.common.RisingParticles
import com.vibelocal.app.ui.common.rememberLifecycleResumed
import com.vibelocal.app.ui.common.rememberReducedMotion
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.kimiSoftShadow
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * About this app (v3, 2026-12-12, user's words: "no border
 * around the icon at all; the silver background is not good,
 * lighten it, like the app itself; remove that Vibe Local and
 * the version under it and make the VL logo bigger; for the
 * links use this style; but all backgrounds must match the app
 * theme — if the user set grey or blue, these logo backgrounds
 * become that too").
 *
 * So: the page ground is the app's own background (near-white /
 * app dark), the accent halo wanders softly across it, the VL
 * mark sits big and borderless on an accent-tinted tile (bubble
 * gradient, mark in the matching on-bubble ink so every accent,
 * BLACK included, stays readable), no name/version text under
 * it — tapping the logo copies the version, with a transient
 * caption as feedback. Links are gradient glass tiles in the
 * accent family. Text stays unboxed; entrance is the soft
 * rise + fade cascade. Everything runs on-device.
 */
@Composable
fun AppInfoScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val dark = LocalVibeDark.current
    var versionCopied by remember { mutableStateOf(false) }
    val version = remember {
        runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            val name = info.versionName ?: "?"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                "$name (${info.longVersionCode})"
            } else {
                @Suppress("DEPRECATION")
                "$name (${info.versionCode})"
            }
        }.getOrDefault("?")
    }

    LaunchedEffect(versionCopied) {
        if (versionCopied) {
            delay(2200)
            versionCopied = false
        }
    }

    fun openUrl(url: String) {
        val uri = Uri.parse(url)
        runCatching {
            CustomTabsIntent.Builder().build().launchUrl(context, uri)
        }.onFailure {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        WanderingHalo(dark = dark, modifier = Modifier.fillMaxSize())
        RisingParticles(
            active = true,
            paused = false,
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
                .align(Alignment.TopCenter),
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 24.dp,
                end = 24.dp,
                top = 24.dp,
                bottom = 40.dp,
            ),
        ) {
            item {
                CascadeItem(index = 0) {
                    BackTopBar(
                        title = stringResource(R.string.info_title),
                        onBack = onBack,
                    )
                }
            }
            item {
                CascadeItem(index = 1) {
                    LogoHero(
                        versionCopied = versionCopied,
                        onCopyVersion = {
                            clipboard.setText(
                                AnnotatedString(
                                    context.getString(R.string.info_version, version),
                                ),
                            )
                            versionCopied = true
                        },
                    )
                }
            }
            item {
                CascadeItem(index = 2) {
                    Column {
                        Spacer(Modifier.height(36.dp))
                        SectionLabel(stringResource(R.string.info_about_title))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.info_about),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                lineHeight = 24.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            item {
                CascadeItem(index = 3) {
                    Column {
                        Spacer(Modifier.height(30.dp))
                        Hairline()
                        Spacer(Modifier.height(26.dp))
                        SectionLabel(stringResource(R.string.info_links_title))
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            AboutLinkTile(
                                iconRes = R.drawable.ic_keyline_code,
                                label = stringResource(R.string.info_link_repo_short),
                                onClick = { openUrl(REPO_URL) },
                                modifier = Modifier.weight(1f),
                            )
                            AboutLinkTile(
                                iconRes = R.drawable.ic_keyline_globe,
                                label = stringResource(R.string.info_link_hf),
                                onClick = { openUrl(HF_URL) },
                                modifier = Modifier.weight(1f),
                            )
                            AboutLinkTile(
                                iconRes = R.drawable.ic_keyline_cpu,
                                label = stringResource(R.string.info_link_llama_short),
                                onClick = { openUrl(LLAMA_URL) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            item {
                CascadeItem(index = 4) {
                    Column {
                        Spacer(Modifier.height(30.dp))
                        Hairline()
                        Spacer(Modifier.height(26.dp))
                        SectionLabel(stringResource(R.string.info_license_title))
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_keyline_shield_check),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.size(10.dp))
                            Text(
                                text = stringResource(R.string.info_license),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    lineHeight = 20.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The accent halo, let loose on the page: a soft radial glow in
 * the theme accent's bubble colour wandering on two slow
 * incommensurate sine paths. Follows the user's accent (grey,
 * blue, …) instead of a fixed brand colour. Pauses with the
 * lifecycle; static under reduced motion.
 */
@Composable
private fun WanderingHalo(dark: Boolean, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val resumed = rememberLifecycleResumed()
    val timeState = remember { mutableFloatStateOf(0f) }
    val running = !reduced && resumed
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var startMs = -1L
        val base = timeState.floatValue
        while (true) {
            withFrameMillis { frameMs ->
                if (startMs < 0L) startMs = frameMs
                timeState.floatValue = base + (frameMs - startMs) / 1000f
            }
        }
    }
    val halo = MaterialTheme.colorScheme.primaryContainer
    val haloAlpha = if (dark) 0.16f else 0.42f
    Canvas(modifier = modifier) {
        val t = if (reduced) 0f else timeState.floatValue
        val w = size.width
        val h = size.height
        val cx = w * (0.66f + 0.28f * sin(t * (2f * PI.toFloat() / 30f) + 0.6f))
        val cy = h * (0.36f + 0.20f * sin(t * (2f * PI.toFloat() / 42f) - 1.1f))
        val radius = min(w, h) * 0.78f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    halo.copy(alpha = haloAlpha),
                    halo.copy(alpha = haloAlpha * 0.45f),
                    Color.Transparent,
                ),
                center = Offset(cx, cy),
                radius = radius,
            ),
            radius = radius,
            center = Offset(cx, cy),
        )
    }
}

/**
 * Big borderless VL hero on an accent tile: bubble-colour
 * gradient with a soft accent blob, no ring, no border, no
 * shadow edge. The mark takes the on-bubble ink, so it reads on
 * every accent (near-black on the pastels, near-white on BLACK).
 * Tap copies the version; a transient caption confirms it.
 */
@Composable
private fun LogoHero(versionCopied: Boolean, onCopyVersion: () -> Unit) {
    val reduced = rememberReducedMotion()
    val scheme = MaterialTheme.colorScheme
    val tileShape = RoundedCornerShape(42.dp)
    val copyDesc = stringResource(R.string.info_version_copy)

    val sheenProgress = if (reduced) {
        0.35f
    } else {
        val transition = rememberInfiniteTransition(label = "aboutSheen")
        val animated by transition.animateFloat(
            initialValue = -0.4f,
            targetValue = 1.4f,
            animationSpec = infiniteRepeatable(
                animation = tween(4200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "aboutSheenProgress",
        )
        animated
    }

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val tileScale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = if (reduced) snap() else tween(160, easing = EaseOutQuint),
        label = "aboutLogoScale",
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(26.dp))
        Box(
            modifier = Modifier
                .size(168.dp)
                .scale(tileScale)
                .clip(tileShape)
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            lerp(scheme.primaryContainer, Color.White, 0.35f),
                            scheme.primaryContainer,
                            lerp(scheme.primaryContainer, scheme.primary, 0.35f),
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(420f, 420f),
                    ),
                )
                .drawWithContent {
                    // Soft accent blob top-right, then the sheen.
                    val blobCenter = Offset(size.width * 0.82f, size.height * 0.16f)
                    val blobRadius = size.width * 0.55f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                scheme.primary.copy(alpha = 0.28f),
                                Color.Transparent,
                            ),
                            center = blobCenter,
                            radius = blobRadius,
                        ),
                        radius = blobRadius,
                        center = blobCenter,
                    )
                    drawContent()
                    val band = size.width * 0.55f
                    val x = sheenProgress * (size.width + band) - band
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                            start = Offset(x, 0f),
                            end = Offset(x + band, size.height),
                        ),
                    )
                }
                .semantics { contentDescription = copyDesc }
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onCopyVersion,
                ),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = stringResource(R.string.info_logo_desc),
                colorFilter = ColorFilter.tint(scheme.onPrimaryContainer),
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Transient copy feedback only — no standing name/version.
        val captionAlpha by animateFloatAsState(
            targetValue = if (versionCopied) 1f else 0f,
            animationSpec = if (reduced) snap() else tween(240, easing = EaseOutQuint),
            label = "aboutCopiedCaption",
        )
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.alpha(captionAlpha),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_keyline_check),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = stringResource(R.string.info_version_copied),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.4.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Hairline() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.onSurface.copy(
            alpha = if (LocalVibeDark.current) 0.14f else 0.12f,
        ),
    )
}

/**
 * Gradient glass link tile: accent gradient body, inner frosted
 * glass square holding the icon, label under the tile. Press
 * lifts and scales a touch. Colours come from the theme accent,
 * so the tiles recolour with the user's grey/blue/… choice;
 * the icon ink is onPrimary, readable on every accent.
 */
@Composable
private fun AboutLinkTile(
    iconRes: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val tileScale by animateFloatAsState(
        targetValue = if (pressed) 1.05f else 1f,
        animationSpec = if (reduced) snap() else tween(220, easing = EaseOutQuint),
        label = "aboutLinkTileScale",
    )
    val lift by animateFloatAsState(
        targetValue = if (pressed) -3f else 0f,
        animationSpec = if (reduced) snap() else tween(220, easing = EaseOutQuint),
        label = "aboutLinkTileLift",
    )
    val shape = RoundedCornerShape(20.dp)
    val innerShape = RoundedCornerShape(13.dp)
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .offset(y = lift.dp)
                .scale(tileScale)
                .then(kimiSoftShadow(shape, 6.dp))
                .clip(shape)
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            scheme.primary,
                            lerp(scheme.primary, Color.Black, 0.28f),
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(240f, 240f),
                    ),
                )
                .border(0.5.dp, Color.White.copy(alpha = 0.18f), shape)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(innerShape)
                    .background(Color.Black.copy(alpha = 0.18f))
                    .border(
                        0.5.dp,
                        scheme.onPrimary.copy(alpha = 0.35f),
                        innerShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Entrance cascade: opacity 0 → 100 while rising a few dp,
 * one element after the next, soft ease-out. Reduced motion
 * snaps straight to rest.
 */
@Composable
private fun CascadeItem(index: Int, content: @Composable () -> Unit) {
    val reduced = rememberReducedMotion()
    var shown by remember { mutableStateOf(reduced) }
    LaunchedEffect(Unit) {
        if (!reduced) {
            delay(index * 70L)
            shown = true
        }
    }
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(560, easing = EaseOutQuint),
        label = "aboutCascade",
    )
    Box(
        modifier = Modifier
            .alpha(progress)
            .offset(y = ((1f - progress) * 12f).dp),
    ) {
        content()
    }
}

private const val REPO_URL = "https://github.com/ChukarAI/Vibe_Local"
private const val HF_URL = "https://huggingface.co/"
private const val LLAMA_URL = "https://github.com/ggml-org/llama.cpp"
