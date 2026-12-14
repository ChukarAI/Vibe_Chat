package com.vibelocal.app.ui.vibebench

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibelocal.app.R
import com.vibelocal.app.ui.theme.statusOkColor
import com.vibelocal.app.core.ModelFile
import com.vibelocal.app.core.makerForModel
import com.vibelocal.app.core.parseModelDisplayName
import com.vibelocal.app.core.VibeBenchResult
import com.vibelocal.app.data.VibeBenchRecord
import com.vibelocal.app.util.DeviceProfile
import com.vibelocal.app.ui.common.EmptyHint
import com.vibelocal.app.ui.common.FallbackMakerDisc
import com.vibelocal.app.ui.common.MakerDisc
import com.vibelocal.app.ui.common.rememberReducedMotion
import com.vibelocal.app.ui.common.rememberVibeGlass
import com.vibelocal.app.ui.common.vibeGlassSheen
import com.vibelocal.app.ui.common.ErrorBanner
import com.vibelocal.app.ui.common.InfoBanner
import com.vibelocal.app.ui.common.KeyValueRow
import com.vibelocal.app.ui.common.BackTopBar
import com.vibelocal.app.ui.common.SectionCard
import com.vibelocal.app.util.formatBytes
import java.text.DateFormat
import java.util.Date
import com.vibelocal.app.ui.common.VibePrimaryButton

