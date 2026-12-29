package com.vibelocal.app.ui.vibebench

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibelocal.app.R
import com.vibelocal.app.core.BenchmarkBackend
import com.vibelocal.app.core.BenchmarkBackendOption
import com.vibelocal.app.core.BenchmarkBackendUnavailable
import com.vibelocal.app.core.BenchmarkTier
import com.vibelocal.app.core.HYBRID_GPU_FRACTIONS
import com.vibelocal.app.core.DraftBackend
import com.vibelocal.app.core.SPECULATIVE_DRAFT_LENGTHS
import com.vibelocal.app.core.autotuneWorkloadSeconds
import com.vibelocal.app.core.benchmarkQuant
import com.vibelocal.app.core.DeviceScore
import com.vibelocal.app.core.DeviceScoreBarScale
import com.vibelocal.app.core.DeviceScoreComponent
import com.vibelocal.app.ui.common.rememberLifecycleResumed
import com.vibelocal.app.ui.theme.kimiMutedTextColor
import com.vibelocal.app.ui.theme.kimiSoftSurfaceColor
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
import com.vibelocal.app.ui.common.VibeSwitch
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
import com.vibelocal.app.ui.common.topScrollFade

@Composable
fun VibeBenchScreen(vm: VibeBenchViewModel, onBack: () -> Unit, onShareText: (String) -> Unit = {}) {
    val state by vm.state.collectAsStateWithLifecycle()

    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().topScrollFade(listState),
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
                TierSegmented(
                    tier = state.tier,
                    enabled = !state.running,
                    onTier = vm::setTier,
                )
            }
        }

        item {
            SectionCard(title = stringResource(R.string.vb_backend_title)) {
                // Plain CPU/GPU/NPU only: Auto-tune (Hybrid) and
                // Speculative moved to Settings → Performance
                // (user, 2026-12-18).
                BackendSegmented(
                    options = state.backendOptions.filter {
                        it.backend != BenchmarkBackend.HYBRID
                    },
                    backend = state.backend,
                    enabled = !state.running,
                    onBackend = vm::setBackend,
                )
                // The segment is named for the hardware (GPU);
                // the detail line names the API it runs through.
                if (state.backendOptions.any {
                        it.backend == BenchmarkBackend.VULKAN && it.available
                    }
                ) {
                    Text(
                        text = stringResource(R.string.vb_backend_gpu_detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.backendOptions
                    .filter {
                        !it.available &&
                            it.backend != BenchmarkBackend.HYBRID
                    }
                    .forEach { option ->
                        Text(
                            text = backendUnavailableText(
                                option,
                                state.selectedPath?.let { path ->
                                    benchmarkQuant(
                                        metadataQuant = state.modelQuants[path],
                                        filenameQuant = state.models
                                            .firstOrNull { it.path == path }
                                            ?.let { parseModelDisplayName(it.name).quant },
                                    )
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
            }
        }

        item {
            VibePrimaryButton(
                onClick = vm::runBenchmark,
                enabled = !state.running && state.selectedPath != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(painter = painterResource(R.drawable.ic_keyline_play), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.vb_run))
            }
        }

        item {
            SectionCard(title = stringResource(R.string.vb_sdt_title)) {
                Text(
                    text = stringResource(R.string.vb_sdt_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                VibePrimaryButton(
                    onClick = vm::runSdtSpeedTest,
                    enabled = !state.running && !state.sdtRunning,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(
                            if (state.sdtRunning) R.string.vb_sdt_running
                            else R.string.vb_sdt_run,
                        ),
                    )
                }
                state.sdtStage?.let { stage ->
                    Spacer(Modifier.height(8.dp))
                    Text(stage, style = MaterialTheme.typography.bodyMedium)
                }
                state.sdtError?.let { error ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (state.sdtResults.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    state.sdtResults.forEach { result ->
                        Text(
                            text = stringResource(
                                R.string.vb_sdt_result,
                                result.sizeLabel,
                                result.kind,
                                result.threads,
                                result.prefillTokS,
                                result.prefillStdDev,
                                result.decodeTokS,
                                result.decodeStdDev,
                                result.loadSecs,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    val comparisons = state.sdtResults
                        .groupBy { it.sizeLabel to it.threads }
                        .mapNotNull { (key, rows) ->
                            val sdt = rows.firstOrNull { it.kind == "SDT" }
                            val q4 = rows.firstOrNull { it.kind == "Q4_K_M" }
                            if (sdt != null && q4 != null && q4.decodeTokS > 0) {
                                Triple(
                                    key.first,
                                    key.second,
                                    (sdt.decodeTokS / q4.decodeTokS - 1.0) * 100.0,
                                )
                            } else {
                                null
                            }
                        }
                    comparisons.forEach { (size, threads, percent) ->
                        Text(
                            text = stringResource(
                                R.string.vb_sdt_compare,
                                size, threads, percent,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        if (state.running) {
            item { BenchmarkProgressCard(vm) }
        }

        state.error?.let { error ->
            item { ErrorBanner(error) }
        }

        if (state.resultRunType == "speed_test") {
            benchResultItems(state, vm)
        }

        if (state.result == null && !state.running && state.selectedPath == null) {
            item { InfoBanner(stringResource(R.string.vb_select_model_first)) }
        }

        // Queued (old) submissions are retryable without a current
        // result on screen — they are not part of any run shown
        // here, and delivering them marks nothing as submitted.
        if ((state.result == null || state.resultRunType != "speed_test") &&
            (state.queuedCount > 0 || (state.queuedRetryDelivered ?: 0) > 0)
        ) {
            item {
                SectionCard(title = stringResource(R.string.vb_profile_label)) {
                    QueuedSubmissions(state, vm)
                }
            }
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


/** Quant of the selected model, for backend availability text. */
private fun selectedQuant(state: VibeBenchUiState): String? =
    state.selectedPath?.let { path ->
        benchmarkQuant(
            metadataQuant = state.modelQuants[path],
            filenameQuant = state.models
                .firstOrNull { it.path == path }
                ?.let { parseModelDisplayName(it.name).quant },
        )
    }

/**
 * Auto-tune tool card (Settings → Performance, moved out of
 * Benchmark 2026-12-18): sweep GPU split + CPU threads, or the
 * Pro manual Hybrid fraction as a single run. The sweep points
 * and Fastest/Coolest cards render below it via
 * [autotunePointsItem]; Apply stays an explicit tap there.
 */
@Composable
internal fun AutotuneToolCard(
    state: VibeBenchUiState,
    vm: VibeBenchViewModel,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    val hybrid = state.backendOptions
        .firstOrNull { it.backend == BenchmarkBackend.HYBRID }
    SectionCard(
        title = stringResource(R.string.vb_backend_hybrid),
        shape = shape,
    ) {
        Text(
            text = stringResource(R.string.vb_backend_autotune_detail),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (hybrid != null && !hybrid.available) {
            Text(
                text = backendUnavailableText(hybrid, selectedQuant(state)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.proMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.vb_backend_manual_hybrid),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                VibeSwitch(
                    checked = state.manualHybrid,
                    onCheckedChange = vm::setManualHybrid,
                    enabled = !state.running,
                )
            }
            if (state.manualHybrid) {
                HybridFractionSegmented(
                    fraction = state.hybridFraction,
                    enabled = !state.running,
                    onFraction = vm::setHybridFraction,
                )
            }
        }
        VibePrimaryButton(
            onClick = vm::runAutotuneTool,
            enabled = !state.running &&
                state.selectedPath != null &&
                hybrid?.available == true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(painter = painterResource(R.drawable.ic_keyline_play), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(
                    if (state.proMode && state.manualHybrid) {
                        R.string.vb_hybrid_run
                    } else {
                        R.string.vb_autotune_run
                    },
                ),
            )
        }
    }
}

/**
 * Speculative tool card (Settings → Performance, moved out of
 * Benchmark 2026-12-18): Pro draft configuration plus the
 * main-model backend the run loads on (Hybrid = manual
 * fraction here, never the Auto-tune sweep).
 */
@Composable
internal fun SpeculativeToolCard(
    state: VibeBenchUiState,
    vm: VibeBenchViewModel,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    SectionCard(
        title = stringResource(R.string.vb_speculative_title),
        shape = shape,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    R.string.settings_speculative,
                ),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            VibeSwitch(
                checked = state.speculativeEnabled,
                onCheckedChange = vm::setSpeculativeEnabled,
                enabled = !state.running,
            )
        }
        Text(
            text = stringResource(
                R.string.vb_speculative_detail,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme
                .onSurfaceVariant,
        )
        if (state.speculativeEnabled) {
            Text(
                text = stringResource(
                    R.string.vb_speculative_draft,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            // Draft picker: every model except the
            // main one being benchmarked.
            ModelSelector(
                models = state.models.filter {
                    it.path != state.selectedPath
                },
                makers = state.makers,
                selectedPath = state.draftPath,
                enabled = !state.running,
                onSelect = vm::setDraftPath,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.vb_speculative_sweep,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                VibeSwitch(
                    checked = state.speculativeSweep,
                    onCheckedChange = vm::setSpeculativeSweep,
                    enabled = !state.running,
                )
            }
            if (state.speculativeSweep) {
                Text(
                    text = stringResource(
                        R.string.vb_speculative_sweep_detail,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme
                        .onSurfaceVariant,
                )
            } else {
                Text(
                    text = stringResource(
                        R.string.vb_speculative_length,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                SpeculativeSegmented(
                    labels = SPECULATIVE_DRAFT_LENGTHS
                        .map { it.toString() },
                    selectedIndex = SPECULATIVE_DRAFT_LENGTHS
                        .indexOf(state.draftLength)
                        .coerceAtLeast(0),
                    enabled = !state.running,
                    onSelect = { index ->
                        vm.setDraftLength(
                            SPECULATIVE_DRAFT_LENGTHS[index],
                        )
                    },
                )
            }
            Text(
                text = stringResource(
                    R.string.settings_draft_backend,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            SpeculativeSegmented(
                labels = listOf(
                    stringResource(R.string.vb_backend_cpu),
                    stringResource(R.string.vb_backend_vulkan),
                    stringResource(
                        R.string.settings_draft_backend_hybrid,
                    ),
                    stringResource(
                        R.string.settings_draft_backend_hexagon,
                    ),
                ),
                selectedIndex = DraftBackend.entries
                    .indexOf(state.draftBackend)
                    .coerceAtLeast(0),
                enabled = !state.running,
                onSelect = { index ->
                    vm.setDraftBackend(
                        DraftBackend.entries[index],
                    )
                },
            )
            Text(
                text = stringResource(
                    R.string.settings_draft_backend_hint,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme
                    .onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(R.string.vb_speculative_main_backend),
            style = MaterialTheme.typography.bodyMedium,
        )
        BackendSegmented(
            options = state.backendOptions,
            backend = state.toolBackend,
            enabled = !state.running,
            onBackend = vm::setToolBackend,
            hybridLabelRes = R.string.vb_backend_hybrid_label,
        )
        if (state.toolBackend == BenchmarkBackend.HYBRID) {
            HybridFractionSegmented(
                fraction = state.hybridFraction,
                enabled = !state.running,
                onFraction = vm::setHybridFraction,
            )
        }
        state.backendOptions
            .filter { !it.available }
            .forEach { option ->
                Text(
                    text = backendUnavailableText(
                        option,
                        selectedQuant(state),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        VibePrimaryButton(
            onClick = vm::runSpeculativeTool,
            enabled = !state.running &&
                state.selectedPath != null &&
                state.speculativeEnabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(painter = painterResource(R.drawable.ic_keyline_play), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.vb_speculative_run))
        }
    }
}

/**
 * SDT n-gram card (Settings → Performance): the auto/on/off
 * mode plus the same-prompt A/B test (off leg,
 * on leg, identical prompt and sampling) with the verify cost
 * of each leg.
 */
@Composable
internal fun SdtNgramToolCard(
    state: VibeBenchUiState,
    vm: VibeBenchViewModel,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    SectionCard(
        title = stringResource(R.string.vb_ngram_title),
        shape = shape,
    ) {
        Text(
            text = stringResource(R.string.vb_ngram_toggle),
            style = MaterialTheme.typography.bodyMedium,
        )
        SpeculativeSegmented(
            labels = listOf(
                stringResource(R.string.vb_ngram_auto),
                stringResource(R.string.vb_ngram_mode_on),
                stringResource(R.string.vb_ngram_mode_off),
            ),
            selectedIndex = when (state.sdtNgramMode) {
                "on" -> 1
                "off" -> 2
                else -> 0
            },
            enabled = !state.running && !state.ngramTestRunning &&
                !state.tucyTestRunning,
            onSelect = { index ->
                vm.setSdtNgramMode(
                    listOf("auto", "on", "off")[index],
                )
            },
        )
        Text(
            text = stringResource(R.string.vb_ngram_detail),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VibePrimaryButton(
            onClick = vm::runSdtNoDraftTest,
            enabled = !state.running && !state.ngramTestRunning &&
                !state.tucyTestRunning && state.selectedPath != null,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(painter = painterResource(R.drawable.ic_keyline_play), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.vb_sdt_no_draft_run))
        }
        VibePrimaryButton(
            onClick = vm::runFinalSamePromptTest,
            enabled = !state.running && !state.ngramTestRunning &&
                !state.tucyTestRunning && state.selectedPath != null,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(painter = painterResource(R.drawable.ic_keyline_play), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.vb_sdt_final_same_prompt_run))
        }
        state.ngramTestStage?.let { stage ->
            Text(
                text = stage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.ngramTestResults.forEach { result ->
            Text(
                text = stringResource(
                    R.string.vb_ngram_result,
                    stringResource(
                        if (result.enabled) {
                            R.string.vb_ngram_on
                        } else {
                            R.string.vb_ngram_off
                        },
                    ),
                    result.decodeTokS ?: 0.0,
                    result.prefillTokS ?: 0.0,
                    result.draftAccepted ?: 0L,
                    result.draftProposed ?: 0L,
                    result.acceptancePct ?: 0.0,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        state.ngramTestError?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/**
 * Tucy final-file loops card (Settings → Performance): loop1,
 * loop2 and loop4 on one fixed prompt, with load/prefill/decode
 * reported separately by the packaged native runner.
 */
@Composable
internal fun TucyLoopsToolCard(
    state: VibeBenchUiState,
    vm: VibeBenchViewModel,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    SectionCard(
        title = stringResource(R.string.vb_tucy_title),
        shape = shape,
    ) {
        Text(
            text = stringResource(R.string.vb_tucy_detail),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VibePrimaryButton(
            onClick = vm::runTucyLoopsTest,
            enabled = !state.running && !state.ngramTestRunning &&
                !state.tucyTestRunning,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(painter = painterResource(R.drawable.ic_keyline_play), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.vb_tucy_run))
        }
        state.tucyTestStage?.let { stage ->
            Text(
                text = stage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.tucyTestResults.forEach { result ->
            Text(
                text = stringResource(
                    R.string.vb_tucy_result,
                    result.loops,
                    result.decodeTokS,
                    result.prefillTokS,
                    result.generatedTokens,
                    result.stop,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = result.outputIds,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.tucyTestError?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** Auto-tune sweep points + Fastest/Coolest cards. */
internal fun LazyListScope.autotunePointsItem(
    state: VibeBenchUiState,
    vm: VibeBenchViewModel,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    if (state.autotunePoints.isNotEmpty()) {
        item {
            SectionCard(
                title = stringResource(R.string.vb_autotune_title),
                shape = shape,
            ) {
                state.autotunePoints.forEach { point ->
                    val pct = (point.requestedFraction * 100).roundToInt()
                    val best = state.autotuneBestKey?.let {
                        it.requestedFraction == point.requestedFraction &&
                            it.threads == point.threads &&
                            it.stage == point.stage
                    } == true
                    Text(
                        text = if (point.result != null) {
                            stringResource(
                                R.string.vb_autotune_point_threads,
                                pct,
                                point.threads,
                                point.result.prefillTps,
                                point.result.decodeTps,
                            ) + when (point.stage) {
                                // Same setup measured again in a
                                // later stage: label it, or the
                                // duplicate line reads as a bug.
                                "threads" -> " · " + stringResource(
                                    R.string.vb_autotune_point_stage_threads,
                                )
                                "sustained" -> " · " + stringResource(
                                    R.string.vb_autotune_point_stage_sustained,
                                )
                                "retry" -> " · " + stringResource(
                                    R.string.vb_autotune_point_stage_retry,
                                )
                                "retest" -> " · " + stringResource(
                                    R.string.vb_autotune_point_stage_retest,
                                )
                                else -> ""
                            } + if (best) {
                                " · " + stringResource(R.string.vb_autotune_best)
                            } else {
                                ""
                            }
                        } else {
                            stringResource(
                                R.string.vb_autotune_point_failed,
                                pct,
                                point.threads,
                                point.error ?: stringResource(
                                    R.string.vb_autotune_point_invalid,
                                ),
                            ) + when (point.stage) {
                                "retry" -> " · " + stringResource(
                                    R.string.vb_autotune_point_stage_retry,
                                )
                                "retest" -> " · " + stringResource(
                                    R.string.vb_autotune_point_stage_retest,
                                )
                                else -> ""
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (best) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    point.result?.let { r ->
                        if (r.gpuLayersOffloaded != null && r.gpuLayersTotal != null) {
                            Text(
                                text = stringResource(
                                    R.string.vb_gpu_layers_actual,
                                    r.gpuLayersOffloaded,
                                    r.gpuLayersTotal,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                state.autotuneStage?.let { stage ->
                    Text(
                        text = stage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Fastest (sustained winner) / Coolest cards,
                // each applicable as chat-load defaults by
                // explicit tap only.
                listOf(
                    Triple(state.autotuneFastest, R.string.vb_autotune_fastest, false),
                    Triple(state.autotuneCoolest, R.string.vb_autotune_coolest, true),
                ).forEach { (card, titleRes, isCoolest) ->
                    if (card?.result != null) {
                        Text(
                            text = stringResource(titleRes),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(
                                R.string.vb_autotune_setup_line,
                                (card.requestedFraction * 100).roundToInt(),
                                card.threads,
                                card.result.prefillTps,
                                card.result.decodeTps,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (!isCoolest) {
                            Text(
                                text = stringResource(
                                    R.string.vb_autotune_fastest_explanation,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                        card.result.let { r ->
                            if (r.gpuLayersOffloaded != null &&
                                r.gpuLayersTotal != null
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.vb_gpu_layers_actual,
                                        r.gpuLayersOffloaded,
                                        r.gpuLayersTotal,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                        }
                        // Thermal/sustained data behind the
                        // secondary ranking, shown on the
                        // card instead of staying implicit.
                        if (!isCoolest && card.stage == "sustained") {
                            Text(
                                text = stringResource(
                                    R.string
                                        .vb_autotune_sustained_workload,
                                    autotuneWorkloadSeconds(
                                        card.result.prefillTps,
                                        card.result.decodeTps,
                                    ),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                        Text(
                            text = stringResource(
                                R.string.vb_autotune_thermal_state,
                                stringResource(
                                    when (card.thermalRank) {
                                        0 -> R.string.vb_thermal_nominal
                                        1 -> R.string.vb_thermal_fair
                                        2 -> R.string.vb_thermal_serious
                                        else ->
                                            R.string.vb_thermal_critical
                                    },
                                ),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                        card.tempRiseC?.let { rise ->
                            Text(
                                text = stringResource(
                                    if (card.stage == "sustained") {
                                        R.string
                                            .vb_autotune_temp_rise_sustained
                                    } else {
                                        R.string.vb_autotune_temp_rise
                                    },
                                    rise,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                        val applied = state.autotuneApplied ==
                            if (isCoolest) "coolest" else "fastest"
                        TextButton(
                            onClick = { vm.applyAutotuneDefaults(isCoolest) },
                            enabled = !state.running && !applied,
                        ) {
                            Text(
                                stringResource(
                                    if (applied) {
                                        R.string.vb_autotune_applied
                                    } else {
                                        R.string.vb_autotune_apply
                                    },
                                ),
                            )
                        }
                    }
                }
                state.autotuneNote?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Speculative sweep points. */
internal fun LazyListScope.speculativePointsItem(
    state: VibeBenchUiState,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    if (state.speculativePoints.isNotEmpty() ||
        state.speculativeStage != null
    ) {
        item {
            SectionCard(
                title = stringResource(R.string.vb_speculative_title),
                shape = shape,
            ) {
                state.speculativePoints.forEach { point ->
                    val best =
                        state.speculativeBestLength == point.draftMax
                    Text(
                        text = if (point.result != null) {
                            stringResource(
                                R.string.vb_speculative_point,
                                point.draftMax,
                                point.result.prefillTps,
                                point.result.decodeTps,
                            ) + if (best) {
                                " · " + stringResource(
                                    R.string.vb_autotune_best,
                                )
                            } else {
                                ""
                            }
                        } else {
                            stringResource(
                                R.string.vb_speculative_point_failed,
                                point.draftMax,
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (best) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
                state.speculativeStage?.let { stage ->
                    Text(
                        text = stage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                }
                state.speculativeNote?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Measured result + server score + manual submission, shared
 * by Benchmark (plain runs) and Settings → Performance
 * (Auto-tune/Speculative runs); each surface shows only its
 * own result via `resultRunType`.
 */
internal fun LazyListScope.benchResultItems(
    state: VibeBenchUiState,
    vm: VibeBenchViewModel,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    state.result?.let { result ->
        item { ResultCard(result) }

        // Server-computed Device Score, shown only after the
        // server accepts the submission and returns one. A
        // queued/offline run shows no score (never estimated).
        state.deviceScore?.let { score ->
            item { DeviceScoreCard(score, result) }
        }

        item {
            SectionCard(
                title = stringResource(R.string.vb_profile_label),
                shape = shape,
            ) {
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
                QueuedSubmissions(state, vm)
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
                if (state.submitted && state.deviceScore == null) {
                    Text(
                        text = stringResource(R.string.vb_device_score_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
}

/**
 * Offline queue note + explicit retry. Delivered queued runs are
 * reported as exactly that — never as the current run submitted,
 * and never with their score under the current result.
 */
@Composable
private fun QueuedSubmissions(state: VibeBenchUiState, vm: VibeBenchViewModel) {
    if (state.queuedCount > 0) {
        Text(
            text = stringResource(R.string.vb_queued, state.queuedCount),
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onClick = vm::retryQueued) {
            Text(stringResource(R.string.vb_retry_queued))
        }
    }
    state.queuedRetryDelivered?.takeIf { it > 0 }?.let { delivered ->
        Text(
            text = stringResource(R.string.vb_queued_delivered, delivered),
            style = MaterialTheme.typography.bodySmall,
            color = statusOkColor(),
        )
    }
}

/**
 * Lightweight run progress (user, 2026-12-16): a segmented bar
 * that simply fills from 0 toward 100 over the tier budget —
 * no constantly travelling window. The fraction is capped just
 * below full in the ViewModel until the engine returns, since
 * model load time sits on top of the budget. Fill starts at
 * the start edge (right in RTL). Deliberately no animation
 * loop — the ViewModel steps the value every two seconds and
 * only this card recomposes; one Canvas draw of 28 rounded
 * segments is the whole cost, so measuring the model is not
 * competing with its own progress UI for CPU.
 */
@Composable
internal fun BenchmarkProgressCard(vm: VibeBenchViewModel) {
    val progress by vm.progress.collectAsStateWithLifecycle()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val filled = MaterialTheme.colorScheme.primary
    val track = kimiSoftSurfaceColor()
    SectionCard {
        Text(
            text = stringResource(R.string.vb_running),
            style = MaterialTheme.typography.titleMedium,
        )
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = progress,
                        range = 0f..1f,
                    )
                },
        ) {
            val segments = 28
            val gap = 3.dp.toPx()
            val segmentWidth = (size.width - gap * (segments - 1)) / segments
            val litCount = (progress * segments).roundToInt()
                .coerceIn(0, segments)
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            for (i in 0 until segments) {
                // i counts from the start edge (right in RTL).
                val physical = if (rtl) segments - 1 - i else i
                drawRoundRect(
                    color = if (i < litCount) filled else track,
                    topLeft = Offset(physical * (segmentWidth + gap), 0f),
                    size = Size(segmentWidth, size.height),
                    cornerRadius = radius,
                )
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
internal fun ModelSelector(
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
                        // Same tempered dark wash as the picker
                        // glider: 0.55 pastel over the dark card
                        // is a mid-tone no text colour reads on
                        // (muted 1.12:1, white 3.02:1 on ICE);
                        // 0.36 -> 0.20 keeps white >= 4.85:1.
                        colors = if (
                            MaterialTheme.colorScheme.background
                                .luminance() < 0.5f
                        ) {
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer
                                    .copy(alpha = 0.36f),
                                MaterialTheme.colorScheme.primaryContainer
                                    .copy(alpha = 0.20f),
                            )
                        } else {
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer
                                    .copy(alpha = 0.55f),
                                MaterialTheme.colorScheme.primaryContainer
                                    .copy(alpha = 0.28f),
                            )
                        },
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
                // Same rule as the picker: the muted tone fails
                // on the selected wash in every theme (dark ICE
                // 1.12:1), so selected detail is full
                // on-surface; unselected keeps the variant tone.
                color = if (selected) {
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

/**
 * AnTuTu-style score card: one big server number under a title
 * that follows score_kind — Device Score only for the locked
 * reference config, Run Score for a single model/quant — plus
 * the server's speed label, the component breakdown with
 * fixed-anchor bars, and the raw measured numbers underneath.
 * Score version stays small print. Nothing here is computed in
 * the app — components/labels are the server's, raw rows fall
 * back to this run's own measured result only.
 */
@Composable
private fun DeviceScoreCard(score: DeviceScore, result: VibeBenchResult) {
    SectionCard(
        title = stringResource(
            when {
                score.isDeviceKind -> R.string.vb_device_score
                score.isRunKind -> R.string.vb_run_score
                else -> R.string.vb_speed_score
            },
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = score.formattedScore,
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 56.sp,
                    fontWeight = FontWeight.Normal,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            score.speedLabel?.let { ScoreChip(it) }
            when {
                score.isDeviceKind -> Text(
                    text = stringResource(R.string.vb_device_score_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                score.isRunKind -> Text(
                    text = stringResource(R.string.vb_run_score_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            // Only when the server stated a version; never "v1"
            // invented for a score that arrived without one.
            score.versionLabel?.let { versionLabel ->
                Text(
                    text = versionLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (score.components.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.vb_score_components),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            score.components.forEach { component ->
                ScoreComponentRow(component)
            }
        }
        val rawRows = score.raw.ifEmpty {
            // The server sent no raw block: show this run's own
            // measured numbers (already in the result card), never
            // a derived estimate.
            listOf(
                DeviceScoreComponent("decode", "Decode", null, result.decodeTps, "tok/s"),
                DeviceScoreComponent("prefill", "Prefill", null, result.prefillTps, "tok/s"),
                DeviceScoreComponent("ttft", "Time to first token", null, result.ttftMs, "ms"),
                DeviceScoreComponent("peak_ram", "Peak RAM", null, result.peakRamMb.toDouble(), "MB"),
            )
        }
        if (rawRows.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.vb_score_raw),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            rawRows.forEach { raw ->
                KeyValueRow(componentLabel(raw), formatRaw(raw))
            }
        }
    }
}

@Composable
private fun ScoreChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1,
        )
    }
}

/**
 * Localised label for a known score component key; unknown
 * server keys keep the server's own label.
 */
@Composable
private fun componentLabel(component: DeviceScoreComponent): String =
    when (component.key.trim().lowercase()) {
        "decode", "decode_tok_s", "tg", "tg_tok_s", "generation" ->
            stringResource(R.string.vb_decode)
        "prefill", "prefill_tok_s", "pp", "pp_tok_s", "prompt" ->
            stringResource(R.string.vb_prefill)
        "ttft", "ttft_ms", "latency", "first_token" ->
            stringResource(R.string.vb_ttft)
        "peak_ram", "peak_ram_mb" ->
            stringResource(R.string.vb_peak_ram)
        "memory", "ram" ->
            stringResource(R.string.vb_memory)
        "sustained", "thermal", "stability" ->
            stringResource(R.string.vb_sustained)
        else -> component.label
    }

@Composable
private fun ScoreComponentRow(component: DeviceScoreComponent) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = componentLabel(component),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            component.rawValue?.let {
                Text(
                    text = formatRaw(component),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(12.dp))
            }
            component.score?.let {
                Text(
                    text = stringResource(
                        R.string.vb_score_points,
                        "%,d".format(java.util.Locale.US, kotlin.math.round(it).toLong()),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        component.score?.let { value ->
            // Fixed anchor per component (decode 5000, prefill
            // 3000, ttft 2000 pts): the tick marks the anchor and
            // points beyond it spill into the lighter overflow
            // lane, so a full-looking bar never implies a cap.
            // A component with no anchor gets NO bar at all — an
            // empty track would read as a zero score.
            val fill = DeviceScoreBarScale.fill(component.key, component.label, value)
            if (fill != null) {
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(kimiSoftSurfaceColor()),
                ) {
                    // Physical offsets, mirrored in RTL: the bar
                    // fills from the start edge (right in RTL),
                    // so offset(x = ...) alone would strand the
                    // overflow lane and tick on the wrong side.
                    fun startOffset(fraction: Float) =
                        if (rtl) maxWidth * (1f - fraction) else maxWidth * fraction
                    // Left edge of a segment that starts [start]
                    // from the start edge and spans [width].
                    fun segmentOffset(start: Float, width: Float) =
                        if (rtl) {
                            maxWidth * (1f - start - width)
                        } else {
                            maxWidth * start
                        }
                    Box(
                        modifier = Modifier
                            .offset(x = if (rtl) maxWidth * (1f - fill.main) else 0.dp)
                            .width(maxWidth * fill.main)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    if (fill.overflow > 0f) {
                        Box(
                            modifier = Modifier
                                .offset(
                                    x = segmentOffset(
                                        DeviceScoreBarScale.ANCHOR_ZONE,
                                        fill.overflow,
                                    ),
                                )
                                .width(maxWidth * fill.overflow)
                                .fillMaxHeight()
                                .background(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                ),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .offset(
                                x = startOffset(DeviceScoreBarScale.ANCHOR_ZONE) - 1.dp,
                            )
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(
                                MaterialTheme.colorScheme.onSurfaceVariant
                                    .copy(alpha = 0.35f),
                            ),
                    )
                }
            }
        }
    }
}

private fun formatRaw(component: DeviceScoreComponent): String {
    val value = component.rawValue ?: return ""
    val number = if (value >= 100) {
        "%,.0f".format(java.util.Locale.US, value)
    } else {
        "%.1f".format(java.util.Locale.US, value).trimEnd('0').trimEnd('.')
    }
    return component.rawUnit?.let { "$number $it" } ?: number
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
        result.gpuOffloadFraction?.let { fraction ->
            KeyValueRow(
                stringResource(R.string.vb_gpu_layers),
                if (result.gpuLayersOffloaded != null &&
                    result.gpuLayersTotal != null
                ) {
                    stringResource(
                        R.string.vb_gpu_layers_actual_value,
                        result.gpuLayersOffloaded,
                        result.gpuLayersTotal,
                        (fraction * 100).roundToInt(),
                    )
                } else {
                    stringResource(
                        R.string.vb_gpu_layers_value,
                        (fraction * 100).roundToInt(),
                    )
                },
            )
        }
        if (result.speculative) {
            KeyValueRow(
                stringResource(R.string.vb_result_draft),
                listOfNotNull(
                    result.draftModel,
                    result.draftMax?.let { "draft $it" },
                    result.draftBackend,
                ).joinToString(" · "),
            )
            result.draftAcceptanceRate?.let { rate ->
                KeyValueRow(
                    stringResource(R.string.vb_result_draft_acceptance),
                    "${result.draftAccepted}/${result.draftTokens} " +
                        "(${(rate * 100).roundToInt()}%)",
                )
            }
        }
        KeyValueRow(stringResource(R.string.vb_engine), result.engine)
        KeyValueRow(stringResource(R.string.vb_provenance), result.provenance)
    }
}
/** Reason line for a disabled backend segment, in plain words. */
@Composable
private fun backendUnavailableText(
    option: BenchmarkBackendOption,
    quant: String?,
): String = when (option.unavailable) {
    BenchmarkBackendUnavailable.VULKAN_NOT_IN_BUILD -> stringResource(
        if (option.backend == BenchmarkBackend.HYBRID) {
            R.string.vb_backend_hybrid_unavailable
        } else {
            R.string.vb_backend_vulkan_unavailable
        },
    )
    BenchmarkBackendUnavailable.VULKAN_SDK_TOO_OLD -> stringResource(
        if (option.backend == BenchmarkBackend.HYBRID) {
            R.string.vb_backend_hybrid_sdk
        } else {
            R.string.vb_backend_vulkan_sdk
        },
    )
    BenchmarkBackendUnavailable.VULKAN_NOT_SUPPORTED -> stringResource(
        if (option.backend == BenchmarkBackend.HYBRID) {
            R.string.vb_backend_hybrid_not_supported
        } else {
            R.string.vb_backend_vulkan_not_supported
        },
    )
    BenchmarkBackendUnavailable.VULKAN_BITNET_MODEL -> stringResource(
        if (option.backend == BenchmarkBackend.HYBRID) {
            R.string.vb_backend_hybrid_bitnet
        } else {
            R.string.vb_backend_vulkan_bitnet
        },
    )
    BenchmarkBackendUnavailable.NPU_BITNET_MODEL ->
        stringResource(R.string.vb_backend_npu_bitnet)
    BenchmarkBackendUnavailable.NPU_NOT_DETECTED ->
        stringResource(R.string.vb_backend_npu_not_detected)
    BenchmarkBackendUnavailable.NPU_QUANT_UNSUPPORTED ->
        stringResource(R.string.vb_backend_npu_quant, quant ?: "—")
    null -> ""
}

/**
 * Backend segmented control, same track/pill as Run length.
 * Unavailable backends stay visible but disabled and muted —
 * hiding them would leave the user guessing whether the phone
 * or the app lacks the path; the reason lines under the track
 * say which.
 */
@Composable
private fun SpeculativeSegmented(
    labels: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(kimiSoftSurfaceColor())
            .padding(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color.Transparent
                        },
                    )
                    .selectable(
                        selected = selected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(index) },
                        indication = null,
                        interactionSource = remember {
                            MutableInteractionSource()
                        },
                    ),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 13.sp,
                        fontWeight = if (selected) {
                            FontWeight.Normal
                        } else {
                            FontWeight.Light
                        },
                    ),
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        kimiMutedTextColor()
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun BackendSegmented(
    options: List<BenchmarkBackendOption>,
    backend: BenchmarkBackend,
    enabled: Boolean,
    onBackend: (BenchmarkBackend) -> Unit,
    // The Hybrid segment reads "Auto-tune" where it arms the
    // sweep and plain "Hybrid" where it is the manual split
    // (Speculative main backend).
    hybridLabelRes: Int = R.string.vb_backend_hybrid,
) {
    if (options.isEmpty()) return
    val reduced = rememberReducedMotion()
    val indicator by animateFloatAsState(
        targetValue = options.indexOfFirst { it.backend == backend }
            .coerceAtLeast(0).toFloat(),
        animationSpec = if (reduced) snap() else tween(
            500,
            easing = CubicBezierEasing(0.37f, 1.95f, 0.66f, 0.56f),
        ),
        label = "backendIndicator",
    )
    val glider = MaterialTheme.colorScheme.primaryContainer
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(kimiSoftSurfaceColor()),
    ) {
        val segmentWidth = (maxWidth - 8.dp) / options.size
        // offset() is physical, the Row is not: in RTL the first
        // segment sits at the right, so mirror the indicator or
        // it lands under the wrong label.
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Box(
            modifier = Modifier
                .offset(
                    x = if (rtl) {
                        maxWidth - 4.dp - segmentWidth * (indicator + 1f)
                    } else {
                        4.dp + segmentWidth * indicator
                    },
                    y = 4.dp,
                )
                .width(segmentWidth)
                .height(36.dp)
                .shadow(
                    elevation = 8.dp,
                    shape = RoundedCornerShape(12.dp),
                    ambientColor = glider,
                    spotColor = glider,
                )
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(lerp(glider, Color.White, 0.16f), glider),
                    ),
                ),
        )
        Row(modifier = Modifier.fillMaxSize().padding(4.dp)) {
            options.forEach { option ->
                val selected = backend == option.backend
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .selectable(
                            selected = selected,
                            enabled = enabled && option.available,
                            role = Role.RadioButton,
                            onClick = { onBackend(option.backend) },
                            indication = null,
                            interactionSource = remember {
                                MutableInteractionSource()
                            },
                        ),
                ) {
                    Text(
                        text = stringResource(
                            when (option.backend) {
                                BenchmarkBackend.CPU -> R.string.vb_backend_cpu
                                BenchmarkBackend.VULKAN -> R.string.vb_backend_vulkan
                                BenchmarkBackend.HYBRID -> hybridLabelRes
                                BenchmarkBackend.NPU -> R.string.vb_backend_npu
                            },
                        ),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Normal
                            else FontWeight.Light,
                        ),
                        color = animateColorAsState(
                            targetValue = when {
                                selected ->
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                option.available -> kimiMutedTextColor()
                                else -> kimiMutedTextColor().copy(alpha = 0.45f)
                            },
                            animationSpec = if (reduced) snap() else tween(300),
                            label = "backendLabel",
                        ).value,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * Hybrid GPU-layer fraction selector (25/50/75%), same track
 * and pill as the backend selector. The chosen fraction is the
 * request; the result card and payload report the fraction
 * actually measured from the engine log.
 */
@Composable
private fun HybridFractionSegmented(
    fraction: Double,
    enabled: Boolean,
    onFraction: (Double) -> Unit,
) {
    val reduced = rememberReducedMotion()
    val indicator by animateFloatAsState(
        targetValue = HYBRID_GPU_FRACTIONS.indexOf(fraction)
            .coerceAtLeast(0).toFloat(),
        animationSpec = if (reduced) snap() else tween(
            500,
            easing = CubicBezierEasing(0.37f, 1.95f, 0.66f, 0.56f),
        ),
        label = "hybridFractionIndicator",
    )
    val glider = MaterialTheme.colorScheme.primaryContainer
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(kimiSoftSurfaceColor()),
    ) {
        val segmentWidth = (maxWidth - 8.dp) / HYBRID_GPU_FRACTIONS.size
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Box(
            modifier = Modifier
                .offset(
                    x = if (rtl) {
                        maxWidth - 4.dp - segmentWidth * (indicator + 1f)
                    } else {
                        4.dp + segmentWidth * indicator
                    },
                    y = 4.dp,
                )
                .width(segmentWidth)
                .height(36.dp)
                .shadow(
                    elevation = 8.dp,
                    shape = RoundedCornerShape(12.dp),
                    ambientColor = glider,
                    spotColor = glider,
                )
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(lerp(glider, Color.White, 0.16f), glider),
                    ),
                ),
        )
        Row(modifier = Modifier.fillMaxSize().padding(4.dp)) {
            HYBRID_GPU_FRACTIONS.forEach { value ->
                val selected = fraction == value
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .selectable(
                            selected = selected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onFraction(value) },
                            indication = null,
                            interactionSource = remember {
                                MutableInteractionSource()
                            },
                        ),
                ) {
                    Text(
                        text = stringResource(
                            R.string.vb_gpu_layers_value,
                            (value * 100).roundToInt(),
                        ),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Normal
                            else FontWeight.Light,
                        ),
                        color = animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                kimiMutedTextColor()
                            },
                            animationSpec = if (reduced) snap() else tween(300),
                            label = "hybridFractionLabel",
                        ).value,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * Run-length segmented control dressed exactly like the Models
 * Catalog / Installed / Remote control (user, 2026-12-14): soft
 * pill track, the selected segment a raised theme-bubble pill
 * that overshoots and settles over 500 ms with its gradient and
 * glow travelling, labels cross-fading over 300 ms. The Full
 * segment additionally carries the drawer New chat capsule's
 * rising circles inside its pill while selected — ten dots, a
 * ~15 fps clock read only in the draw phase, paused in the
 * background, static under reduced motion. Disabled while a run
 * is going, like the chips it replaced.
 */
@Composable
private fun TierSegmented(
    tier: BenchmarkTier,
    enabled: Boolean,
    onTier: (BenchmarkTier) -> Unit,
) {
    val labels = listOf(
        BenchmarkTier.QUICK to R.string.vb_tier_quick,
        BenchmarkTier.STANDARD to R.string.vb_tier_standard,
        BenchmarkTier.FULL to R.string.vb_tier_full,
    )
    val reduced = rememberReducedMotion()
    val indicator by animateFloatAsState(
        targetValue = labels.indexOfFirst { it.first == tier }.toFloat(),
        animationSpec = if (reduced) snap() else tween(
            500,
            easing = CubicBezierEasing(0.37f, 1.95f, 0.66f, 0.56f),
        ),
        label = "tierIndicator",
    )
    val glider = MaterialTheme.colorScheme.primaryContainer
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(kimiSoftSurfaceColor()),
    ) {
        val segmentWidth = (maxWidth - 8.dp) / labels.size
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Box(
            modifier = Modifier
                .offset(
                    x = if (rtl) {
                        maxWidth - 4.dp - segmentWidth * (indicator + 1f)
                    } else {
                        4.dp + segmentWidth * indicator
                    },
                    y = 4.dp,
                )
                .width(segmentWidth)
                .height(36.dp)
                .shadow(
                    elevation = 8.dp,
                    shape = RoundedCornerShape(12.dp),
                    ambientColor = glider,
                    spotColor = glider,
                )
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(lerp(glider, Color.White, 0.16f), glider),
                    ),
                ),
        ) {
            if (tier == BenchmarkTier.FULL) {
                FullRisingDots(reduced = reduced, animate = enabled)
            }
        }
        Row(modifier = Modifier.fillMaxSize().padding(4.dp)) {
            labels.forEach { (value, labelRes) ->
                val selected = tier == value
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .selectable(
                            selected = selected,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onTier(value) },
                            indication = null,
                            interactionSource = remember {
                                MutableInteractionSource()
                            },
                        ),
                ) {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Normal
                            else FontWeight.Light,
                        ),
                        color = animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                kimiMutedTextColor()
                            },
                            animationSpec = if (reduced) snap() else tween(300),
                            label = "tierLabel",
                        ).value,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** The New chat capsule's rising circles, same seeds and clock. */
@Composable
private fun FullRisingDots(reduced: Boolean, animate: Boolean) {
    val resumed = rememberLifecycleResumed()
    val timeState = remember { mutableFloatStateOf(0f) }
    // Paused while a run is measuring (animate = !running): the
    // dots stay as a still frame instead of redrawing at ~15 fps
    // through the whole benchmark they decorate.
    val running = animate && !reduced && resumed
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var startMs = -1L
        var lastMs = -1L
        val base = timeState.floatValue
        while (true) {
            withFrameMillis { frameMs ->
                if (startMs < 0L) startMs = frameMs
                if (lastMs >= 0L && frameMs - lastMs < 66L) {
                    return@withFrameMillis
                }
                lastMs = frameMs
                timeState.floatValue = base + (frameMs - startMs) / 1000f
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val t = if (reduced) 0f else timeState.floatValue
        FULL_DOTS.forEach { dot ->
            val rise = (dot.phase + t / dot.periodSeconds) % 1f
            val y = size.height * (1f - rise)
            val x = size.width * dot.xFraction +
                kotlin.math.sin(t * 0.5f + dot.phase * 6.28f) * 2.dp.toPx()
            val edgeFade = (rise * 5f).coerceAtMost(1f) *
                ((1f - rise) * 5f).coerceAtMost(1f)
            drawCircle(
                color = Color.White.copy(alpha = 0.5f * edgeFade),
                radius = dot.radiusDp.dp.toPx(),
                center = Offset(x, y),
            )
        }
    }
}

private data class FullDot(
    val xFraction: Float,
    val periodSeconds: Float,
    val phase: Float,
    val radiusDp: Float,
)

private val FULL_DOTS = listOf(
    FullDot(0.08f, 7.5f, 0.15f, 1.4f),
    FullDot(0.18f, 9.0f, 0.65f, 1.0f),
    FullDot(0.30f, 8.0f, 0.40f, 1.8f),
    FullDot(0.42f, 10.0f, 0.85f, 1.1f),
    FullDot(0.52f, 7.0f, 0.25f, 1.5f),
    FullDot(0.62f, 9.5f, 0.55f, 1.0f),
    FullDot(0.72f, 8.5f, 0.05f, 1.7f),
    FullDot(0.82f, 7.8f, 0.75f, 1.2f),
    FullDot(0.90f, 10.5f, 0.35f, 1.4f),
    FullDot(0.96f, 8.8f, 0.95f, 1.0f),
)
