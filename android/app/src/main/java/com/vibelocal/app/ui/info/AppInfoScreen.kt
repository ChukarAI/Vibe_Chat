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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibelocal.app.R
import com.vibelocal.app.ui.common.BackTopBar
import com.vibelocal.app.ui.common.EaseOutQuint
import com.vibelocal.app.ui.common.RisingParticles
import com.vibelocal.app.ui.common.liquidMetalRing
import com.vibelocal.app.ui.common.rememberLifecycleResumed
import com.vibelocal.app.ui.common.rememberReducedMotion
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.kimiSoftShadow
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.delay

// C1A1 app-icon background, reused as this page's ground so the
// About page and the launcher icon are one surface: silver
// gradient with the soft yellow blob. Dark theme deepens the
// silver to charcoal and dims the halo; text stays onSurface.
private val IconSilverLight = listOf(
    Color(0xFFEEF0F2),
    Color(0xFFD9DDE2),
    Color(0xFFB7BFC7),
)
private val IconSilverDark = listOf(
    Color(0xFF2B2F34),
    Color(0xFF1D2024),
    Color(0xFF121417),
)
private val BrandYellow = Color(0xFFFDCC02)

// Muted ink that still passes 4.5:1 on the darkest silver stop
// (#B7BFC7) — the usual muted grey does not, on this ground.
private val AboutMutedLight = Color(0xFF454D56)
private val AboutMutedDark = Color(0xFFA8B0B8)

/**
 * About this app (v2, 2026-12-12, user's words: "even more
 * beautiful; the text does not need to be in boxes; the
 * background can be the app icon's background colour and that
 * yellow halo wanders around the page; don't forget the glass
 * effect; when someone enters, the texts rise a few pixels and
 * appear, opacity 0 to 100, with a soft animation").
 *
 * So: the page ground is the C1A1 icon gradient, the yellow
 * halo drifts slowly across it, text flows on the ground with
 * hairline separators only, links and the version pill are the
 * same light glass as the menus, and every element cascades in
 * with a soft rise + fade. Everything runs on-device; nothing
 * here phones home.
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

    val ground = if (dark) IconSilverDark else IconSilverLight
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = ground,
                        start = Offset(0f, 0f),
                        end = Offset(size.width * 0.85f, size.height),
                    ),
                )
            },
    ) {
        WanderingHalo(dark = dark, modifier = Modifier.fillMaxSize())
        // Home-style silver particles behind the hero only; they
        // pause with the lifecycle inside RisingParticles and go
        // static under reduced motion.
        RisingParticles(
            active = true,
            paused = false,
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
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
                CascadeItem(index = 1) { LogoTile() }
            }
            item {
                CascadeItem(index = 2) {
                    NameAndVersion(
                        version = version,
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
                CascadeItem(index = 3) {
                    Column {
                        Spacer(Modifier.height(34.dp))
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
                CascadeItem(index = 4) {
                    Column {
                        Spacer(Modifier.height(30.dp))
                        Hairline()
                        Spacer(Modifier.height(26.dp))
                        SectionLabel(stringResource(R.string.info_links_title))
                        Spacer(Modifier.height(14.dp))
                    }
                }
            }
            item {
                CascadeItem(index = 5) {
                    AboutLinkRow(
                        iconRes = R.drawable.ic_keyline_code,
                        label = stringResource(R.string.info_link_repo),
                        onClick = { openUrl(REPO_URL) },
                    )
                }
            }
            item {
                CascadeItem(index = 6) {
                    Column {
                        Spacer(Modifier.height(10.dp))
                        AboutLinkRow(
                            iconRes = R.drawable.ic_keyline_globe,
                            label = stringResource(R.string.info_link_hf),
                            onClick = { openUrl(HF_URL) },
                        )
                    }
                }
            }
            item {
                CascadeItem(index = 7) {
                    Column {
                        Spacer(Modifier.height(10.dp))
                        AboutLinkRow(
                            iconRes = R.drawable.ic_keyline_cpu,
                            label = stringResource(R.string.info_link_llama),
                            onClick = { openUrl(LLAMA_URL) },
                        )
                    }
                }
            }
            item {
                CascadeItem(index = 8) {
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
 * The icon's yellow blob, let loose on the page: a soft radial
 * halo wandering on two slow incommensurate sine paths so it
 * never repeats an obvious loop. Pauses off-screen/background
 * with the lifecycle; static top-right (its icon home) under
 * reduced motion. A faint counter-glow keeps the far corner
 * from going flat.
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
    val haloAlpha = if (dark) 0.20f else 0.34f
    val counterAlpha = if (dark) 0.05f else 0.20f
    Canvas(modifier = modifier) {
        val t = if (reduced) 0f else timeState.floatValue
        val w = size.width
        val h = size.height
        // Starts top-right, as on the icon, then wanders.
        val cx = w * (0.66f + 0.28f * sin(t * (2f * PI.toFloat() / 30f) + 0.6f))
        val cy = h * (0.38f + 0.20f * sin(t * (2f * PI.toFloat() / 42f) - 1.1f))
        val radius = min(w, h) * 0.78f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    BrandYellow.copy(alpha = haloAlpha),
                    BrandYellow.copy(alpha = haloAlpha * 0.45f),
                    Color.Transparent,
                ),
                center = Offset(cx, cy),
                radius = radius,
            ),
            radius = radius,
            center = Offset(cx, cy),
        )
        val counter = Offset(w - cx * 0.55f, h - cy * 0.75f)
        val counterRadius = min(w, h) * 0.62f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = counterAlpha),
                    Color.Transparent,
                ),
                center = counter,
                radius = counterRadius,
            ),
            radius = counterRadius,
            center = counter,
        )
    }
}

/** Centred C1A1 tile with liquid-metal ring and slow sheen. */
@Composable
private fun LogoTile() {
    val reduced = rememberReducedMotion()
    val tileShape = RoundedCornerShape(30.dp)

    // Slow sheen sweeping the tile; static gloss when reduced.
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

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(20.dp))
        Box(
            modifier = Modifier
                .size(118.dp)
                .then(kimiSoftShadow(tileShape, 10.dp))
                .clip(tileShape)
                .drawWithContent {
                    drawContent()
                    // Diagonal light band, very light — the tile
                    // stays silver/yellow, never washed out.
                    val band = size.width * 0.55f
                    val x = sheenProgress * (size.width + band) - band
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.16f),
                                Color.Transparent,
                            ),
                            start = Offset(x, 0f),
                            end = Offset(x + band, size.height),
                        ),
                    )
                }
                .liquidMetalRing(tileShape, ringWidth = 1.75.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_background),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = stringResource(R.string.info_logo_desc),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** App name and the tap-to-copy glass version pill, centred. */
