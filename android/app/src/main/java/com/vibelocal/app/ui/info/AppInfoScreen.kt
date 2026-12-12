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
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import com.vibelocal.app.ui.common.rememberReducedMotion
import com.vibelocal.app.ui.theme.VibeSpacing
import com.vibelocal.app.ui.theme.hairlineColor
import com.vibelocal.app.ui.theme.kimiMutedTextColor
import com.vibelocal.app.ui.theme.kimiSoftShadow
import com.vibelocal.app.ui.theme.kimiSoftSurfaceColor
import kotlinx.coroutines.delay

/**
 * About this app (redesigned 2026-12-12 at the user's request:
 * "put the most beautiful page and effects here; logo at top,
 * centre"). The C1A1 identity tile sits centred under a quiet
 * field of the home silver particles, ringed in liquid metal,
 * with the page cascading in below it. Everything runs
 * on-device; nothing here phones home.
 */
@Composable
fun AppInfoScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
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

    Box(modifier = modifier.fillMaxSize()) {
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
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 24.dp,
                bottom = 36.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap),
        ) {
            item {
                BackTopBar(
                    title = stringResource(R.string.info_title),
                    onBack = onBack,
                )
            }
            item {
                CascadeItem(index = 0) {
                    Hero(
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
                CascadeItem(index = 1) {
                    AboutCard {
                        SectionLabel(stringResource(R.string.info_about_title))
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.info_about),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                lineHeight = 23.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            item {
                CascadeItem(index = 2) {
                    AboutCard {
                        SectionLabel(stringResource(R.string.info_links_title))
                        Spacer(Modifier.height(4.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            AboutLinkRow(
                                iconRes = R.drawable.ic_keyline_code,
                                label = stringResource(R.string.info_link_repo),
                                onClick = { openUrl(REPO_URL) },
                            )
                            AboutLinkRow(
                                iconRes = R.drawable.ic_keyline_globe,
                                label = stringResource(R.string.info_link_hf),
                                onClick = { openUrl(HF_URL) },
                            )
                            AboutLinkRow(
                                iconRes = R.drawable.ic_keyline_cpu,
                                label = stringResource(R.string.info_link_llama),
                                onClick = { openUrl(LLAMA_URL) },
                            )
                        }
                    }
                }
            }
            item {
                CascadeItem(index = 3) {
                    AboutCard {
                        SectionLabel(stringResource(R.string.info_license_title))
                        Spacer(Modifier.height(2.dp))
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

/** Centred C1A1 tile, name, and tap-to-copy version pill. */
@Composable
private fun Hero(
    version: String,
    versionCopied: Boolean,
    onCopyVersion: () -> Unit,
) {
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
        Spacer(Modifier.height(18.dp))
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
        Spacer(Modifier.height(22.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        // Version pill: tap copies, icon swaps to a check.
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val pillScale by animateFloatAsState(
            targetValue = if (pressed) 0.96f else 1f,
            animationSpec = if (reduced) snap() else tween(160, easing = EaseOutQuint),
            label = "versionPillScale",
        )
        Surface(
            shape = CircleShape,
            color = kimiSoftSurfaceColor(),
            border = BorderStroke(0.5.dp, hairlineColor()),
            modifier = Modifier
                .scale(pillScale)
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
                    tint = kimiMutedTextColor(),
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** Soft card: hairline edge, gentle shadow, breathing padding. */
@Composable
private fun AboutCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, hairlineColor()),
        modifier = Modifier
            .fillMaxWidth()
            .then(kimiSoftShadow(shape, 3.dp)),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(VibeSpacing.cardContentGap),
        ) {
            content()
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.4.sp),
        color = kimiMutedTextColor(),
    )
}

/** Link row with icon disc and a soft press-sink. */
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
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = kimiSoftSurfaceColor(),
        border = BorderStroke(0.5.dp, hairlineColor()),
        modifier = Modifier
            .fillMaxWidth()
            .scale(rowScale)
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
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.5.dp, hairlineColor()),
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
                tint = kimiMutedTextColor(),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Staggered entrance: fade + gentle rise, one block after the
 * next. Reduced motion snaps straight to rest.
 */
@Composable
private fun CascadeItem(index: Int, content: @Composable () -> Unit) {
    val reduced = rememberReducedMotion()
    var shown by remember { mutableStateOf(reduced) }
    LaunchedEffect(Unit) {
        if (!reduced) {
            delay(index * 80L)
            shown = true
        }
    }
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = if (reduced) snap() else tween(520, easing = EaseOutQuint),
        label = "aboutCascade",
    )
    Box(
        modifier = Modifier
            .alpha(progress)
            .offset(y = ((1f - progress) * 16f).dp),
    ) {
        content()
    }
}

private const val REPO_URL = "https://github.com/ChukarAI/Vibe_Local"
private const val HF_URL = "https://huggingface.co/"
private const val LLAMA_URL = "https://github.com/ggml-org/llama.cpp"