@Composable
fun VibeBenchScreen(vm: VibeBenchViewModel, onBack: () -> Unit, onShareText: (String) -> Unit = {}) {
    val state by vm.state.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            BackTopBar(
                title = stringResource(R.string.tab_vibebench),
                onBack = onBack,
            )
        }
        item {
            SectionCard(title = stringResource(R.string.vb_pick_model)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    androidx.compose.material3.TextButton(onClick = vm::refreshModels) {
                        Icon(painter = painterResource(R.drawable.ic_keyline_refresh_cw), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.common_refresh))
                    }
                }
                if (state.models.isEmpty()) {
                    EmptyHint(stringResource(R.string.vb_no_models))
                } else {
                    ModelSelector(
                        models = state.models,
                        makers = state.makers,
                        selectedPath = state.selectedPath,
                        enabled = !state.running,
                        onSelect = vm::select,
                    )
                }
            }
        }

        item {
            SectionCard(title = stringResource(R.string.vb_budget_title)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.vibelocal.app.core.BenchmarkTier.entries.forEach { tier ->
                        FilterChip(
                            selected = state.tier == tier,
                            onClick = { vm.setTier(tier) },
                            enabled = !state.running,
                            label = {
                                Text(
                                    stringResource(
                                        when (tier) {
                                            com.vibelocal.app.core.BenchmarkTier.QUICK -> R.string.vb_tier_quick
                                            com.vibelocal.app.core.BenchmarkTier.STANDARD -> R.string.vb_tier_standard
                                            com.vibelocal.app.core.BenchmarkTier.FULL -> R.string.vb_tier_full
                                        },
                                    ),
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        )
                    }
                }
            }
        }

        item {
            VibePrimaryButton(
                onClick = vm::run,
                enabled = !state.running && state.selectedPath != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(painter = painterResource(R.drawable.ic_keyline_play), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.vb_run))
            }
        }

        if (state.running) {
            item {
                SectionCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 1.5.dp)
                        Column {
                            Text(
                                text = stringResource(R.string.vb_running),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = stringResource(R.string.vb_elapsed, state.elapsedSecs),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        state.error?.let { error ->
            item { ErrorBanner(error) }
        }

        state.result?.let { result ->
            item { ResultCard(result) }

            item {
                SectionCard(title = stringResource(R.string.vb_profile_label)) {
                    // Real device only (HF-1.3): no profile picker. The run
                    // is submitted under the device that ran it, measured
                    // from Build.
                    Text(
                        text = DeviceProfile.deviceLabel,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(R.string.vb_submit_consent),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.payloadPreview == null) {
                        state.payloadBlockReason?.let { reason ->
                            Text(
                                text = stringResource(R.string.vb_payload_blocked, reason),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    state.payloadPreview?.let { payload ->
                        var showPayload by remember { mutableStateOf(false) }
                        TextButton(onClick = { showPayload = !showPayload }) {
                            Text(
                                stringResource(
                                    if (showPayload) R.string.vb_payload_hide else R.string.vb_payload_show,
                                ),
                            )
                        }
                        if (showPayload) {
                            Text(
                                text = stringResource(R.string.vb_payload_preview),
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(text = payload, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (state.queuedCount > 0) {
                        Text(
                            text = stringResource(R.string.vb_queued, state.queuedCount),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = vm::retryQueued) {
                            Text(stringResource(R.string.vb_retry_queued))
                        }
                    }
                    TextButton(onClick = vm::resetInstallId) {
                        Text(stringResource(R.string.vb_reset_install_id))
                    }
                    VibePrimaryButton(
                        onClick = vm::submit,
                        enabled = !state.submitting && !state.submitted,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.submitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.vb_submitting))
                        } else {
                            Text(stringResource(R.string.vb_submit))
                        }
                    }
                    if (state.submitted) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_keyline_circle_check),
                                contentDescription = null,
                                tint = statusOkColor(),
                                modifier = Modifier.size(18.dp),
                            )
                            Text(stringResource(R.string.vb_submitted), color = statusOkColor())
                        }
                    }
                }
            }
        }

        if (state.result == null && !state.running && state.selectedPath == null) {
            item { InfoBanner(stringResource(R.string.vb_select_model_first)) }
        }

        state.hardwareSummary?.let { summary ->
            item {
                SectionCard(title = stringResource(R.string.vb_device_title)) {
                    Text(summary, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        if (state.history.isNotEmpty()) {
            item {
                var confirmClear by remember { mutableStateOf(false) }
                SectionCard(title = stringResource(R.string.vb_history_title)) {
                    state.history.forEach { record ->
                        HistoryRow(
                            record = record,
                            onShare = { onShareText(record.toShareText()) },
                            onDelete = { vm.deleteHistory(record.id) },
                        )
                    }
                    TextButton(onClick = { confirmClear = true }) {
                        Text(stringResource(R.string.vb_history_clear))
                    }
                    if (confirmClear) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.vb_history_clear_confirm),
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                vm.clearHistory()
                                confirmClear = false
                            }) { Text(stringResource(R.string.common_yes)) }
                            TextButton(onClick = { confirmClear = false }) {
                                Text(stringResource(R.string.common_no))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    record: VibeBenchRecord,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    // getDateTimeInstance does a locale lookup per call; up to 50
    // history rows compose together, so build the formatter once.
    val dateFormat = remember {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(record.model, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = stringResource(
                R.string.vb_history_line,
                record.decodeTps,
                record.prefillTps,
                dateFormat.format(Date(record.savedAtMs)),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onShare) { Text(stringResource(R.string.common_share)) }
            TextButton(onClick = onDelete) { Text(stringResource(R.string.common_delete)) }
        }
    }
}

/**
 * The benchmark model list, dressed like the chat model picker
 * (user, 2026-12-14): maker mark on the neutral disc, short name
 * with a maker · size · quant detail line, and the same glass
 * glider springing behind the selected row (500 ms overshoot)
 * instead of a radio button teleporting. Row bounds are measured
 * so the glider stays exact; reduced motion snaps.
 */
@Composable
private fun ModelSelector(
    models: List<ModelFile>,
    makers: Map<String, String?>,
    selectedPath: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val rowBounds = remember { mutableMapOf<String, Pair<Float, Float>>() }
    var gliderBounds by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    LaunchedEffect(selectedPath) {
        gliderBounds = selectedPath?.let { rowBounds[it] }
    }
    val gliderTarget = gliderBounds
    val glideSpec = if (reducedMotion) {
        snap<Float>()
    } else {
        tween<Float>(500, easing = CubicBezierEasing(0.37f, 1.95f, 0.66f, 0.56f))
    }
    val gliderYState = animateFloatAsState(
        targetValue = gliderTarget?.first ?: 0f,
        animationSpec = glideSpec,
        label = "benchGliderY",
    )
    val gliderHState = animateFloatAsState(
        targetValue = gliderTarget?.second ?: 0f,
        animationSpec = glideSpec,
        label = "benchGliderH",
    )
    Box {
        // Isolated so the glide recomposes only the glider.
        BenchGlider(
            visible = gliderTarget != null,
            yValue = { gliderYState.value },
            heightValue = { gliderHState.value },
        )
        Column {
            models.forEach { model ->
                ModelRow(
                    model = model,
                    maker = makers[model.path],
                    selected = model.path == selectedPath,
                    enabled = enabled,
                    onSelect = { onSelect(model.path) },
                    modifier = Modifier.onGloballyPositioned { coords ->
                        val y = coords.positionInParent().y
                        val h = coords.size.height.toFloat()
                        val prev = rowBounds[model.path]
                        if (prev == null || prev.first != y || prev.second != h) {
                            rowBounds[model.path] = y to h
                            if (model.path == selectedPath) {
                                gliderBounds = y to h
                            }
                        }
                    },
                )
            }
        }
    }
}

/** The picker's glass glider, same wash and sheen. */
@Composable
private fun BenchGlider(
    visible: Boolean,
    yValue: () -> Float,
    heightValue: () -> Float,
) {
    val gliderH = heightValue()
    if (visible && gliderH > 0f) {
        val density = LocalDensity.current
        val gliderShape = RoundedCornerShape(16.dp)
        Box(
            modifier = Modifier
                .offset { IntOffset(x = 0, y = yValue().roundToInt()) }
                .layout { measurable, constraints ->
                    val extra = 16.dp.roundToPx()
                    val placeable = measurable.measure(
                        constraints.copy(maxWidth = constraints.maxWidth + extra),
                    )
                    layout(constraints.maxWidth, placeable.height) {
                        placeable.place(-extra / 2, 0)
                    }
                }
                .fillMaxWidth()
                .height(with(density) { gliderH.toDp() })
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer
                                .copy(alpha = 0.55f),
                            MaterialTheme.colorScheme.primaryContainer
                                .copy(alpha = 0.28f),
                        ),
                    ),
                    shape = gliderShape,
                )
                .vibeGlassSheen(
                    rememberVibeGlass(
                        bodyAlphaLight = 0.9f,
                        bodyAlphaDark = 0.86f,
                    ),
                    gliderShape,
                ),
        )
    }
}

@Composable
private fun ModelRow(
    model: ModelFile,
    maker: String?,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val parsed = remember(model.name) { parseModelDisplayName(model.name) }
    val resolvedMaker = remember(maker, model.name) {
        makerForModel(maker, model.name)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onSelect,
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            )
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (resolvedMaker != null) {
            MakerDisc(maker = resolvedMaker, discSize = 38.dp, iconSize = 22.dp)
        } else {
            FallbackMakerDisc(discSize = 38.dp, iconSize = 22.dp)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = parsed.short,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.Normal,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val makerLabel = resolvedMaker?.displayName
                ?: maker?.takeIf { it.isNotBlank() && it != "null" }
            val detail = listOfNotNull(
                makerLabel,
                parsed.size,
                parsed.quant,
                formatBytes(model.sizeBytes),
            ).joinToString(" · ")
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                // Same black-accent wash guard as the picker: the
                // muted tone vanishes on the mid-grey blend.
                color = if (
                    selected &&
                    MaterialTheme.colorScheme.primaryContainer.luminance() < 0.05f &&
                    MaterialTheme.colorScheme.background.luminance() > 0.5f
                ) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ResultCard(result: VibeBenchResult) {
    SectionCard(title = stringResource(R.string.vb_results_title)) {
        Text(
            text = result.model,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        KeyValueRow(stringResource(R.string.vb_prefill), stringResource(R.string.units_tok_s, result.prefillTps))
        KeyValueRow(stringResource(R.string.vb_decode), stringResource(R.string.units_tok_s, result.decodeTps))
        KeyValueRow(stringResource(R.string.vb_ttft), stringResource(R.string.units_ms, result.ttftMs))
        KeyValueRow(stringResource(R.string.vb_peak_ram), stringResource(R.string.units_mb, result.peakRamMb))
        KeyValueRow(stringResource(R.string.vb_duration), stringResource(R.string.units_seconds, result.durationS))
        KeyValueRow(stringResource(R.string.vb_backend), result.backend)
        KeyValueRow(stringResource(R.string.vb_engine), result.engine)
        KeyValueRow(stringResource(R.string.vb_provenance), result.provenance)
    }
}