@Composable
private fun NameAndVersion(
    version: String,
    versionCopied: Boolean,
    onCopyVersion: () -> Unit,
) {
    val reduced = rememberReducedMotion()
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(22.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val pillScale by animateFloatAsState(
            targetValue = if (pressed) 0.96f else 1f,
            animationSpec = if (reduced) snap() else tween(160, easing = EaseOutQuint),
            label = "versionPillScale",
        )
        Surface(
            shape = CircleShape,
            color = glassColor(),
            border = BorderStroke(0.5.dp, glassEdgeColor()),
            modifier = Modifier
                .scale(pillScale)
                .then(kimiSoftShadow(CircleShape, 4.dp))
                .glassHighlight(CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onCopyVersion,
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (versionCopied) {
                        stringResource(R.string.info_version_copied)
                    } else {
                        stringResource(R.string.info_version, version)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.size(8.dp))
                Icon(
                    painter = painterResource(
                        if (versionCopied) {
                            R.drawable.ic_keyline_check
                        } else {
                            R.drawable.ic_keyline_copy
                        },
                    ),
                    contentDescription = stringResource(R.string.info_version_copy),
                    tint = aboutMutedColor(),
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

/**
 * Light glass, same recipe as the menus: translucent surface so
 * the gradient and wandering halo ghost through, a soft top
 * highlight, a hairline edge. More translucent than the menus
 * (they sit over chat bubbles; this sits over a known ground),
 * still opaque enough for full text contrast. No backdrop blur
 * — nothing to crash or degrade on any API level.
 */
@Composable
private fun glassColor(): Color =
    MaterialTheme.colorScheme.surface.copy(
        alpha = if (LocalVibeDark.current) 0.42f else 0.52f,
    )

@Composable
private fun glassEdgeColor(): Color =
    MaterialTheme.colorScheme.onSurface.copy(
        alpha = if (LocalVibeDark.current) 0.16f else 0.12f,
    )

@Composable
private fun Modifier.glassHighlight(shape: RoundedCornerShape): Modifier {
    val highlight = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f)
    return this.background(
        brush = Brush.verticalGradient(
            colors = listOf(highlight, Color.Transparent),
        ),
        shape = shape,
    )
}

@Composable
private fun aboutMutedColor(): Color =
    if (LocalVibeDark.current) AboutMutedDark else AboutMutedLight

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.4.sp),
        color = aboutMutedColor(),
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

/** Glass link row with icon disc and a soft press-sink. */
@Composable
private fun AboutLinkRow(iconRes: Int, label: String, onClick: () -> Unit) {
    val reduced = rememberReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val rowScale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = if (reduced) snap() else tween(160, easing = EaseOutQuint),
        label = "aboutLinkScale",
    )
    val shape = RoundedCornerShape(18.dp)
    Surface(
        shape = shape,
        color = glassColor(),
        border = BorderStroke(0.5.dp, glassEdgeColor()),
        modifier = Modifier
            .fillMaxWidth()
            .scale(rowScale)
            .then(kimiSoftShadow(shape, 4.dp))
            .glassHighlight(shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(
                    alpha = if (LocalVibeDark.current) 0.55f else 0.65f,
                ),
                border = BorderStroke(0.5.dp, glassEdgeColor()),
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Icon(
                painter = painterResource(R.drawable.ic_keyline_square_arrow_out_up_right),
                contentDescription = null,
                tint = aboutMutedColor(),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Entrance cascade: opacity 0 → 100 while rising a few dp,
 * one element after the next, soft ease-out. Reduced motion
 * snaps straight to rest. Below-fold items cascade as they
 * scroll into view.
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
