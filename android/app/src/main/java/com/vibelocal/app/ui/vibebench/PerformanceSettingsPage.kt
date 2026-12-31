package com.vibelocal.app.ui.vibebench

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vibelocal.app.R
import com.vibelocal.app.ui.common.EmptyHint
import com.vibelocal.app.ui.common.ErrorBanner
import com.vibelocal.app.ui.common.SectionCard
import com.vibelocal.app.ui.theme.VibeSpacing

/**
 * Settings → Performance (user, 2026-12-18): Auto-tune and
 * Speculative live here as their own section, out of the
 * Benchmark screen, which keeps only the plain CPU/GPU/NPU
 * speed run. Both tools share the benchmark ViewModel and its
 * measured-result/manual-submission flow; each surface shows
 * only its own result via `resultRunType`.
 */
@Composable
fun PerformanceSettingsPage(vm: VibeBenchViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Sync Pro mode / draft prefs and the model list on entry:
    // both may have changed in My Profile since the ViewModel
    // last refreshed.
    LaunchedEffect(Unit) { vm.refreshModels() }
    val cardShape = RoundedCornerShape(24.dp)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap),
    ) {
        // Tucy first (2026-12-31): the card sat below the full
        // expanded model list plus Auto-tune and the SDT n-gram
        // card, several screens down, so on the phone it read as
        // missing. It needs no model selection, so it leads.
        item { TucyLoopsToolCard(state, vm, cardShape) }
        item {
            SectionCard(
                title = stringResource(R.string.vb_pick_model),
                shape = cardShape,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = vm::refreshModels) {
                        Icon(
                            painter = painterResource(
                                R.drawable.ic_keyline_refresh_cw,
                            ),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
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
        item { AutotuneToolCard(state, vm, cardShape) }
        item { SdtNgramToolCard(state, vm, cardShape) }
        item {
            if (state.proMode) {
                SpeculativeToolCard(state, vm, cardShape)
            } else {
                SectionCard(
                    title = stringResource(R.string.vb_speculative_title),
                    shape = cardShape,
                ) {
                    Text(
                        text = stringResource(
                            R.string.vb_speculative_pro_hint,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (state.running) {
            item { BenchmarkProgressCard(vm) }
        }
        state.error?.let { error ->
            item { ErrorBanner(error) }
        }
        autotunePointsItem(state, vm, cardShape)
        speculativePointsItem(state, cardShape)
        if (state.resultRunType != "speed_test") {
            benchResultItems(state, vm, cardShape)
        }
    }
}
