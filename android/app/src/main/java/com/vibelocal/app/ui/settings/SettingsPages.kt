package com.vibelocal.app.ui.settings

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vibelocal.app.R
import com.vibelocal.app.ui.batteryIconRes
import com.vibelocal.app.core.gpuNameForSoc
import com.vibelocal.app.core.readGpuRenderer
import com.vibelocal.app.core.reportedSocManufacturer
import com.vibelocal.app.core.reportedSocModel
import com.vibelocal.app.core.SocMaker
import com.vibelocal.app.core.socDisplayName
import com.vibelocal.app.core.HEART_COLOURS
import com.vibelocal.app.core.HEART_COLOUR_THEME
import com.vibelocal.app.core.resolveHeartColour
import com.vibelocal.app.core.QUICK_REACTIONS
import com.vibelocal.app.core.SKIN_TONE_MODIFIERS
import com.vibelocal.app.core.displayReaction
import com.vibelocal.app.util.DisplayRefreshRates
import com.vibelocal.app.util.readDisplayRefreshRates
import com.vibelocal.app.data.AccentColor
import com.vibelocal.app.data.AppPrefs
import com.vibelocal.app.data.BackgroundPattern
import com.vibelocal.app.data.ParticleShape
import com.vibelocal.app.data.PipoSize
import com.vibelocal.app.data.AvatarSize
import com.vibelocal.app.data.ChatFontSize
import com.vibelocal.app.data.GenerationSettings
import com.vibelocal.app.data.SurfaceEffect
import com.vibelocal.app.data.TemperatureUnit
import com.vibelocal.app.data.ThemeMode
import com.vibelocal.app.ui.chat.ChatViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.vibelocal.app.data.VoiceModel
import com.vibelocal.app.ui.chat.GenerationSettingsSheet
import com.vibelocal.app.ui.common.ChatBackgroundPattern
import com.vibelocal.app.ui.common.apiProvidersItems
import com.vibelocal.app.ui.common.EaseOutQuint
import com.vibelocal.app.ui.common.RisingParticles
import com.vibelocal.app.ui.common.VibeRadio
import com.vibelocal.app.ui.common.VibeSlider
import com.vibelocal.app.ui.common.InfoBanner
import com.vibelocal.app.ui.common.PipoCircle
import com.vibelocal.app.ui.common.LocalVibeAnimationsVisible
import com.vibelocal.app.ui.common.rememberLifecycleResumed
import com.vibelocal.app.ui.common.rememberReducedMotion
import com.vibelocal.app.ui.common.VibeDropdownMenu
import com.vibelocal.app.ui.common.rememberVibeGlass
import com.vibelocal.app.ui.common.vibeGlassBackdrop
import com.vibelocal.app.ui.common.vibeGlassSheen
import com.vibelocal.app.ui.common.KeyValueRow
import com.vibelocal.app.ui.common.SectionCard
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.VibeSpacing
import com.vibelocal.app.ui.theme.bubbleGradientBrush
import com.vibelocal.app.ui.theme.hairlineColor
import com.vibelocal.app.ui.theme.kimiSoftShadow
import com.vibelocal.app.ui.theme.kimiSoftSurfaceColor
import com.vibelocal.app.util.DeviceProfile
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.vibelocal.app.ui.common.VibeSwitch
import com.vibelocal.app.ui.common.VibePrimaryButton

/**
 * Settings sub-pages (parity spec §2.5). Each page is a @Composable with
 * its own LazyColumn — LazyColumn's content lambda is not a composable
 * context, so page state (remember, LocalContext) cannot live in a
 * LazyListScope extension. Every page is honest about what exists on
 * the phone: Voice and Media have no engines, so they show an
 * unavailable state instead of fake toggles; the proxy URL is stored
 * but not used yet, and the page says so.
 */

// ------------------------------------------------------------------ General

@Composable
fun GeneralPage(state: SettingsUiState, viewModel: SettingsViewModel) {
    var genSheet by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }

    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap)) {
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_general_version)) {
                KeyValueRow(
                    stringResource(R.string.settings_version),
                    state.appVersion,
                )
                KeyValueRow(
                    stringResource(R.string.settings_engine),
                    stringResource(R.string.settings_provider_detail_engine_value),
                )
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_preload_title)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_preload_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(16.dp))
                    VibeSwitch(
                        checked = state.preloadLastModel,
                        onCheckedChange = viewModel::setPreloadLastModel,
                    )
                }
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_temp_warning_title)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_temp_warning_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(16.dp))
                    VibeSwitch(
                        checked = state.tempWarningEnabled,
                        onCheckedChange = viewModel::setTempWarningEnabled,
                    )
                }
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_idle_title)) {
                Text(stringResource(R.string.settings_idle_body, state.idleTimeoutSecs / 60))
                VibeSlider(
                    value = state.idleTimeoutSecs.toFloat(),
                    onValueChange = { viewModel.setIdleTimeout(it.toInt()) },
                    valueRange = 60f..1800f,
                    steps = 28,
                )
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_generation_title)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.chat_strip_think),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(16.dp))
                    VibeSwitch(
                        checked = state.stripThink,
                        onCheckedChange = viewModel::setStripThink,
                    )
                }
                Text(
                    text = stringResource(
                        R.string.settings_generation_preset,
                        state.generationPreset.temperature?.let { "%.2f".format(java.util.Locale.US, it) }
                            ?: stringResource(R.string.settings_generation_default),
                        state.generationPreset.maxTokens?.toString()
                            ?: stringResource(R.string.settings_generation_default),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                NumberField(
                    label = stringResource(R.string.settings_n_threads),
                    value = state.defaultNThreads?.toString() ?: "",
                    onChange = { text ->
                        text.toIntOrNull()?.let(viewModel::setDefaultNThreads)
                            ?: viewModel.setDefaultNThreads(null)
                    },
                )
                Text(
                    text = stringResource(R.string.settings_n_threads_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                // Warn only, never cap: the user's 1..256 choice is
                // honoured exactly, SDT included (2026-12-27).
                val coreCount = Runtime.getRuntime().availableProcessors()
                if ((state.defaultNThreads ?: 0) > coreCount) {
                    Text(
                        text = stringResource(R.string.settings_n_threads_warn, coreCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                VibePrimaryButton(onClick = { genSheet = true }) {
                    Text(stringResource(R.string.settings_generation_edit))
                }
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_storage_title)) {
                Text(
                    text = stringResource(R.string.settings_storage_data, state.dataDirPath),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = stringResource(R.string.settings_storage_models, state.modelsDirPath),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_reset_title)) {
                Text(
                    text = stringResource(R.string.settings_reset_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                VibePrimaryButton(onClick = { showReset = true }) {
                    Text(stringResource(R.string.settings_reset_confirm))
                }
            }
        }
    }

    if (genSheet) {
        GenerationSettingsSheet(
            initial = state.generationPreset,
            onApply = { settings: GenerationSettings ->
                viewModel.setGenerationPreset(settings)
                genSheet = false
            },
            onSavePreset = { settings: GenerationSettings ->
                viewModel.setGenerationPreset(settings)
                genSheet = false
            },
            onDismiss = { genSheet = false },
        )
    }
    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text(stringResource(R.string.settings_reset_title)) },
            text = { Text(stringResource(R.string.settings_reset_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showReset = false
                    viewModel.resetSettings()
                }) { Text(stringResource(R.string.settings_reset_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showReset = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

// --------------------------------------------------------------- Providers

/**
 * Settings → API providers. The section itself is shared with
 * Models → API (ui/common/ApiProvidersSection.kt) so both
 * surfaces show the same providers from the same store.
 */
@Composable
fun ApiProvidersPage(state: SettingsUiState, viewModel: SettingsViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap),
    ) {
        apiProvidersItems(
            providers = state.apiProviders,
            onAdd = viewModel::addApiProvider,
            onRemove = viewModel::removeApiProvider,
        )
    }
}

@Composable
fun ProvidersPage(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onOpenDetail: () -> Unit = {},
) {
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap)) {
        item {
            // No card title here: the SettingsRow inside already carries
            // the provider name, and repeating it as the card title was
            // a duplicate (visual QA, Wave D).
            SectionCard(shape = RoundedCornerShape(24.dp), title = null) {
                SettingsRow(
                    R.drawable.ic_keyline_plug_zap,
                    stringResource(R.string.settings_provider_title),
                    stringResource(R.string.settings_provider_detail_install),
                    onClick = onOpenDetail,
                )
                Text(stringResource(R.string.settings_provider_body))
                Text(
                    text = if (state.nativeAvailable) {
                        stringResource(R.string.settings_provider_native)
                    } else {
                        stringResource(R.string.settings_provider_fallback)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_model_title)) {
                NumberField(
                    label = stringResource(R.string.settings_ngl),
                    value = state.defaultNgl.toString(),
                    onChange = { it.toIntOrNull()?.let(viewModel::setDefaultNgl) },
                )
                NumberField(
                    label = stringResource(R.string.settings_ctx),
                    value = state.defaultCtx.toString(),
                    onChange = { it.toIntOrNull()?.let(viewModel::setDefaultCtx) },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.model_settings_backend),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = state.defaultBackendOverride,
                        onValueChange = viewModel::setDefaultBackendOverride,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(0.5f),
                    )
                }
                var mmprojExpanded by remember { mutableStateOf(false) }
                val mmprojFiles = remember(state.models) {
                    state.models.filter { it.name.contains("mmproj", ignoreCase = true) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.model_settings_mmproj),
                        modifier = Modifier.weight(1f),
                    )
                    Box {
                        TextButton(onClick = { mmprojExpanded = true }) {
                            Text(
                                state.models.firstOrNull { it.path == state.defaultMmprojPath }?.name
                                    ?: stringResource(R.string.model_settings_mmproj_none),
                            )
                        }
                        VibeDropdownMenu(
                            expanded = mmprojExpanded,
                            onDismissRequest = { mmprojExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.model_settings_mmproj_none)) },
                                onClick = { mmprojExpanded = false; viewModel.setDefaultMmprojPath(null) },
                            )
                            mmprojFiles.forEach { file ->
                                DropdownMenuItem(
                                    text = { Text(file.name) },
                                    onClick = { mmprojExpanded = false; viewModel.setDefaultMmprojPath(file.path) },
                                )
                            }
                        }
                    }
                }
                if (mmprojFiles.isEmpty()) {
                    Text(
                        text = stringResource(R.string.model_settings_mmproj_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.model_settings_embedding),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(16.dp))
                    VibeSwitch(
                        checked = state.defaultEmbedding,
                        onCheckedChange = viewModel::setDefaultEmbedding,
                    )
                }
            }
        }
        item {
            var showAdvanced by remember { mutableStateOf(false) }
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_advanced_title)) {
                Text(
                    text = stringResource(R.string.settings_advanced_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!showAdvanced) {
                    TextButton(onClick = { showAdvanced = true }) {
                        Text(stringResource(R.string.settings_advanced_show))
                    }
                } else {
                    TextButton(onClick = { showAdvanced = false }) {
                        Text(stringResource(R.string.settings_advanced_hide))
                    }
                    NumberField(
                        label = stringResource(R.string.settings_n_batch),
                        value = state.defaultNBatch?.toString() ?: "",
                        onChange = { text ->
                            text.toIntOrNull()?.let(viewModel::setDefaultNBatch)
                                ?: viewModel.setDefaultNBatch(null)
                        },
                    )
                    Text(
                        text = stringResource(R.string.settings_n_batch_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NumberField(
                        label = stringResource(R.string.settings_n_ubatch),
                        value = state.defaultNUbatch?.toString() ?: "",
                        onChange = { text ->
                            text.toIntOrNull()?.let(viewModel::setDefaultNUbatch)
                                ?: viewModel.setDefaultNUbatch(null)
                        },
                    )
                    Text(
                        text = stringResource(R.string.settings_n_ubatch_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    NumberField(
                        label = stringResource(R.string.settings_n_threads),
                        value = state.defaultNThreads?.toString() ?: "",
                        onChange = { text ->
                            text.toIntOrNull()?.let(viewModel::setDefaultNThreads)
                                ?: viewModel.setDefaultNThreads(null)
                        },
                    )
                    Text(
                        text = stringResource(R.string.settings_n_threads_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // Warn only, never cap: the user's 1..256 choice is
                    // honoured exactly, SDT included (2026-12-27).
                    val coreCount = Runtime.getRuntime().availableProcessors()
                    if ((state.defaultNThreads ?: 0) > coreCount) {
                        Text(
                            text = stringResource(R.string.settings_n_threads_warn, coreCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    OptionDropdown(
                        label = stringResource(R.string.settings_mlock),
                        value = state.defaultMlock,
                        options = listOf(
                            null to stringResource(R.string.settings_option_default),
                            "on" to stringResource(R.string.settings_option_on),
                            "off" to stringResource(R.string.settings_option_off),
                        ),
                        onSelect = viewModel::setDefaultMlock,
                    )
                    OptionDropdown(
                        label = stringResource(R.string.settings_mmap),
                        value = state.defaultMmap,
                        options = listOf(
                            null to stringResource(R.string.settings_option_default),
                            "on" to stringResource(R.string.settings_option_on),
                            "off" to stringResource(R.string.settings_option_off),
                        ),
                        onSelect = viewModel::setDefaultMmap,
                    )
                    OptionDropdown(
                        label = stringResource(R.string.settings_flash_attn),
                        value = state.defaultFlashAttn,
                        options = listOf(
                            null to stringResource(R.string.settings_option_default),
                            "auto" to stringResource(R.string.settings_option_auto),
                            "on" to stringResource(R.string.settings_option_on),
                            "off" to stringResource(R.string.settings_option_off),
                        ),
                        onSelect = viewModel::setDefaultFlashAttn,
                    )
                    OptionDropdown(
                        label = stringResource(R.string.settings_cache_k),
                        value = state.defaultCacheTypeK,
                        options = listOf(
                            null to stringResource(R.string.settings_option_default),
                        ) + AppPrefs.CACHE_TYPES.map { it to it },
                        onSelect = viewModel::setDefaultCacheTypeK,
                    )
                    OptionDropdown(
                        label = stringResource(R.string.settings_cache_v),
                        value = state.defaultCacheTypeV,
                        options = listOf(
                            null to stringResource(R.string.settings_option_default),
                        ) + AppPrefs.CACHE_TYPES.map { it to it },
                        onSelect = viewModel::setDefaultCacheTypeV,
                    )
                }
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_hf_title)) {
                var token by remember(state.hfToken) { mutableStateOf(state.hfToken) }
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text(stringResource(R.string.settings_hf_token)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                VibePrimaryButton(onClick = { viewModel.setHfToken(token) }) {
                    Text(stringResource(R.string.common_save))
                }
                Text(
                    text = stringResource(R.string.settings_hf_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * Provider detail (parity spec §1 route 27, `/settings/providers/$providerName`).
 * On the phone only the llama.cpp provider applies: the llama-server binary
 * is packaged with the app, so there is no install step — the page states
 * that, shows the engine version and native status, and notes that other
 * providers do NOT apply here instead of listing them as installable.
 */
@Composable
fun ProviderDetailPage(state: SettingsUiState) {
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap)) {
        item {
            // No card title here: the sub-page scaffold already shows
            // "llama.cpp (built in)" above, and repeating it as the
            // first card's title was a duplicate (visual QA, Wave D).
            SectionCard(shape = RoundedCornerShape(24.dp), title = null) {
                Text(stringResource(R.string.settings_provider_detail_desc))
                KeyValueRow(
                    stringResource(R.string.settings_provider_detail_engine),
                    stringResource(R.string.settings_provider_detail_engine_value),
                )
                KeyValueRow(
                    stringResource(R.string.settings_provider_detail_status),
                    if (state.nativeAvailable) {
                        stringResource(R.string.settings_provider_native)
                    } else {
                        stringResource(R.string.settings_provider_fallback)
                    },
                )
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_provider_detail_defaults)) {
                KeyValueRow(
                    stringResource(R.string.settings_ngl),
                    state.defaultNgl.toString(),
                )
                KeyValueRow(
                    stringResource(R.string.settings_ctx),
                    state.defaultCtx.toString(),
                )
                KeyValueRow(
                    stringResource(R.string.settings_draft),
                    state.models.firstOrNull { it.path == state.draftModelPath }?.name
                        ?: stringResource(R.string.settings_draft_none),
                )
            }
        }
        item {
            InfoBanner(stringResource(R.string.settings_provider_detail_other))
        }
    }
}

// ------------------------------------------------------------- Attachments

@Composable
fun AttachmentsPage(state: SettingsUiState, viewModel: SettingsViewModel) {
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap)) {
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_page_attachments)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_attachments_enable),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(16.dp))
                    VibeSwitch(
                        checked = state.attachmentsEnabled,
                        onCheckedChange = viewModel::setAttachmentsEnabled,
                    )
                }
                Text(
                    text = stringResource(R.string.settings_attachments_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(VibeSpacing.rowVertical))
                Text(text = stringResource(R.string.settings_attachments_limit))
                Spacer(Modifier.height(VibeSpacing.rowVertical))
                Row(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 0 = unlimited (AppPrefs.ATTACHMENT_IMAGE_LIMITS).
                    for (limit in listOf(5, 10, 20, 0)) {
                        val selected = state.attachmentImageLimit == limit
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .selectable(
                                    selected = selected,
                                    onClick = { viewModel.setAttachmentImageLimit(limit) },
                                    role = Role.RadioButton,
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() },
                                ),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (limit == 0) {
                                        stringResource(R.string.settings_attachments_unlimited)
                                    } else {
                                        limit.toString()
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(VibeSpacing.rowVertical))
                Text(text = stringResource(R.string.settings_attachments_resize))
                Spacer(Modifier.height(VibeSpacing.rowVertical))
                // Resize caps (long edge px); 0 = unlimited/original.
                // Two rows of three, same chip family as the limit above.
                Column(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (rowCaps in listOf(listOf(480, 720, 1024), listOf(2048, 4096, 0))) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (cap in rowCaps) {
                                val selected = state.attachmentResizeMaxDim == cap
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .selectable(
                                            selected = selected,
                                            onClick = { viewModel.setAttachmentResizeMaxDim(cap) },
                                            role = Role.RadioButton,
                                            indication = null,
                                            interactionSource = remember { MutableInteractionSource() },
                                        ),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = when (cap) {
                                                0 -> stringResource(R.string.settings_attachments_unlimited)
                                                4096 -> stringResource(R.string.settings_attachments_resize_4k)
                                                else -> cap.toString()
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onSecondaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(VibeSpacing.rowVertical))
                Text(
                    text = when {
                        state.attachmentImageLimit == 0 && state.attachmentResizeMaxDim > 0 ->
                            stringResource(
                                R.string.settings_attachments_summary_unlimited_resize,
                                state.attachmentResizeMaxDim,
                            )
                        state.attachmentImageLimit == 0 ->
                            stringResource(R.string.settings_attachments_summary_unlimited_original)
                        state.attachmentResizeMaxDim > 0 ->
                            stringResource(
                                R.string.settings_attachments_summary_limit_resize,
                                state.attachmentImageLimit,
                                state.attachmentResizeMaxDim,
                            )
                        else ->
                            stringResource(
                                R.string.settings_attachments_summary_limit_original,
                                state.attachmentImageLimit,
                            )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ------------------------------------------------------------------- Voice

/**
 * Voice: manage local text-to-speech models and speech-to-text
 * models.
 *
 * The format is Piper VITS (.onnx + .onnx.json), discovered in the
 * models folder's "Text to speech" subfolder. The selected model is stored
 * for the local engine — but the local engine (Sherpa-ONNX) is NOT
 * wired yet, so read-aloud today uses the Android system voice and
 * this page says so instead of pretending the Piper model is
 * speaking. See VoiceReader for the exact gap.
 *
 * Voice input (the mic) is the mirror image: Whisper GGML `.bin`
 * models in "Speech to text", selected here and stored for the local
 * whisper.cpp engine, which is NOT wired yet either — the mic
 * meanwhile uses the Android system speech recogniser, real
 * transcription, and this page says so.
 */
@Composable
fun VoicePage(state: SettingsUiState, viewModel: SettingsViewModel) {
    // A .onnx dropped into Text to speech/ (or a .bin into Speech to text/) while
    // the app runs only shows up when the list is re-read.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.refreshVoiceModels()
        viewModel.refreshSttModels()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap),
    ) {
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_voice_engine_title)) {
                Text(
                    text = stringResource(R.string.settings_voice_engine_system),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_voice_models_title)) {
                Text(
                    text = stringResource(R.string.settings_voice_models_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.settings_voice_models_folder, state.voiceFolderDisplay),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                if (state.voiceModels.isEmpty()) {
                    Text(
                        text = stringResource(R.string.settings_voice_models_empty),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_voice_models_empty_body,
                            state.voiceFolderDisplay,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    // "No voice model": read-aloud falls back to the
                    // system voice, and the local engine (when it
                    // lands) has nothing to load.
                    VoiceModelRow(
                        name = stringResource(R.string.settings_voice_none),
                        subtitle = stringResource(R.string.settings_voice_none_body),
                        selected = state.activeVoiceModelPath == null,
                        onSelect = { viewModel.setActiveVoiceModel(null) },
                    )
                    for (model in state.voiceModels) {
                        VoiceModelRow(
                            name = model.name,
                            subtitle = if (model.ready) {
                                stringResource(R.string.settings_voice_ready)
                            } else {
                                stringResource(R.string.settings_voice_missing_config)
                            },
                            selected = state.activeVoiceModelPath == model.path,
                            onSelect = { viewModel.setActiveVoiceModel(model.path) },
                        )
                    }
                }
            }
        }
        item {
            // Online speech recognition (user, 2026-12-12: keep
            // the Google/system path, but make it switchable to
            // local models). Default ON = current behaviour.
            // OFF = local only with NO silent online fallback;
            // the honest off-state line depends on whether a
            // local model is selected below.
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_voice_online_title)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_voice_online_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(16.dp))
                    VibeSwitch(
                        checked = state.onlineSpeechRecognition,
                        onCheckedChange = viewModel::setOnlineSpeechRecognition,
                    )
                }
                if (!state.onlineSpeechRecognition) {
                    Text(
                        text = stringResource(
                            if (state.activeSttModelPath == null) {
                                R.string.settings_voice_online_off_no_model
                            } else {
                                R.string.settings_voice_online_off_model
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_voice_stt_engine_title)) {
                Text(
                    text = stringResource(R.string.settings_voice_stt_engine_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_voice_stt_title)) {
                Text(
                    text = stringResource(R.string.settings_voice_stt_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.settings_voice_models_folder, state.sttFolderDisplay),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                if (state.sttModels.isEmpty()) {
                    Text(
                        text = stringResource(R.string.settings_voice_stt_empty),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_voice_stt_empty_body,
                            state.sttFolderDisplay,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    // "No speech-to-text model": the mic uses the
                    // system recogniser, and the local engine (when
                    // it lands) has nothing to load.
                    VoiceModelRow(
                        name = stringResource(R.string.settings_voice_stt_none),
                        subtitle = stringResource(R.string.settings_voice_stt_none_body),
                        selected = state.activeSttModelPath == null,
                        onSelect = { viewModel.setActiveSttModel(null) },
                    )
                    for (model in state.sttModels) {
                        VoiceModelRow(
                            name = model.name,
                            subtitle = stringResource(R.string.settings_voice_ready),
                            selected = state.activeSttModelPath == model.path,
                            onSelect = { viewModel.setActiveSttModel(model.path) },
                        )
                    }
                }
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_voice_auto_read_title)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_voice_auto_read_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(16.dp))
                    VibeSwitch(
                        checked = state.voiceAutoRead,
                        onCheckedChange = viewModel::setVoiceAutoRead,
                    )
                }
            }
        }
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_voice_formats_title)) {
                Text(
                    text = stringResource(R.string.settings_voice_formats_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** One voice-model row: radio + name + readiness subtitle. */
@Composable
private fun VoiceModelRow(
    name: String,
    subtitle: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = null, onClick = onSelect)
            .padding(vertical = VibeSpacing.rowVertical),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = name, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        VibeRadio(selected = selected, onClick = onSelect)
    }
}

// ------------------------------------------------------------------- Media

@Composable
fun MediaPage() {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            InfoBanner(stringResource(R.string.settings_media_unavailable))
        }
    }
}

// --------------------------------------------------------------- Interface

@Composable
fun InterfacePage(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onOpenVoice: () -> Unit = {},
) {
    // Explicit, saveable scroll state + keyed items: changing
    // the accent or mode re-themes this page in place, and the
    // list must hold its exact scroll position through the
    // recomposition instead of ticking up/down (user,
    // 2026-12-12).
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap),
    ) {
        // Live preview: a miniature phone showing a chat in the
        // selected theme colour — empty bubbles only, no text,
        // no model pill, no avatar (there is no avatar anywhere
        // in the app any more). It uses the real theme tokens, so
        // it recolours live when the user taps a colour. The
        // bubbles carry no text (user's instruction, like the
        // Muse reference), so the Font size slider below has no
        // size preview in the frame — its label/value is the
        // feedback while dragging. Mode applies live too.
        item(key = "customization-preview") {
            AppearancePreview(
                state = state,
                onModeChange = viewModel::setThemeMode,
                onSurfaceEffectChange = viewModel::setSurfaceEffect,
                onBubbleGradientChange = viewModel::setBubbleGradient,
                onParticleShapeChange = { shape ->
                    // Selecting a shape is the always-on
                    // switch (user, 2026-12-26); Off alone
                    // silences the field everywhere.
                    viewModel.setChatBackground(
                        state.chatBackground.copy(particleShape = shape),
                    )
                },
            )
        }
        item(key = "customization-chatTheme") {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_chat_theme_title)) {
                AccentColorRow(
                    selected = state.accentColor,
                    onSelect = viewModel::setAccentColor,
                )
            }
        }
        // PIPO circle size (user, 2026-12-21): the diameter of
        // the circle the character lives in at the top of the
        // chat. The control sits here, below the preview; the
        // preview above wears the same circle at the same size.
        item(key = "customization-pipoSize") {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_pipo_size)) {
                val options = PipoSize.entries
                val index = options.indexOf(state.pipoSize).coerceAtLeast(0)
                Text(
                    text = stringResource(state.pipoSize.labelRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                VibeSlider(
                    value = index.toFloat(),
                    onValueChange = { value ->
                        viewModel.setPipoSize(options[value.roundToInt().coerceIn(options.indices)])
                    },
                    valueRange = 0f..(options.size - 1).toFloat(),
                    steps = options.size - 2,
                    contentDescription = stringResource(R.string.settings_pipo_size),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    options.forEach { option ->
                        Text(
                            text = stringResource(option.labelRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (option == state.pipoSize) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        item(key = "customization-background") {
            BackgroundSection(state = state, viewModel = viewModel)
        }
        // Font size sits where Avatar size was: directly under
        // Chat theme (preview → Chat theme → Font size; mode is
        // the circular toggle overlapping the preview corner). There is no
        // Avatar size section any more: the app has no avatar.
        item(key = "customization-fontSize") {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_font_size_title)) {
                FontSizeSlider(
                    bodySp = state.chatFontSizeSp,
                    onPreview = viewModel::previewChatFontSizeSp,
                    onSettled = viewModel::setChatFontSizeSp,
                )
            }
        }
        item(key = "customization-reactions") {
            ReactionSection(state = state, viewModel = viewModel)
        }
        item(key = "customization-temperature") {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_temp_unit_title)) {
                Text(
                    text = stringResource(R.string.settings_temp_unit_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                ThemeOption(
                    iconRes = R.drawable.ic_keyline_thermometer,
                    label = stringResource(R.string.settings_temp_unit_celsius),
                    selected = state.temperatureUnit == TemperatureUnit.CELSIUS,
                    onSelect = { viewModel.setTemperatureUnit(TemperatureUnit.CELSIUS) },
                )
                ThemeOption(
                    iconRes = R.drawable.ic_keyline_thermometer,
                    label = stringResource(R.string.settings_temp_unit_fahrenheit),
                    selected = state.temperatureUnit == TemperatureUnit.FAHRENHEIT,
                    onSelect = { viewModel.setTemperatureUnit(TemperatureUnit.FAHRENHEIT) },
                )
                ThemeOption(
                    iconRes = R.drawable.ic_keyline_thermometer,
                    label = stringResource(R.string.settings_temp_unit_kelvin),
                    selected = state.temperatureUnit == TemperatureUnit.KELVIN,
                    onSelect = { viewModel.setTemperatureUnit(TemperatureUnit.KELVIN) },
                )
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_temp_ceiling_title),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_temp_ceiling_value,
                            state.tempRingCeilingCelsius,
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = stringResource(R.string.settings_temp_ceiling_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                VibeSlider(
                    value = state.tempRingCeilingCelsius.toFloat(),
                    onValueChange = { viewModel.setTempRingCeilingCelsius(it.roundToInt()) },
                    valueRange = 35f..70f,
                    steps = 34,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.settings_temp_ceiling_value, 35),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.settings_temp_ceiling_value, 70),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item(key = "customization-voice") {
            SectionCard(shape = RoundedCornerShape(24.dp)) {
                SettingsRow(
                    iconRes = R.drawable.ic_keyline_mic_wide,
                    title = stringResource(R.string.settings_page_voice),
                    subtitle = state.voiceModels.firstOrNull { it.path == state.activeVoiceModelPath }?.name,
                    onClick = onOpenVoice,
                )
            }
        }
        item(key = "customization-app") {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_app_title)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.settings_show_memory),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(16.dp))
                    VibeSwitch(
                        checked = state.showMemoryUsage,
                        onCheckedChange = viewModel::setShowMemoryUsage,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = stringResource(R.string.settings_npu))
                        Text(
                            text = stringResource(R.string.settings_npu_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    VibeSwitch(
                        checked = state.npuEnabled,
                        onCheckedChange = viewModel::setNpuEnabled,
                    )
                }
            }
        }
        item(key = "customization-reset") {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_interface_reset_title)) {
                Text(
                    text = stringResource(R.string.settings_interface_reset_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                VibePrimaryButton(onClick = {
                    viewModel.setThemeMode(ThemeMode.AUTO)
                    viewModel.setAccentColor(AccentColor.SILVER)
                    viewModel.setTemperatureUnit(TemperatureUnit.CELSIUS)
                    viewModel.setAvatarSize(AvatarSize.MEDIUM)
                    viewModel.setChatFontSizeSp(ChatFontSize.MEDIUM.bodySp)
                    viewModel.setShowMemoryUsage(false)
                    viewModel.setDoubleTapLikeEnabled(true)
                    viewModel.setDoubleTapEmoji("❤️")
                    viewModel.setReactionSkinTone(0)
                    viewModel.setReactionHeartColour(HEART_COLOUR_THEME)
                    viewModel.setReactionOrderManual(false)
                    viewModel.setAiReactionsEnabled(false)
                    viewModel.setChatBackground(
                        com.vibelocal.app.data.ChatBackgroundSettings(),
                    )
                    viewModel.setBubbleGradient(true)
                    viewModel.setPipoSize(PipoSize.MEDIUM)
                }) {
                    Text(stringResource(R.string.settings_interface_reset))
                }
            }
        }
    }
}

/**
 * Chat background (Settings -> Customization, user 2026-12-14;
 * cards 2026-12-21): plain/off by default. Shape lives in
 * the top-left circle beside the preview (user, 2026-12-26);
 * Pattern stays here as a full-width card, swiped left/right
 * with the same slow, heavy detent as the thinking wheel:
 * swipe left for the next option (Plain -> Arcs -> ...),
 * right for the previous, one option per swipe however far
 * it goes. The card carries no preview of its own; the live
 * preview at the top of Customization updates as the choice
 * lands. No always-on toggle: a selected shape is always
 * on, Off is inactive (user, 2026-12-26).
 */
@Composable
private fun BackgroundSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val background = state.chatBackground
    SectionCard(
        shape = RoundedCornerShape(24.dp),
        title = stringResource(R.string.settings_background_title),
    ) {
        BackgroundSwipeCard(
            title = stringResource(R.string.settings_background_pattern),
            labels = listOf(
                stringResource(R.string.settings_background_pattern_none),
                stringResource(R.string.settings_background_pattern_arcs),
                stringResource(R.string.settings_background_pattern_semicircles),
                stringResource(R.string.settings_background_pattern_scallops),
                stringResource(R.string.settings_background_pattern_sparks),
            ),
            selectedIndex = background.pattern.ordinal,
            onSelect = { index ->
                viewModel.setChatBackground(
                    background.copy(
                        pattern = BackgroundPattern.entries[index],
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (background.pattern != BackgroundPattern.NONE) {
            Spacer(Modifier.height(12.dp))
            Text(text = stringResource(R.string.settings_background_pattern_colour))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BackgroundChoiceChip(
                    label = stringResource(R.string.settings_background_pattern_colour_theme),
                    selected = background.patternColor == null,
                    onSelect = {
                        viewModel.setChatBackground(background.copy(patternColor = null))
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            AccentColorRow(
                // Null in Theme mode: ringing the current accent
                // too showed two selections at once.
                selected = background.patternColor,
                onSelect = {
                    viewModel.setChatBackground(background.copy(patternColor = it))
                },
            )
        }
    }
}

/**
 * One Shape/Pattern card: title at the top, the chosen option
 * named below it (Plain, Arcs, ...), its neighbours faint at
 * the sides like the thinking wheel laid on its side. Swipe
 * left steps to the next option, right to the previous, with
 * the wheel's heavy feel: the labels follow at a third of
 * the finger, a step needs a long 72 dp drag, one swipe is
 * exactly one option, and settling takes ~1.1 s. Tapping the
 * card advances one option for accessibility. No preview
 * inside the card (user, 2026-12-21); the Customization
 * preview above is the preview.
 */
@Composable
private fun BackgroundSwipeCard(
    title: String,
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    // Virtual position, like the thinking wheel: wrapping
    // continues in the step's own direction instead of
    // spinning back through every option.
    var targetPosition by remember(labels) {
        mutableFloatStateOf(selectedIndex.toFloat())
    }
    LaunchedEffect(selectedIndex, labels) {
        val currentIndex =
            ((targetPosition.roundToInt() % labels.size) + labels.size) % labels.size
        val forwardSteps = (selectedIndex - currentIndex + labels.size) % labels.size
        if (forwardSteps != 0) targetPosition += forwardSteps
    }
    val selectStep: (Int) -> Unit = { direction ->
        if (labels.size > 1) {
            val currentIndex =
                ((targetPosition.roundToInt() % labels.size) + labels.size) % labels.size
            targetPosition += direction
            onSelect((currentIndex + direction + labels.size) % labels.size)
        }
    }
    val positionAnim = remember(labels) { Animatable(selectedIndex.toFloat()) }
    LaunchedEffect(targetPosition, reducedMotion) {
        if (reducedMotion) {
            positionAnim.snapTo(targetPosition)
        } else {
            positionAnim.animateTo(
                targetPosition,
                tween(
                    durationMillis = 1100,
                    easing = CubicBezierEasing(0.65f, 0f, 0.25f, 1f),
                ),
            )
        }
    }
    val density = LocalDensity.current
    val dragThresholdPx = with(density) { 72.dp.toPx() }
    val dragStepPx = with(density) { 56.dp.toPx() }
    var dragTotalPx by remember(labels) { mutableFloatStateOf(0f) }
    var dragging by remember(labels) { mutableStateOf(false) }
    val dragOffsetPx by animateFloatAsState(
        targetValue = if (dragging) dragTotalPx else 0f,
        animationSpec = if (dragging || reducedMotion) {
            snap()
        } else {
            tween(
                durationMillis = 650,
                easing = CubicBezierEasing(0.65f, 0f, 0.25f, 1f),
            )
        },
        label = "backgroundCardDrag",
    )
    // Finger left pulls the next option in from the right.
    val animated = positionAnim.value +
        (-dragOffsetPx / dragStepPx * 0.32f).coerceIn(-0.8f, 0.8f)
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .height(96.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .pointerInput(labels) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragging = true
                        dragTotalPx = 0f
                    },
                    onDragEnd = {
                        val total = dragTotalPx
                        dragging = false
                        dragTotalPx = 0f
                        if (kotlin.math.abs(total) >= dragThresholdPx) {
                            selectStep(if (total < 0f) 1 else -1)
                        }
                    },
                    onDragCancel = {
                        dragging = false
                        dragTotalPx = 0f
                    },
                ) { change, dragAmount ->
                    change.consume()
                    dragTotalPx += dragAmount
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { selectStep(1) }
            .semantics {
                contentDescription = "$title: ${labels[selectedIndex]}"
            }
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = accent,
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        // Option wheel on its side: the chosen label centred
        // and sharp, neighbours faint and tilted at the edges.
        Box(
            modifier = Modifier.fillMaxWidth().height(30.dp),
            contentAlignment = Alignment.Center,
        ) {
            labels.forEachIndexed { index, label ->
                // Nearest virtual copy of this label to the
                // animated position (wrap-safe).
                val base = index.toFloat()
                val copies = listOf(
                    base - labels.size,
                    base,
                    base + labels.size,
                )
                val copy = copies.minByOrNull {
                    kotlin.math.abs(it - animated)
                } ?: base
                val distance = copy - animated
                if (kotlin.math.abs(distance) < 1.6f) {
                    val closeness = (1f - kotlin.math.abs(distance)).coerceIn(0f, 1f)
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            translationX = distance * 76.dp.toPx()
                            alpha = 0.14f + 0.86f * closeness
                            val scale = 0.72f + 0.28f * closeness
                            scaleX = scale
                            scaleY = scale
                            rotationZ = distance * 7f
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        // Accent dot under the chosen option, like the
        // thinking wheel's dot beside the level.
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(accent, CircleShape),
        )
        Spacer(Modifier.weight(1f))
    }
}

/** Pill choice in the switch family: theme bubble fill when
 * selected, calm surface otherwise, no ripple/box. */
@Composable
private fun BackgroundChoiceChip(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
            )
            // Radio semantics: selected must reach TalkBack, not
            // only the colours.
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onSelect,
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

/**
 * Reactions (Settings → Customization). Placed here — not General —
 * because reactions are chat-surface behaviour, grouped with the
 * other chat appearance settings (font size, theme). One section,
 * five controls:
 * - double-tap to like (on/off + which emoji),
 * - skin tone for hand emoji and heart colour (display only — the
 *   stored reaction and the model's note always use the base emoji),
 * - quick-row order (automatic by usage/recency, or manual with
 *   up/down arrows — a drag alternative that works with one pointer
 *   and a screen reader),
 * - AI reactions (experimental, default OFF — the model may end a
 *   reply with a trailing `[react:<emoji>]` marker; missing or
 *   malformed markers never show a reaction).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReactionSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    // Heart actually shown: theme accent's heart by default,
    // the manual pick when one is stored.
    val shownHeart = resolveHeartColour(state.reactionHeartColour, state.accentColor.heartEmoji)
    SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_reactions_title)) {
        Text(
            text = stringResource(R.string.settings_reactions_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = stringResource(R.string.settings_reactions_double_tap))
                Text(
                    text = stringResource(R.string.settings_reactions_double_tap_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.width(16.dp))
            VibeSwitch(
                checked = state.doubleTapLikeEnabled,
                onCheckedChange = viewModel::setDoubleTapLikeEnabled,
            )
        }
        if (state.doubleTapLikeEnabled) {
            Spacer(Modifier.height(8.dp))
            Text(text = stringResource(R.string.settings_reactions_double_tap_emoji))
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (emoji in QUICK_REACTIONS) {
                    ReactionChoiceChip(
                        emoji = displayReaction(emoji, state.reactionSkinTone, shownHeart),
                        selected = state.doubleTapEmoji == emoji,
                        onSelect = { viewModel.setDoubleTapEmoji(emoji) },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(text = stringResource(R.string.settings_reactions_skin_tone))
        Spacer(Modifier.height(8.dp))
        // One shared 6-column grid for skin tones and hearts
        // (user, 2026-12-13: respect the margins and the spacing
        // between the heart buttons): equal cells, equal gaps,
        // flush with the card's content margins on both sides.
        // The Theme pill spans exactly two cells plus one gap, so
        // row 1 (Theme + 4 hearts) and row 2 (6 hearts) align
        // column for column.
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val gap = 8.dp
            val cell = (maxWidth - gap * 5) / 6
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (tone in SKIN_TONE_MODIFIERS.indices) {
                        ReactionChoiceChip(
                            emoji = displayReaction("👍", tone, shownHeart),
                            selected = state.reactionSkinTone == tone,
                            onSelect = { viewModel.setReactionSkinTone(tone) },
                            modifier = Modifier.size(cell),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(text = stringResource(R.string.settings_reactions_heart_colour))
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    // Theme (default): the heart follows the accent
                    // colour live; picking a heart sticks until
                    // Theme is chosen again.
                    Row(
                        modifier = Modifier
                            .width(cell * 2 + gap)
                            .height(cell)
                            .clip(CircleShape)
                            .background(
                                if (state.reactionHeartColour == HEART_COLOUR_THEME) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            )
                            .clickable(interactionSource = null, indication = null) {
                                viewModel.setReactionHeartColour(HEART_COLOUR_THEME)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = state.accentColor.heartEmoji,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.settings_reactions_heart_theme),
                            style = MaterialTheme.typography.labelLarge,
                            // Selected pill fill is primaryContainer, so
                            // its label takes the matching on-colour:
                            // near-white only for BLACK, near-black on
                            // every pastel accent. Unselected sits on
                            // surfaceContainerHigh and keeps onSurface.
                            color = if (state.reactionHeartColour == HEART_COLOUR_THEME) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                    for (heart in HEART_COLOURS.take(4)) {
                        ReactionChoiceChip(
                            emoji = heart,
                            selected = state.reactionHeartColour == heart,
                            onSelect = { viewModel.setReactionHeartColour(heart) },
                            modifier = Modifier.size(cell),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (heart in HEART_COLOURS.drop(4)) {
                        ReactionChoiceChip(
                            emoji = heart,
                            selected = state.reactionHeartColour == heart,
                            onSelect = { viewModel.setReactionHeartColour(heart) },
                            modifier = Modifier.size(cell),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(text = stringResource(R.string.settings_reactions_order))
        OptionRow(
            label = stringResource(R.string.settings_reactions_order_auto),
            selected = !state.reactionOrderManual,
            onSelect = { viewModel.setReactionOrderManual(false) },
        )
        Text(
            text = stringResource(R.string.settings_reactions_order_auto_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        OptionRow(
            label = stringResource(R.string.settings_reactions_order_manual),
            selected = state.reactionOrderManual,
            onSelect = { viewModel.setReactionOrderManual(true) },
        )
        Text(
            text = stringResource(R.string.settings_reactions_order_manual_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.reactionOrderManual) {
            Spacer(Modifier.height(4.dp))
            // Drag to reorder (micro-interactions round): drag a row
            // by its handle; the gap follows the dragged row and the
            // rows it passes glide one slot over 250 ms
            // ease-out-quint. Layout order only changes on drop, so
            // the glide is a pure offset; on drop the offsets snap
            // as the new layout lands exactly where the visuals
            // already are, and on cancel everything settles back.
            // The up/down arrows stay — drag is not reachable for
            // TalkBack/switch users, so the buttons remain the
            // accessible path. The order persists through the same
            // prefs path as the arrows.
            val rowHeight = 48.dp
            val rowHeightPx = with(LocalDensity.current) { rowHeight.toPx() }
            var draggedEmoji by remember { mutableStateOf<String?>(null) }
            var settlingEmoji by remember { mutableStateOf<String?>(null) }
            var dropSnap by remember { mutableStateOf(false) }
            var dragStartIndex by remember { mutableStateOf(0) }
            var dragOffsetPx by remember { mutableFloatStateOf(0f) }
            val order = state.reactionManualOrder
            val targetIndex = (dragStartIndex +
                (dragOffsetPx / rowHeightPx).roundToInt())
                .coerceIn(order.indices)
            // The gesture detector is keyed by emoji only (re-keying
            // mid-drag would cancel it), so its callbacks read the
            // latest values through updated-state holders.
            val currentOrder by rememberUpdatedState(order)
            val currentTarget by rememberUpdatedState(targetIndex)
            val currentStart by rememberUpdatedState(dragStartIndex)
            Column {
                for ((index, emoji) in order.withIndex()) {
                    key(emoji) {
                        val isDragged = draggedEmoji == emoji
                        val shift = when {
                            draggedEmoji == null || isDragged -> 0
                            dragStartIndex < targetIndex &&
                                index in (dragStartIndex + 1)..targetIndex -> -1
                            targetIndex < dragStartIndex &&
                                index in targetIndex until dragStartIndex -> 1
                            else -> 0
                        }
                        val offsetTargetPx = when {
                            isDragged -> dragOffsetPx
                            emoji == settlingEmoji -> 0f
                            else -> shift * rowHeightPx
                        }
                        val reduced = rememberReducedMotion()
                        val animatedOffsetPx by animateFloatAsState(
                            targetValue = offsetTargetPx,
                            animationSpec = if (isDragged || dropSnap || reduced) {
                                snap()
                            } else {
                                tween(250, easing = EaseOutQuint)
                            },
                            label = "reactionRowOffset",
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                                .zIndex(if (isDragged) 1f else 0f)
                                .offset { IntOffset(0, animatedOffsetPx.roundToInt()) }
                                .background(
                                    if (isDragged) kimiSoftSurfaceColor()
                                    else Color.Transparent,
                                    RoundedCornerShape(12.dp),
                                ),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_keyline_more_vertical),
                                contentDescription = stringResource(
                                    R.string.settings_reactions_drag,
                                ),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(44.dp)
                                    .padding(10.dp)
                                    .pointerInput(emoji) {
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                draggedEmoji = emoji
                                                settlingEmoji = null
                                                dropSnap = false
                                                dragStartIndex = currentOrder.indexOf(emoji)
                                                dragOffsetPx = 0f
                                            },
                                            onDragEnd = {
                                                if (currentTarget != currentStart) {
                                                    val reordered = currentOrder.toMutableList().apply {
                                                        removeAt(currentStart)
                                                        add(currentTarget, emoji)
                                                    }
                                                    dropSnap = true
                                                    viewModel.setReactionManualOrder(reordered)
                                                } else {
                                                    settlingEmoji = emoji
                                                }
                                                draggedEmoji = null
                                            },
                                            onDragCancel = {
                                                settlingEmoji = emoji
                                                draggedEmoji = null
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffsetPx += dragAmount
                                            },
                                        )
                                    },
                            )
                            Text(
                                text = displayReaction(
                                    emoji,
                                    state.reactionSkinTone,
                                    shownHeart,
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.size(44.dp).padding(start = 12.dp),
                            )
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = { viewModel.moveReactionInManualOrder(emoji, up = true) },
                                enabled = index > 0,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_keyline_arrow_up),
                                    contentDescription = stringResource(
                                        R.string.settings_reactions_move_up,
                                    ),
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            IconButton(
                                onClick = { viewModel.moveReactionInManualOrder(emoji, up = false) },
                                enabled = index < order.lastIndex,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_keyline_arrow_up),
                                    contentDescription = stringResource(
                                        R.string.settings_reactions_move_down,
                                    ),
                                    modifier = Modifier
                                        .size(24.dp)
                                        .rotate(180f),
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = stringResource(R.string.settings_reactions_ai))
                Text(
                    text = stringResource(R.string.settings_reactions_ai_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.width(16.dp))
            VibeSwitch(
                checked = state.aiReactionsEnabled,
                onCheckedChange = viewModel::setAiReactionsEnabled,
            )
        }
    }
}

/** One emoji choice (double-tap emoji, skin tone, heart colour).
 * 44 dp by default; the skin-tone/heart grid passes its cell size
 * so every button shares the grid's margins and gaps. */
@Composable
private fun ReactionChoiceChip(
    emoji: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier.size(44.dp),
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
            )
            .clickable(interactionSource = null, indication = null, onClick = onSelect),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = emoji,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** Shared outline thickness: preview phone frame and its mode
 * toggle wear exactly the same stroke (user, 2026-12-13). */
private val PreviewFrameStroke = 2.5.dp

/**
 * Live preview: a miniature phone frame like the Muse app's
 * Appearance preview (measured from the reference, 2026-12-12:
 * frame 191 dp wide, ~30 dp top corners, bottom edge cut square,
 * ~2.5 dp outline in the selected accent; bubbles inset 8 dp,
 * 6 dp apart) — but with NO mascot and no name label, by the
 * user's instruction. Inside, the reference's bubble arrangement:
 * grey assistant, accent user, grey pill, accent pill, and a grey
 * bubble cut off at the frame's bottom edge. The bubbles are
 * EMPTY, like the reference (user, 2026-12-12: remove the texts
 * from inside it, fade its bottom too, no bottom border) — so
 * the Font size slider below no longer previews size in the
 * frame; its label/value updates live instead. The outline is
 * drawn on the top and sides ONLY (no bottom border segment),
 * and the whole frame — outline, background and bubbles — fades
 * out over its bottom 60 dp via an alpha mask, so the side
 * lines dissolve instead of ending in a hard cut. The frame
 * outline and user bubbles recolour live with the Chat theme.
 * Without the mascot zone the frame is 210 dp tall instead of
 * the reference's 228 dp visible height, so the bottom bubble
 * still cuts at ~32 dp (inside the fade). Real theme tokens
 * throughout (assistant surfaceContainerHigh, user
 * primaryContainer = the accent bubble), so what the user sees
 * is what the chat will look like.
 */
@Composable
private fun AppearancePreview(
    state: SettingsUiState,
    onModeChange: (ThemeMode) -> Unit,
    onSurfaceEffectChange: (SurfaceEffect) -> Unit,
    onBubbleGradientChange: (Boolean) -> Unit,
    onParticleShapeChange: (ParticleShape) -> Unit,
) {
    val frameShape = RoundedCornerShape(
        topStart = 30.dp,
        topEnd = 30.dp,
        bottomStart = 0.dp,
        bottomEnd = 0.dp,
    )
    // ring, not bubble: the SILVER bubble (#D9DDE2) is
    // near-invisible as an outline on the light page; the ring
    // is the same colour a shade deeper.
    val ring = state.accentColor.ring
    val frameSurface = MaterialTheme.colorScheme.surface
    // Sample composer capsule over the bubbles (user,
    // 2026-12-13): recorded bubble backdrop + the real glass
    // material, so Glass vs Frosted is visible live here.
    val previewBackdrop = rememberGraphicsLayer()
    // Plain holder, NOT snapshot state: this preview sits in the
    // scrolling Settings page, so its window position changes on
    // every scroll frame — as snapshot state read in composition
    // it recomposed the whole preview per frame (the chat-bubble
    // bug, Settings edition). The glass backdrop reads it in the
    // draw phase via the provider below.
    val previewOrigin = remember {
        object { var value = Offset.Zero }
    }
    val previewGlass = rememberVibeGlass(bodyAlphaLight = 0.58f, bodyAlphaDark = 0.54f)
    // Same gate as the chat surfaces: the backdrop blur needs
    // API 31+ (below that Glass.kt has no blur to apply and the
    // recorded bubbles would show sharp through the capsule),
    // and under Frosted nothing is recorded at all — the
    // near-opaque body carries the capsule, CPU stays free.
    val previewBackdropActive = state.surfaceEffect == SurfaceEffect.GLASS &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // The corner toggles overlap the frame by 18 dp at the
    // top and 28 dp at each side. Reserve that overlap in
    // the measured bounds instead of drawing it with negative
    // offsets outside the preview box: the settings list
    // clips at its top edge, so the overflow half of each
    // circle was cut off flat (user screenshot, 2026-12-14).
    // The extra 8 dp above is breathing room for the soft
    // shadow so it is not shaved by the list edge either.
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The preview phone is always centred on the page
        // (user, 2026-12-24). The two outside circles flank it
        // symmetrically: the chat-bubbles toggle on the right
        // and a matching, still-inactive circle on the left.
        // They shrink a little (56 -> at most 48 dp, less on
        // narrow screens) so nothing touches or clips at the
        // page edge; the frame itself never moves off centre.
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(260.dp)) {
        val outsideDiameter = ((maxWidth - 190.dp) / 2 - 34.dp)
            .coerceIn(36.dp, 48.dp)
        val outsideCenter = 127.dp + outsideDiameter / 2
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = 18.dp)
                .width(190.dp)
                .height(242.dp)
                .onGloballyPositioned { previewOrigin.value = it.positionInWindow() }
                .previewBottomFade(60.dp)
                .background(frameSurface, frameShape)
                .drawBehind {
                    // Top + sides only — deliberately NO bottom
                    // segment. Inset by half the stroke so the
                    // line sits inside the frame bounds; the
                    // corner arcs keep the outer radius at 30 dp.
                    val stroke = PreviewFrameStroke.toPx()
                    val inset = stroke / 2f
                    val corner = 30.dp.toPx()
                    val arc = corner - inset
                    val path = Path().apply {
                        moveTo(inset, size.height)
                        lineTo(inset, corner)
                        arcTo(
                            rect = Rect(inset, inset, inset + 2f * arc, inset + 2f * arc),
                            startAngleDegrees = 180f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                        lineTo(size.width - corner, inset)
                        arcTo(
                            rect = Rect(
                                size.width - inset - 2f * arc,
                                inset,
                                size.width - inset,
                                inset + 2f * arc,
                            ),
                            startAngleDegrees = 270f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                        lineTo(size.width - inset, size.height)
                    }
                    drawPath(path = path, color = ring, style = Stroke(width = stroke))
                },
        ) {
            // Chat background dressing, live in the preview
            // (user, 2026-12-14): the tiled pattern and the
            // rising shapes behind the sample bubbles, at
            // preview scale. Plain/off shows nothing extra.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // Inset by the frame stroke: the outline is
                    // drawn behind this layer, so without the
                    // inset rising shapes paint over the line
                    // itself (user screenshot, 2026-12-14).
                    .padding(
                        start = PreviewFrameStroke,
                        end = PreviewFrameStroke,
                        top = PreviewFrameStroke,
                    )
                    .clip(frameShape),
            ) {
                ChatBackgroundPattern(
                    settings = state.chatBackground,
                    modifier = Modifier.fillMaxSize(),
                    tileDp = 36f,
                    // The frame's own 60 dp bottom fade already
                    // dissolves the pattern with the bubbles.
                    fadeBottomEdge = false,
                )
                if (state.chatBackground.particleShape != ParticleShape.NONE) {
                RisingParticles(
                    // The preview always shows the chosen shape
                    // rising, exactly like the chat: a selected
                    // shape is always on (user, 2026-12-26).
                    active = true,
                    paused = false,
                    modifier = Modifier.fillMaxSize(),
                    shape = state.chatBackground.particleShape,
                )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(frameShape)
                    .drawWithContent {
                        drawContent()
                        if (previewBackdropActive) {
                            previewBackdrop.record(
                                size = IntSize(
                                    size.width.roundToInt(),
                                    size.height.roundToInt(),
                                ),
                            ) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    }
                    .padding(start = 8.dp, end = 8.dp, top = state.pipoSize.sizeDp + 20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PreviewBubble(
                    width = 163.dp,
                    height = 59.dp,
                    radius = 16.dp,
                    accent = false,
                    gradient = state.bubbleGradient,
                    modifier = Modifier.align(Alignment.Start),
                )
                PreviewBubble(
                    width = 134.dp,
                    height = 42.dp,
                    radius = 16.dp,
                    accent = true,
                    gradient = state.bubbleGradient,
                    modifier = Modifier.align(Alignment.End),
                )
                PreviewBubble(
                    width = 147.dp,
                    height = 21.dp,
                    radius = 11.dp,
                    accent = false,
                    gradient = state.bubbleGradient,
                    modifier = Modifier.align(Alignment.Start),
                )
                PreviewBubble(
                    width = 131.dp,
                    height = 20.dp,
                    radius = 10.dp,
                    accent = true,
                    gradient = state.bubbleGradient,
                    modifier = Modifier.align(Alignment.End),
                )
                // Cut off by the frame's bottom edge, like the
                // reference: taller than the space left (32 dp),
                // and dissolving into the bottom fade.
                PreviewBubble(
                    width = 163.dp,
                    height = 64.dp,
                    radius = 16.dp,
                    accent = false,
                    gradient = state.bubbleGradient,
                    modifier = Modifier.align(Alignment.Start),
                )
            }
        }
        // Sample capsule floating over the bubbles, like the
        // real composer: under Glass the bubbles blur/refract
        // through it; under Frosted it is the near-opaque menu
        // material. Same tokens/material as chat.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 38.dp)
                .width(150.dp)
                .height(36.dp)
                // Shadow first, rim last: vibeGlassEdge bundled
                // both, so the rim sat under the container fill
                // painted after it and was muted away (the
                // lava-disc bug class, user 2026-12-18).
                .then(kimiSoftShadow(CircleShape, 28.dp))
                .background(previewGlass.container, CircleShape)
                .vibeGlassBackdrop(
                    previewBackdrop,
                    { previewOrigin.value },
                    previewBackdropActive,
                    CircleShape,
                    18.dp,
                )
                .vibeGlassSheen(previewGlass, CircleShape)
                .border(width = 0.75.dp, brush = previewGlass.rim, shape = CircleShape)
                .padding(start = 10.dp, end = 4.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_keyline_plus),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.chat_input_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(start = 6.dp),
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_arrow_up),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        // Empty circle at the top centre of the preview
        // (user, 2026-12-21): the same circle and exact
        // diameter the chat top bar wears, so the size picked
        // in the section below is what is seen here, but with
        // no character inside it. PIPO stays in the chat.
        PipoCircle(
            diameter = state.pipoSize.sizeDp,
            ring = ring,
            showCharacter = false,
            modifier = Modifier
                .align(Alignment.TopCenter)
                // Inside the frame, at the top of the chat
                // preview area (frame top is y=18 in this box),
                // never sitting on the frame's top line (user,
                // 2026-12-23). The frame is centred, so the
                // circle needs no sideways offset.
                .offset(y = 28.dp)
                .zIndex(1f),
        )
        // Corner circles sit centred on the frame's top
        // corners: surface effect left, moon right in its
        // original place (user, 2026-12-23).
        SurfaceEffectToggle(
            effect = state.surfaceEffect,
            ring = ring,
            onEffectChange = onSurfaceEffectChange,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(x = (-95).dp)
                .zIndex(1f),
        )
        ModeCycleToggle(
            mode = state.themeMode,
            ring = ring,
            onModeChange = onModeChange,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(x = 95.dp)
                .zIndex(1f),
        )
        // Matching outside circles (user, 2026-12-24/26):
        // chat-bubbles on the right, and the Shape selector
        // in the once-empty left circle. Same diameter, same
        // distance from centre.
        ShapeCycleToggle(
            shape = state.chatBackground.particleShape,
            ring = ring,
            diameter = outsideDiameter,
            onShapeChange = onParticleShapeChange,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(x = -outsideCenter)
                .zIndex(1f),
        )
        BubbleGradientToggle(
            gradient = state.bubbleGradient,
            ring = ring,
            diameter = outsideDiameter,
            onGradientChange = onBubbleGradientChange,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(x = outsideCenter)
                .zIndex(1f),
        )
        }
    Text(
        text = stringResource(R.string.settings_surface_effect_title) + " · " +
            stringResource(
                if (state.surfaceEffect == SurfaceEffect.GLASS) {
                    R.string.settings_surface_effect_glass
                } else {
                    R.string.settings_surface_effect_frosted
                },
            ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
    // Chat-bubbles label directly under the Surface effect
    // label, same size (user, 2026-12-23); the toggle itself
    // sits top-right outside the preview.
    Text(
        text = stringResource(R.string.settings_bubble_gradient_title) + " · " +
            stringResource(
                if (state.bubbleGradient) {
                    R.string.settings_bubble_gradient_gradient
                } else {
                    R.string.settings_bubble_gradient_flat
                },
            ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
    // Shape label under the Chat-bubbles label, same size:
    // the selector is the top-left circle beside the preview.
    Text(
        text = stringResource(R.string.settings_background_shape) + " · " +
            stringResource(particleShapeLabelRes(state.chatBackground.particleShape)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
    }
}

/** Label resource for one background particle shape. */
private fun particleShapeLabelRes(shape: ParticleShape): Int = when (shape) {
    ParticleShape.NONE -> R.string.settings_background_shape_none
    ParticleShape.CIRCLE -> R.string.settings_background_shape_circle
    ParticleShape.HEART -> R.string.settings_background_shape_heart
    ParticleShape.STAR -> R.string.settings_background_shape_star
    ParticleShape.SNOWFLAKE -> R.string.settings_background_shape_snowflake
}

/**
 * Shape selector in the top-left circle beside the preview
 * (user, 2026-12-26, moved out of the Chat background card):
 * the circle wears the real icon of the current shape, a
 * heart, a circle, the four-point star, a snowflake, or the
 * ban mark for Off. Tap cycles Off -> Circles -> Hearts ->
 * Stars -> Snowflakes -> Off; the preview field and the
 * chat follow live. Same design language as the other
 * preview circles: surface, accent ring, soft shadow, no
 * ripple, primary icon readable in both themes.
 */
@Composable
private fun ShapeCycleToggle(
    shape: ParticleShape,
    ring: Color,
    diameter: Dp,
    onShapeChange: (ParticleShape) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val entries = ParticleShape.entries
    val next = entries[(shape.ordinal + 1) % entries.size]
    val description = stringResource(R.string.settings_background_shape) +
        ": " + stringResource(particleShapeLabelRes(shape)) +
        " → " + stringResource(particleShapeLabelRes(next))
    Box(
        modifier = modifier
            .size(diameter)
            .then(kimiSoftShadow(CircleShape, elevation = 18.dp, strength = 1.4f))
            .background(MaterialTheme.colorScheme.surface, CircleShape)
            .border(PreviewFrameStroke, ring, CircleShape)
            .clickable(interactionSource = null, indication = null, role = Role.Button) {
                onShapeChange(next)
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = shape,
            transitionSpec = {
                if (reduced) {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                } else {
                    (scaleIn(tween(500, delayMillis = 200)) +
                        fadeIn(tween(500, delayMillis = 200))) togetherWith
                        (scaleOut(tween(500)) + fadeOut(tween(500)))
                }
            },
            label = "shapeIcon",
        ) { current ->
            Icon(
                painter = painterResource(
                    when (current) {
                        ParticleShape.NONE -> R.drawable.ic_keyline_circle_ban
                        ParticleShape.CIRCLE -> R.drawable.ic_keyline_circle
                        ParticleShape.HEART -> R.drawable.ic_keyline_heart
                        ParticleShape.STAR -> R.drawable.ic_keyline_spark
                        ParticleShape.SNOWFLAKE -> R.drawable.ic_keyline_snowflake
                    },
                ),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(diameter * 0.52f),
            )
        }
    }
}

/**
 * Circular bubble-fill toggle outside the preview's right
 * corner, same design language as the corner toggles:
 * surface circle, accent ring, soft shadow, no ripple.
 * Inside sits a miniature chat bubble filled exactly as the
 * real bubbles are, theme gradient or flat pastel, so the
 * icon IS the state. Tap flips it; the preview bubbles and
 * the chat follow live.
 */
@Composable
private fun BubbleGradientToggle(
    gradient: Boolean,
    ring: Color,
    diameter: Dp,
    onGradientChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val description = stringResource(R.string.settings_bubble_gradient_title) +
        ": " + stringResource(
            if (gradient) {
                R.string.settings_bubble_gradient_gradient
            } else {
                R.string.settings_bubble_gradient_flat
            },
        ) + " → " + stringResource(
            if (gradient) {
                R.string.settings_bubble_gradient_flat
            } else {
                R.string.settings_bubble_gradient_gradient
            },
        )
    Box(
        modifier = modifier
            .size(diameter)
            .then(kimiSoftShadow(CircleShape, elevation = 18.dp, strength = 1.4f))
            .background(MaterialTheme.colorScheme.surface, CircleShape)
            .border(PreviewFrameStroke, ring, CircleShape)
            .clickable(interactionSource = null, indication = null, role = Role.Button) {
                onGradientChange(!gradient)
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = gradient,
            transitionSpec = {
                if (reduced) {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                } else {
                    (scaleIn(tween(500, delayMillis = 200)) +
                        fadeIn(tween(500, delayMillis = 200))) togetherWith
                        (scaleOut(tween(500)) + fadeOut(tween(500)))
                }
            },
            label = "bubbleGradientIcon",
        ) { current ->
            val bubble = MaterialTheme.colorScheme.primaryContainer
            Box(
                modifier = Modifier
                    .width(diameter * 0.55f)
                    .height(diameter * 0.44f)
                    .clip(
                        RoundedCornerShape(
                            topStart = 9.dp,
                            topEnd = 9.dp,
                            bottomStart = 9.dp,
                            bottomEnd = 3.dp,
                        ),
                    )
                    .then(
                        if (current) {
                            Modifier.background(
                                bubbleGradientBrush(
                                    bubble,
                                    LocalVibeDark.current,
                                ),
                            )
                        } else {
                            Modifier.background(bubble)
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(3) {
                        Box(
                            modifier = Modifier
                                .size(4.dp)
                                .background(
                                    MaterialTheme.colorScheme
                                        .onPrimaryContainer,
                                    CircleShape,
                                ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Circular Glass/Frosted toggle overlapping the preview
 * frame's top-left corner, mirroring the mode toggle
 * top-right (user, 2026-12-13): tap cycles the surface
 * effect and the sample capsule in the frame shows it live.
 * Same design language: surface circle, accent ring in the
 * frame's stroke, primary icon, spin/scale swap, no ripple.
 */
@Composable
private fun SurfaceEffectToggle(
    effect: SurfaceEffect,
    ring: Color,
    onEffectChange: (SurfaceEffect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val next = if (effect == SurfaceEffect.GLASS) {
        SurfaceEffect.FROSTED
    } else {
        SurfaceEffect.GLASS
    }
    fun label(e: SurfaceEffect): Int = if (e == SurfaceEffect.GLASS) {
        R.string.settings_surface_effect_glass
    } else {
        R.string.settings_surface_effect_frosted
    }
    val description = stringResource(R.string.settings_surface_effect_title) +
        ": " + stringResource(label(effect)) +
        " → " + stringResource(label(next))
    Box(
        modifier = modifier
            .size(56.dp)
            .then(kimiSoftShadow(CircleShape, elevation = 18.dp, strength = 1.4f))
            .background(MaterialTheme.colorScheme.surface, CircleShape)
            .border(PreviewFrameStroke, ring, CircleShape)
            .clickable(interactionSource = null, indication = null, role = Role.Button) {
                onEffectChange(next)
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = effect,
            transitionSpec = {
                if (reduced) {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                } else {
                    (scaleIn(tween(500, delayMillis = 200)) +
                        fadeIn(tween(500, delayMillis = 200))) togetherWith
                        (scaleOut(tween(500)) + fadeOut(tween(500)))
                }
            },
            label = "surfaceEffectIcon",
        ) { current ->
            val spin = remember(current) {
                Animatable(if (reduced) 0f else 360f)
            }
            LaunchedEffect(current) {
                if (!reduced) spin.animateTo(0f, tween(500, delayMillis = 200))
            }
            Icon(
                painter = painterResource(
                    if (current == SurfaceEffect.GLASS) {
                        R.drawable.ic_keyline_sparkles
                    } else {
                        R.drawable.ic_keyline_circle_dashed
                    },
                ),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(28.dp)
                    .graphicsLayer { rotationZ = spin.value },
            )
        }
    }
}

/**
 * Circular three-state mode toggle overlapping the preview
 * frame's top-right corner, replacing the old Mode radio card
 * (user, 2026-12-13). Pattern adapted from uiverse.io
 * massive-quail-70 (Creatlydev): a 56 dp white circle with a
 * very soft wide shadow, the icon rotating a full turn while
 * scaling out as the next rotates/scales in (500 ms, 200 ms
 * delay on the incoming icon). Extended from two states to
 * three: Light (sun) → Dark (moon) → System (smartphone) →
 * Light. Colours are ours: surface circle in both themes,
 * accent ring edge, primary icon; no selection box, no
 * ripple. Reduced motion snaps.
 */
@Composable
private fun ModeCycleToggle(
    mode: ThemeMode,
    ring: Color,
    onModeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val next = when (mode) {
        ThemeMode.LIGHT -> ThemeMode.DARK
        ThemeMode.DARK -> ThemeMode.AUTO
        ThemeMode.AUTO -> ThemeMode.LIGHT
    }
    fun label(m: ThemeMode): Int = when (m) {
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
        ThemeMode.AUTO -> R.string.settings_theme_system
    }
    val description = stringResource(
        R.string.settings_mode_cycle,
        stringResource(label(mode)),
        stringResource(label(next)),
    )
    Box(
        modifier = modifier
            .size(56.dp)
            .then(kimiSoftShadow(CircleShape, elevation = 18.dp, strength = 1.4f))
            .background(MaterialTheme.colorScheme.surface, CircleShape)
            // Exactly the preview frame's outline: same shared
            // stroke thickness, same ring colour.
            .border(PreviewFrameStroke, ring, CircleShape)
            .clickable(interactionSource = null, indication = null, role = Role.Button) { onModeChange(next) }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = mode,
            transitionSpec = {
                if (reduced) {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                } else {
                    (scaleIn(tween(500, delayMillis = 200)) +
                        fadeIn(tween(500, delayMillis = 200))) togetherWith
                        (scaleOut(tween(500)) + fadeOut(tween(500)))
                }
            },
            label = "modeIcon",
        ) { current ->
            // Incoming icon spins a full turn as it scales in,
            // like the reference; reduced motion starts settled.
            val spin = remember(current) {
                Animatable(if (reduced) 0f else -360f)
            }
            LaunchedEffect(current) {
                if (!reduced) spin.animateTo(0f, tween(500, delayMillis = 200))
            }
            Icon(
                painter = painterResource(
                    when (current) {
                        ThemeMode.LIGHT -> R.drawable.ic_keyline_sun
                        ThemeMode.DARK -> R.drawable.ic_keyline_moon
                        ThemeMode.AUTO -> R.drawable.ic_keyline_smartphone
                    },
                ),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .size(28.dp)
                    .graphicsLayer { rotationZ = spin.value },
            )
        }
    }
}

/**
 * Fades the bottom [fadeHeight] of the preview frame to fully
 * transparent — outline, frame background and bubbles together —
 * with an alpha mask drawn into an offscreen layer (the same
 * pattern as the chat list's fading edges), so it dissolves into
 * whatever page background sits behind it in either theme
 * instead of ending in a hard cut or a bottom border line.
 */
private fun Modifier.previewBottomFade(fadeHeight: Dp): Modifier = drawWithContent {
    val fadePx = fadeHeight.toPx()
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(0f, 0f, size.width, size.height), Paint())
        drawContent()
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Black,
                1f to Color.Transparent,
                startY = size.height - fadePx,
                endY = size.height,
            ),
            blendMode = BlendMode.DstIn,
        )
        canvas.restore()
    }
}

/** One fixed-size EMPTY bubble in the [AppearancePreview] frame. */
@Composable
private fun PreviewBubble(
    width: Dp,
    height: Dp,
    radius: Dp,
    accent: Boolean,
    gradient: Boolean,
    modifier: Modifier = Modifier,
) {
    // Same fill rule as the real chat bubbles, so the preview
    // shows the gradient/flat choice live (user, 2026-12-21).
    val color = if (accent) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Box(
        modifier = modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(radius))
            .then(
                if (gradient) {
                    Modifier.background(
                        bubbleGradientBrush(color, LocalVibeDark.current),
                    )
                } else {
                    Modifier.background(color)
                },
            ),
    )
}

/** A label + radio row with no icon (reactions order). */
@Composable
private fun OptionRow(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = null, indication = null, onClick = onSelect)
            .padding(vertical = VibeSpacing.rowVertical),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
        )
        VibeRadio(selected = selected, onClick = onSelect)
    }
}

/**
 * Font size as a horizontal bar with five named stops (XS / S / M /
 * L / XL). The thumb snaps to the nearest stop; the current size
 * name is shown above the bar, and the stops are labelled below it.
 * Dragging updates the label/value above the bar live (the
 * preview frame's bubbles are empty, so it cannot show the
 * size); the value is persisted when the thumb is released and
 * applies to chat text and the composer input.
 */
@Composable
private fun FontSizeSlider(
    bodySp: Float,
    onPreview: (Float) -> Unit,
    onSettled: (Float) -> Unit,
) {
    val stops = ChatFontSize.STOPS
    val current = ChatFontSize.nearest(bodySp)
    val index = stops.indexOf(current)
    // Edge-aware value label (micro-interactions round): the label
    // rides above the thumb, but its offset is clamped so it never
    // leaves the slider's container at either end stop.
    val density = LocalDensity.current
    var labelWidthPx by remember { mutableFloatStateOf(0f) }
    val reduced = rememberReducedMotion()
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
    ) {
        val containerPx = with(density) { maxWidth.toPx() }
        // The M3 thumb centre travels inset by ~10 dp at each end.
        val insetPx = with(density) { 10.dp.toPx() }
        val fraction = if (stops.size > 1) index.toFloat() / (stops.size - 1) else 0f
        val thumbCentrePx = insetPx + fraction * (containerPx - 2 * insetPx)
        val targetOffsetPx = (thumbCentrePx - labelWidthPx / 2f)
            .coerceIn(0f, (containerPx - labelWidthPx).coerceAtLeast(0f))
        val labelOffsetPx by animateFloatAsState(
            targetValue = targetOffsetPx,
            animationSpec = if (reduced) snap() else tween(160, easing = EaseOutQuint),
            label = "fontSizeLabel",
        )
        // 14.5 stays "14.5 sp" (was truncated to "14 sp" by toInt()).
        val spText = if (current.bodySp % 1f == 0f) {
            current.bodySp.toInt().toString()
        } else {
            current.bodySp.toString()
        }
        Box(
            modifier = Modifier
                .offset { IntOffset(labelOffsetPx.roundToInt(), 0) }
                .clip(RoundedCornerShape(999.dp))
                .background(kimiSoftSurfaceColor())
                .onSizeChanged { labelWidthPx = it.width.toFloat() }
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Text(
                text = "${stringResource(current.labelRes)} · $spText sp",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
    }
    // Latest previewed stop, tracked locally so a tap animation
    // settles (persists) the stop it landed on even before the
    // preview state has recomposed this slider.
    var latestIndex by remember { mutableStateOf(index) }
    LaunchedEffect(index) { latestIndex = index }
    VibeSlider(
        value = index.toFloat(),
        onValueChange = { value ->
            val snapped = value.roundToInt().coerceIn(stops.indices)
            latestIndex = snapped
            onPreview(stops[snapped].bodySp)
        },
        valueRange = 0f..(stops.size - 1).toFloat(),
        steps = stops.size - 2,
        onValueChangeFinished = { onSettled(stops[latestIndex].bodySp) },
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        for (stop in stops) {
            Text(
                text = stop.shortLabel,
                style = MaterialTheme.typography.bodySmall,
                color = if (stop == current) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

/**
 * A label + icon row with the design-system radio ([VibeRadio]):
 * selected fills with the theme bubble pastel and the scribble
 * check draws in — never the old black circle (user, 2026-12-12).
 * The row is a
 * `selectable` with the RadioButton role, so TalkBack announces
 * the selected state. Used by Mode and by Temperature unit.
 */
@Composable
private fun ThemeOption(
    iconRes: Int,
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                onClick = onSelect,
                role = Role.RadioButton,
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            )
            .padding(vertical = VibeSpacing.rowVertical),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            modifier = Modifier.weight(1f),
        )
        VibeRadio(selected = selected, onClick = null)
    }
}

/**
 * Customization colour picker: one circle per [AccentColor], showing
 * its bubble colour, in a single row like the Muse app's. The
 * selected circle gets a thin ring in a slightly deeper shade of
 * itself ([AccentColor.ring]) with a gap — no checkmark, like
 * Muse's. Tapping re-themes the running app immediately — no
 * restart. TalkBack announces the colour name and the selected
 * state via the RadioButton role.
 *
 * Sizing is set by the 390 px width: the row gets 326 dp (page
 * 16 dp + card 16 dp padding each side), so with ten colours
 * (pastel RED added 2026-12-13) the dots are 29 dp. The row
 * is SpaceBetween — first and last dots flush with the card
 * content edges, like the Mode rows and the Font size stop
 * labels below — so the left and right margins are equal
 * (16 dp from the card edge) and the leftover width spreads
 * evenly between the dots ((326 - 10 x 29) / 9 = 4 dp gaps
 * at 390 dp). Selected: 29 dp total, 2 dp ring, 21 dp dot,
 * so a 2 dp gap shows the
 * card surface between ring and dot.
 */
@Composable
private fun AccentColorRow(
    // Nullable: the pattern-colour row has a Theme mode where
    // no swatch is the selection.
    selected: AccentColor?,
    onSelect: (AccentColor) -> Unit,
) {
    Row(
        modifier = Modifier.selectableGroup().fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        for (color in AccentColor.entries) {
            val isSelected = color == selected
            // accentName is @Composable (stringResource), so it cannot
            // run inside the semantics {} lambda — resolve it here, in
            // the Row's composable content, and pass the plain
            // string in.
            val description = accentName(color)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(29.dp)
                    .clip(CircleShape)
                    .then(
                        when {
                            isSelected -> Modifier.border(
                                width = 2.dp,
                                // Black's own ring sinks into the dark card;
                                // a neutral light ring keeps the selection
                                // readable without changing the swatch fill.
                                color = if (color == AccentColor.BLACK && LocalVibeDark.current) {
                                    Color(0xFFAEAEB2)
                                } else {
                                    color.ring
                                },
                                shape = CircleShape,
                            )
                            // Unselected black also needs an outline in
                            // dark mode, or the dot is invisible on the card.
                            color == AccentColor.BLACK && LocalVibeDark.current ->
                                Modifier.border(
                                    width = 1.5.dp,
                                    color = Color(0xFF8E8E93),
                                    shape = CircleShape,
                                )
                            else -> Modifier
                        },
                    )
                    .selectable(
                        selected = isSelected,
                        onClick = { onSelect(color) },
                        role = Role.RadioButton,
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                    )
                    .semantics { contentDescription = description },
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isSelected) 21.dp else 29.dp)
                        .clip(CircleShape)
                        .background(color.bubbleFor(LocalVibeDark.current)),
                )
            }
        }
    }
}

@Composable
private fun accentName(color: AccentColor): String = stringResource(
    when (color) {
        AccentColor.SILVER -> R.string.accent_silver
        AccentColor.YELLOW -> R.string.accent_yellow
        AccentColor.ICE -> R.string.accent_ice
        AccentColor.BLACK -> R.string.accent_black
        AccentColor.BEIGE -> R.string.accent_beige
        AccentColor.OLIVE -> R.string.accent_olive
        AccentColor.LAVENDER -> R.string.accent_lavender
        AccentColor.PINK -> R.string.accent_pink
        AccentColor.PEACH -> R.string.accent_peach
        AccentColor.RED -> R.string.accent_red
    },
)

// ---------------------------------------------------------------- Language

/**
 * Settings → Language: System default, then English, Chinese,
 * German, French, Spanish, Japanese, Persian, Russian, Arabic,
 * Hindi (exact order, user 2026-12-20).
 * Picking one persists it and recreates the activity so the
 * locale applies everywhere. RTL languages change text only;
 * MainActivity forces LTR layout, so the UI never mirrors.
 */
@Composable
fun LanguagePage() {
    val context = LocalContext.current
    val container = remember(context) {
        (context.applicationContext as com.vibelocal.app.VibeLocalApp).container
    }
    var selected by remember { mutableStateOf(container.prefs.appLanguage) }
    fun pick(language: com.vibelocal.app.data.AppLanguage) {
        if (language == selected) return
        selected = language
        container.prefs.appLanguage = language
        (context as? android.app.Activity)?.recreate()
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_page_language)) {
                OptionRow(
                    label = stringResource(R.string.settings_language_system),
                    selected = selected == com.vibelocal.app.data.AppLanguage.SYSTEM,
                    onSelect = { pick(com.vibelocal.app.data.AppLanguage.SYSTEM) },
                )
                OptionRow(
                    label = stringResource(R.string.settings_language_english),
                    selected = selected == com.vibelocal.app.data.AppLanguage.ENGLISH,
                    onSelect = { pick(com.vibelocal.app.data.AppLanguage.ENGLISH) },
                )
                OptionRow(
                    label = stringResource(R.string.settings_language_chinese),
                    selected = selected == com.vibelocal.app.data.AppLanguage.CHINESE,
                    onSelect = { pick(com.vibelocal.app.data.AppLanguage.CHINESE) },
                )
                OptionRow(
                    label = stringResource(R.string.settings_language_german),
                    selected = selected == com.vibelocal.app.data.AppLanguage.GERMAN,
                    onSelect = { pick(com.vibelocal.app.data.AppLanguage.GERMAN) },
                )
                OptionRow(
                    label = stringResource(R.string.settings_language_french),
                    selected = selected == com.vibelocal.app.data.AppLanguage.FRENCH,
                    onSelect = { pick(com.vibelocal.app.data.AppLanguage.FRENCH) },
                )
                OptionRow(
                    label = stringResource(R.string.settings_language_spanish),
                    selected = selected == com.vibelocal.app.data.AppLanguage.SPANISH,
                    onSelect = { pick(com.vibelocal.app.data.AppLanguage.SPANISH) },
                )
                OptionRow(
                    label = stringResource(R.string.settings_language_japanese),
                    selected = selected == com.vibelocal.app.data.AppLanguage.JAPANESE,
                    onSelect = { pick(com.vibelocal.app.data.AppLanguage.JAPANESE) },
                )
                OptionRow(
                    label = stringResource(R.string.settings_language_persian),
                    selected = selected == com.vibelocal.app.data.AppLanguage.PERSIAN,
                    onSelect = { pick(com.vibelocal.app.data.AppLanguage.PERSIAN) },
                )
                OptionRow(
                    label = stringResource(R.string.settings_language_russian),
                    selected = selected == com.vibelocal.app.data.AppLanguage.RUSSIAN,
                    onSelect = { pick(com.vibelocal.app.data.AppLanguage.RUSSIAN) },
                )
                OptionRow(
                    label = stringResource(R.string.settings_language_arabic),
                    selected = selected == com.vibelocal.app.data.AppLanguage.ARABIC,
                    onSelect = { pick(com.vibelocal.app.data.AppLanguage.ARABIC) },
                )
                OptionRow(
                    label = stringResource(R.string.settings_language_hindi),
                    selected = selected == com.vibelocal.app.data.AppLanguage.HINDI,
                    onSelect = { pick(com.vibelocal.app.data.AppLanguage.HINDI) },
                )
                Text(
                    text = stringResource(R.string.settings_language_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

// ----------------------------------------------------------------- Privacy

@Composable
fun PrivacyPage() {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_page_privacy)) {
                Text(stringResource(R.string.settings_privacy_body))
                Text(
                    text = stringResource(R.string.settings_privacy_analytics),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

// --------------------------------------------------------------- Hardware

/**
 * My Device: a calm card grid with one clear job per card.
 * The three maker logos the user asked for — phone brand,
 * chip maker, operating system — each get their own card and
 * the same large logo box ([HwLogoBox], 136 x 56 dp, aspect
 * preserved, onSurface tint straight on the card: no pastel
 * plate washing them out, no small corner mark). Brand is a
 * separate card beside a slightly wider Device card;
 * Processor and Operating system are exactly equal cards
 * with equal logo boxes (his standing rule); then RAM wide
 * beside Storage, Screen beside Battery, GPU beside a
 * wider Engine. Uniform 26 dp corners and 10 dp gutters
 * everywhere — the notched bento outline is gone, it read as
 * clutter — with the app's soft shadow. No camera card:
 * useless for local inference. Every value is read from a
 * real Android API at page open; anything the device does
 * not report is omitted or an honest dash, and an unknown
 * brand / chip maker shows a plain fallback icon in the
 * logo box, never an invented mark.
 */
// Process cache + dedicated IO slice for My Device: while the
// model is thinking the page sat on skeleton cards (user,
// 2026-12-13). The cache is warmed when Settings opens
// ([prefetchHardwareInfo]) and shown instantly on later visits;
// a fresh read still runs behind it to refresh RAM/battery.
@OptIn(ExperimentalCoroutinesApi::class)
private val hardwareIo = Dispatchers.IO.limitedParallelism(2)

@Volatile
private var hardwareInfoCache: HardwareInfo? = null

/** Warm the My Device cache off the main thread. */
internal suspend fun prefetchHardwareInfo(context: Context) {
    val appContext = context.applicationContext
    hardwareInfoCache = withContext(hardwareIo) {
        readHardwareInfo(appContext)
    }
}

@Composable
fun HardwarePage(onNavigateMonitor: () -> Unit) {
    val context = LocalContext.current
    // Cached grid instantly when warm; skeleton only on a cold
    // first visit, and even then only briefly — after the
    // timeout a static Build-fields fallback shows real device
    // facts instead of placeholders until the full read lands.
    var info by remember { mutableStateOf(hardwareInfoCache) }
    LaunchedEffect(Unit) {
        val pending = async(hardwareIo) { readHardwareInfo(context) }
        val loaded = withTimeoutOrNull(1_500) { pending.await() }
        if (loaded != null) {
            hardwareInfoCache = loaded
            info = loaded
        } else {
            if (info == null) info = fallbackHardwareInfo(context)
            val fresh = pending.await()
            hardwareInfoCache = fresh
            info = fresh
        }
    }
    val loaded = info
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (loaded == null) {
            // Same five rows, same heights and weights as the
            // loaded grid, so nothing jumps when data lands.
            val skeletonRows = listOf(
                Triple(156.dp, 1.1f, true),
                Triple(222.dp, 1f, true),
                Triple(138.dp, 1.55f, false),
                Triple(124.dp, 1.2f, false),
                Triple(142.dp, 1f / 1.35f, false),
            )
            skeletonRows.forEachIndexed { index, (height, firstWeight, logo) ->
                item(key = "hwSkeleton$index") {
                    Row(
                        modifier = Modifier.height(height),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        HwSkeletonCard(
                            Modifier.weight(firstWeight).fillMaxHeight(),
                            // Logo cards: Brand (row 0, second
                            // card), Processor + OS (row 1).
                            logoBlock = logo && index == 1,
                        )
                        HwSkeletonCard(
                            Modifier.weight(1f).fillMaxHeight(),
                            logoBlock = logo,
                        )
                    }
                }
            }
        } else {
            // Device (slightly wider) | Brand in its own card,
            // logo large and centred like the other two.
            item(key = "hwDeviceBrand") {
                HwPair(0, height = 156.dp) {
                    HwCard(
                        modifier = Modifier.weight(1.1f).fillMaxHeight(),
                        arrangement = Arrangement.Top,
                    ) {
                        HwSpecHeader(
                            iconRes = R.drawable.ic_keyline_smartphone,
                            label = stringResource(R.string.settings_hw_device),
                        )
                        Spacer(Modifier.height(12.dp))
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = loaded.device,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                        )
                        loaded.deviceDetail?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant.copy(alpha = 0.75f),
                                maxLines = 1,
                            )
                        }
                    }
                    HwLogoCard(
                        label = stringResource(R.string.settings_hw_brand),
                        logoRes = loaded.brandLogo,
                        fallbackRes = R.drawable.ic_keyline_smartphone,
                        logoDescription = loaded.brandName,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) {
                        Text(
                            text = loaded.brandName,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            // Processor | Operating system — equal cards, equal
            // logo boxes, logos on the same baseline.
            item(key = "hwProcessorOs") {
                HwPair(1, height = 222.dp) {
                    HwLogoCard(
                        label = stringResource(R.string.settings_hw_processor),
                        logoRes = loaded.processorLogo,
                        fallbackRes = R.drawable.ic_keyline_cpu,
                        logoDescription = loaded.processor,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) {
                        Text(
                            text = loaded.processor,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 3,
                        )
                        // Lowercase part number (mt6886, not
                        // MT6886), small and faint under the name.
                        loaded.processorCodename?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant.copy(alpha = 0.75f),
                                maxLines = 1,
                            )
                        }
                        Text(
                            text = stringResource(
                                R.string.settings_hw_cores_arch,
                                loaded.cores, loaded.arch,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2,
                        )
                    }
                    HwLogoCard(
                        label = stringResource(R.string.settings_hw_os),
                        logoRes = when (loaded.osKind) {
                            OsKind.ANDROID -> R.drawable.ic_os_android
                            OsKind.IOS -> R.drawable.ic_os_ios
                            OsKind.HARMONY_OS -> R.drawable.ic_os_harmonyos
                        },
                        fallbackRes = R.drawable.ic_keyline_smartphone,
                        logoDescription = loaded.osVersion,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) {
                        Text(
                            text = loaded.osVersion,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                        )
                        loaded.osDetail?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
            // RAM wide | Storage.
            item(key = "hwRamStorage") {
                HwPair(2, height = 138.dp) {
                    HwUsageCard(
                        iconRes = R.drawable.ic_keyline_circuit_board,
                        label = stringResource(R.string.settings_hw_ram),
                        value = formatBytes(loaded.ramFreeBytes),
                        detail = stringResource(
                            R.string.settings_hw_free_of_total,
                            formatBytes(loaded.ramTotalBytes),
                        ),
                        usedFraction = loaded.ramUsedFraction,
                        modifier = Modifier.weight(1.55f).fillMaxHeight(),
                    )
                    HwUsageCard(
                        iconRes = R.drawable.ic_keyline_hard_drive,
                        label = stringResource(R.string.settings_hw_storage),
                        value = formatBytes(loaded.storageFreeBytes),
                        detail = stringResource(
                            R.string.settings_hw_free_of_total,
                            formatBytes(loaded.storageTotalBytes),
                        ),
                        usedFraction = loaded.storageUsedFraction,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
            // Screen (wider: the resolution needs the room) |
            // Battery.
            item(key = "hwScreenBattery") {
                HwPair(3, height = 124.dp) {
                    HwSpecCard(
                        iconRes = R.drawable.ic_keyline_monitor,
                        label = stringResource(R.string.settings_hw_screen),
                        value = loaded.screen ?: "—",
                        detail = loaded.refreshRates?.let { rates ->
                            val maxHz = rates.maxHz?.roundToInt()
                            val currentHz = rates.currentHz?.roundToInt()
                            when {
                                maxHz != null && currentHz != null &&
                                    maxHz > currentHz ->
                                    stringResource(
                                        R.string.display_refresh_max_now,
                                        maxHz, currentHz,
                                    )
                                maxHz != null -> stringResource(
                                    R.string.settings_hw_refresh, maxHz,
                                )
                                currentHz != null -> stringResource(
                                    R.string.settings_hw_refresh, currentHz,
                                )
                                else -> null
                            }
                        },
                        modifier = Modifier.weight(1.2f).fillMaxHeight(),
                    )
                    HwSpecCard(
                        iconRes = batteryIconRes(loaded.batteryPercent, loaded.batteryCharging),
                        label = stringResource(R.string.monitor_battery),
                        value = loaded.batteryPercent?.let { "$it%" } ?: "—",
                        detail = loaded.batteryDetail,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
            // GPU | Engine wide.
            item(key = "hwGpuEngine") {
                HwPair(4, height = 142.dp) {
                    HwSpecCard(
                        iconRes = R.drawable.ic_keyline_zap,
                        label = stringResource(R.string.settings_hw_gpu),
                        value = loaded.gpuLabel
                            ?: stringResource(R.string.settings_hw_not_detected),
                        detail = loaded.vulkanDetail,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                    HwSpecCard(
                        iconRes = R.drawable.ic_keyline_brain,
                        label = stringResource(R.string.monitor_engine_title),
                        value = loaded.engines,
                        detail = loaded.engineDetail,
                        modifier = Modifier.weight(1.35f).fillMaxHeight(),
                    )
                }
            }
            item(key = "hwMonitor") {
                Column(modifier = hwEntrance(5)) {
                    VibePrimaryButton(
                        onClick = onNavigateMonitor,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.settings_hw_monitor))
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

/**
 * One row of My Device: fixed height, 10 dp gutter, cards
 * weighted by the caller, rising in with a stagger.
 */
@Composable
private fun HwPair(
    index: Int,
    height: Dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .then(hwEntrance(index))
            .height(height),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/**
 * Entrance rise + fade, staggered by row, matching the app's
 * cascade (EaseOutQuint). Reduced motion: cards are simply
 * there, no offset, no fade.
 */
@Composable
private fun hwEntrance(index: Int): Modifier {
    val reduced = rememberReducedMotion()
    var shown by remember { mutableStateOf(reduced) }
    LaunchedEffect(Unit) {
        if (!reduced) {
            delay(index * 55L)
            shown = true
        }
    }
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = if (reduced) {
            snap()
        } else {
            tween(420, easing = EaseOutQuint)
        },
        label = "hwEntrance",
    )
    val risePx = with(LocalDensity.current) { 14.dp.toPx() }
    return Modifier.graphicsLayer {
        alpha = progress
        translationY = (1f - progress) * risePx
    }
}

/** Pulsing placeholder holding a card's place while data loads. */
@Composable
private fun HwSkeletonCard(
    modifier: Modifier = Modifier,
    logoBlock: Boolean = false,
) {
    val reduced = rememberReducedMotion()
    val resumed = rememberLifecycleResumed()
    val visible = LocalVibeAnimationsVisible.current
    // Infinite transition only while actually visible. The
    // breath is read in each bar's graphicsLayer (draw phase):
    // read in composition it recomposed every skeleton card on
    // every animation frame. Bar colour alpha 0.10 x layer
    // alpha = the old 0.10f * breath exactly.
    val alphaValue: () -> Float = if (reduced || !resumed || !visible) {
        { 0.55f }
    } else {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(
            label = "hwSkeleton",
        )
        val breath = transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.75f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = tween(
                    1100,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing,
                ),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
            ),
            label = "hwSkeletonAlpha",
        )
        ({ breath.value })
    }
    val bar = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    val barAlpha = Modifier.graphicsLayer { alpha = alphaValue() }
    HwCard(modifier, Arrangement.SpaceBetween) {
        Box(
            Modifier.width(72.dp).height(12.dp).then(barAlpha)
                .clip(CircleShape).background(bar),
        )
        // Logo rows reserve the real 56 dp logo box height.
        Box(
            Modifier.fillMaxWidth()
                .height(if (logoBlock) 56.dp else 40.dp)
                .then(barAlpha)
                .clip(RoundedCornerShape(16.dp)).background(bar),
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                Modifier.fillMaxWidth(0.78f).height(16.dp)
                    .then(barAlpha).clip(CircleShape).background(bar),
            )
            Box(
                Modifier.fillMaxWidth(0.5f).height(12.dp)
                    .then(barAlpha).clip(CircleShape).background(bar),
            )
        }
    }
}

/**
 * The one logo box every My Device maker mark sits in:
 * 136 x 56 dp, centred in its card, the mark fitted inside
 * with its aspect preserved (a wide wordmark fills the
 * width, a square symbol fills the height — neither is
 * stretched) and tinted onSurface straight on the card, so
 * it reads black on the light card and white on the dark
 * one at full strength. No plate behind it. An unknown
 * maker gets a plain fallback icon in the same box, never
 * an invented logo. On a narrower phone the box is coerced
 * to the card's inner width and the mark scales down with
 * it, still centred and undistorted.
 */
@Composable
private fun HwLogoBox(
    logoRes: Int?,
    fallbackRes: Int,
    contentDescription: String?,
) {
    Box(
        modifier = Modifier.fillMaxWidth().height(56.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (logoRes != null) {
            Image(
                painter = painterResource(logoRes),
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(
                    MaterialTheme.colorScheme.onSurface,
                ),
                modifier = Modifier.width(136.dp).height(56.dp),
            )
        } else {
            Icon(
                painter = painterResource(fallbackRes),
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(44.dp),
            )
        }
    }
}

/** Card label: small, muted, above the value. */
@Composable
private fun HwCardLabel(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * Label, then the large centred logo, then the value block
 * pinned to the card's bottom edge — so in a pair of logo
 * cards the logos sit on one line and the values on
 * another, whatever each value wraps to.
 */
@Composable
private fun HwLogoCard(
    label: String,
    logoRes: Int?,
    fallbackRes: Int,
    logoDescription: String?,
    modifier: Modifier = Modifier,
    value: @Composable ColumnScope.() -> Unit,
) {
    HwCard(
        modifier = modifier,
        arrangement = Arrangement.Top,
        // 14 dp sides: at 390 dp wide the Brand card's inner
        // width then still fits the full 136 dp logo box.
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 16.dp),
    ) {
        HwCardLabel(label)
        Spacer(Modifier.height(8.dp))
        HwLogoBox(logoRes, fallbackRes, logoDescription)
        Spacer(Modifier.height(10.dp))
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            value()
        }
    }
}

/** Icon disc + label header for the plain spec cards. */
@Composable
private fun HwSpecHeader(iconRes: Int, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            // key(): see StatusCell — battery bars must swap
            // when the level crosses a third, never go stale.
            key(iconRes) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        HwCardLabel(label)
    }
}

/** Plain spec card: icon disc + label, value at the bottom. */
@Composable
private fun HwSpecCard(
    iconRes: Int,
    label: String,
    value: String,
    detail: String?,
    modifier: Modifier = Modifier,
) {
    HwCard(modifier, Arrangement.Top) {
        HwSpecHeader(iconRes, label)
        Spacer(Modifier.height(12.dp))
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
            )
            detail?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2,
                )
            }
        }
    }
}

/** Usage card (RAM / storage): header + percent, value, bar. */
@Composable
private fun HwUsageCard(
    iconRes: Int,
    label: String,
    value: String,
    detail: String,
    usedFraction: Float,
    modifier: Modifier = Modifier,
) {
    HwCard(modifier, Arrangement.Top) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HwSpecHeader(iconRes, label)
            Spacer(Modifier.weight(1f))
            Text(
                text = "${(usedFraction.coerceIn(0f, 1f) * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(12.dp))
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(10.dp))
        HwUsageBar(usedFraction)
    }
}

@Composable
private fun HwUsageBar(usedFraction: Float) {
    val fraction = usedFraction.coerceIn(0f, 1f)
    val reduced = rememberReducedMotion()
    val animated by animateFloatAsState(
        targetValue = fraction,
        animationSpec = if (reduced) {
            snap()
        } else {
            tween(700, easing = EaseOutQuint)
        },
        label = "hwUsage",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(animated)
                .height(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

/** Uniform My Device card corner, every card, every row. */
private val HwCardShape = RoundedCornerShape(26.dp)

/**
 * Hardware card: a distinct opaque surface against the page
 * (white on the grey Settings page in light, the card step on
 * the app background in dark), a hairline edge, and the same
 * soft shadow token as the rest of the app (kimiSoftShadow —
 * measured ~6% spot / 2.5% ambient, never the platform's heavy
 * elevation halo).
 */
@Composable
private fun HwCard(
    modifier: Modifier = Modifier,
    arrangement: Arrangement.Vertical = Arrangement.spacedBy(8.dp),
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .then(kimiSoftShadow(HwCardShape, 10.dp, strength = 0.45f))
            .clip(HwCardShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, hairlineColor(), HwCardShape)
            .padding(contentPadding),
        verticalArrangement = arrangement,
        content = content,
    )
}

/**
 * Operating systems the OS card knows how to present, each with
 * its own mark. This Android build always reports [ANDROID];
 * iOS and HarmonyOS entries are ready for future ports so the
 * card needs no redesign there.
 */
private enum class OsKind { ANDROID, IOS, HARMONY_OS }

private data class HardwareInfo(
    val device: String,
    val deviceDetail: String?,
    val brandName: String,
    val brandLogo: Int?,
    val osKind: OsKind,
    val osVersion: String,
    val osDetail: String?,
    val processor: String,
    val processorCodename: String?,
    val processorLogo: Int?,
    val cores: Int,
    val arch: String,
    val screen: String?,
    val refreshRates: DisplayRefreshRates?,
    val ramTotalBytes: Long,
    val ramFreeBytes: Long,
    val storageTotalBytes: Long,
    val storageFreeBytes: Long,
    val batteryPercent: Int?,
    val batteryDetail: String?,
    val batteryCharging: Boolean,
    val gpuLabel: String?,
    val vulkanDetail: String?,
    val engines: String,
    val engineDetail: String?,
) {
    val ramUsedFraction: Float
        get() = if (ramTotalBytes > 0) {
            1f - ramFreeBytes.toFloat() / ramTotalBytes
        } else {
            0f
        }
    val storageUsedFraction: Float
        get() = if (storageTotalBytes > 0) {
            1f - storageFreeBytes.toFloat() / storageTotalBytes
        } else {
            0f
        }
}

/**
 * Phone-brand logo for the Brand card, matched on the reported
 * manufacturer/brand strings (Build.MANUFACTURER / Build.BRAND —
 * e.g. "Nothing", "samsung", "Google", "Xiaomi", "OnePlus").
 * Marks are Simple Icons CC0 paths, except Nothing and Realme,
 * which the set does not carry and come from Wikimedia Commons
 * (see THIRD_PARTY_NOTICES.md). Every mark is drawn in the
 * same [HwLogoBox], fitted to its own aspect; no per-brand
 * size table. An unknown brand returns null: the card shows
 * the fallback icon, never an invented mark.
 */
private fun brandLogoMark(manufacturer: String, brand: String): Int? {
    val key = "$manufacturer $brand".lowercase()
    fun has(vararg names: String) = names.any { key.contains(it) }
    return when {
        has("nothing", "cmf") -> R.drawable.ic_brand_nothing
        has("samsung") -> R.drawable.ic_brand_samsung
        has("google", "pixel") -> R.drawable.ic_brand_google
        has("xiaomi", "redmi", "poco") -> R.drawable.ic_brand_xiaomi
        has("oneplus") -> R.drawable.ic_brand_oneplus
        has("apple") -> R.drawable.ic_brand_apple
        has("motorola", "moto") -> R.drawable.ic_brand_motorola
        has("sony") -> R.drawable.ic_brand_sony
        has("asus", "rog") -> R.drawable.ic_brand_asus
        has("honor") -> R.drawable.ic_brand_honor
        has("oppo") -> R.drawable.ic_brand_oppo
        has("vivo", "iqoo") -> R.drawable.ic_brand_vivo
        has("realme") -> R.drawable.ic_brand_realme
        has("huawei") -> R.drawable.ic_brand_huawei
        has("lg") -> R.drawable.ic_brand_lg
        has("nokia", "hmd") -> R.drawable.ic_brand_nokia
        has("htc") -> R.drawable.ic_brand_htc
        has("lenovo") -> R.drawable.ic_brand_lenovo
        has("meizu") -> R.drawable.ic_brand_meizu
        has("fairphone") -> R.drawable.ic_brand_fairphone
        has("blackberry") -> R.drawable.ic_brand_blackberry
        has("sharp") -> R.drawable.ic_brand_sharp
        has("razer") -> R.drawable.ic_brand_razer
        has("purism", "librem") -> R.drawable.ic_brand_purism
        else -> null
    }
}

/** Chip-maker logo for the Processor card, same logo box. */
private fun processorLogoMark(maker: SocMaker?): Int? = when (maker) {
    SocMaker.MEDIATEK -> R.drawable.ic_soc_mediatek
    SocMaker.SAMSUNG -> R.drawable.ic_soc_samsung
    SocMaker.QUALCOMM -> R.drawable.ic_soc_snapdragon
    SocMaker.GOOGLE -> R.drawable.ic_soc_google
    SocMaker.APPLE -> R.drawable.ic_soc_apple
    SocMaker.HISILICON, null -> null
}

/**
 * Static facts only (Build fields, no binder/StatFs calls) so
 * the grid can render even when a full read is starved by
 * generation. Dynamic values are honest dashes/zeroes and are
 * replaced as soon as the real read lands.
 */
private fun fallbackHardwareInfo(context: Context): HardwareInfo {
    val soc = socDisplayName(
        manufacturer = reportedSocManufacturer(),
        model = reportedSocModel(),
        hardware = Build.HARDWARE,
    )
    return HardwareInfo(
        device = DeviceProfile.deviceLabel,
        deviceDetail = Build.DEVICE?.takeIf { it.isNotBlank() }?.lowercase(),
        brandName = (Build.MANUFACTURER?.takeIf { it.isNotBlank() }
            ?: Build.BRAND?.takeIf { it.isNotBlank() }
            ?: "—").replaceFirstChar { it.uppercase() },
        brandLogo = brandLogoMark(
            Build.MANUFACTURER.orEmpty(),
            Build.BRAND.orEmpty(),
        ),
        osKind = OsKind.ANDROID,
        osVersion = "Android ${Build.VERSION.RELEASE}",
        osDetail = context.getString(
            R.string.settings_hw_os_api, Build.VERSION.SDK_INT,
        ),
        processor = soc.marketing,
        processorCodename = soc.codename?.lowercase(),
        processorLogo = processorLogoMark(soc.maker),
        cores = Runtime.getRuntime().availableProcessors(),
        arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64",
        screen = context.resources.displayMetrics.let {
            "${it.widthPixels} × ${it.heightPixels}"
        },
        refreshRates = null,
        ramTotalBytes = 0L,
        ramFreeBytes = 0L,
        storageTotalBytes = 0L,
        storageFreeBytes = 0L,
        batteryPercent = null,
        batteryDetail = null,
        batteryCharging = false,
        // Static SoC table, no probe: the fallback grid
        // already knows the GPU model (Mali-G610 on MT6886).
        gpuLabel = gpuNameForSoc(
            model = reportedSocModel(),
            hardware = Build.HARDWARE,
        ),
        vulkanDetail = null,
        engines = "—",
        engineDetail = null,
    )
}

private fun readHardwareInfo(context: Context): HardwareInfo {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val mem = ActivityManager.MemoryInfo()
    am.getMemoryInfo(mem)
    val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()

    val battery = runCatching {
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()
    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val tempTenths = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
    val batteryDetail = listOfNotNull(
        when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING ->
                context.getString(R.string.settings_hw_charging)
            BatteryManager.BATTERY_STATUS_FULL ->
                context.getString(R.string.settings_hw_full)
            else -> null
        },
        if (tempTenths >= 0) "%.1f°C".format(java.util.Locale.US, tempTenths / 10.0) else null,
    ).joinToString(" · ").ifBlank { null }

    val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    @Suppress("DEPRECATION")
    val display = runCatching { wm?.defaultDisplay }.getOrNull()
    val metrics = display?.let {
        runCatching {
            val m = android.util.DisplayMetrics()
            @Suppress("DEPRECATION")
            it.getRealMetrics(m)
            m
        }.getOrNull()
    }

    val soc = socDisplayName(
        manufacturer = reportedSocManufacturer(),
        model = reportedSocModel(),
        hardware = Build.HARDWARE,
    )

    val nativeDir = context.applicationInfo.nativeLibraryDir
    fun packaged(name: String): Boolean =
        nativeDir != null && File(nativeDir, name).exists()
    val llama = packaged("libllama_server.so")
    val bitnet = packaged("libbitnet_server.so")
    val htpLibs = listOf("v73", "v75", "v79", "v81")
        .count { packaged("libggml-htp-$it.so") }
    val engines = listOfNotNull(
        if (llama) "llama.cpp" else null,
        if (bitnet) "bitnet.cpp" else null,
    ).joinToString(" · ")
        .ifBlank { context.getString(R.string.settings_hw_no_engine) }

    val vulkan = runCatching {
        context.packageManager.hasSystemFeature(
            PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL,
        )
    }.getOrDefault(false)

    return HardwareInfo(
        device = DeviceProfile.deviceLabel,
        // Board codename under the device name, from Build
        // fields only; dropped when it would just repeat the
        // name above (the brand has its own card now).
        deviceDetail = Build.DEVICE?.takeIf { it.isNotBlank() }?.lowercase()
            ?.takeIf { !DeviceProfile.deviceLabel.contains(it, ignoreCase = true) },
        // Brand as reported, first letter raised ("samsung" ->
        // "Samsung"); "Nothing" already arrives capitalised.
        brandName = (Build.MANUFACTURER?.takeIf { it.isNotBlank() }
            ?: Build.BRAND?.takeIf { it.isNotBlank() }
            ?: "—").replaceFirstChar { it.uppercase() },
        brandLogo = brandLogoMark(
            Build.MANUFACTURER.orEmpty(),
            Build.BRAND.orEmpty(),
        ),
        osKind = OsKind.ANDROID,
        osVersion = "Android ${Build.VERSION.RELEASE}",
        osDetail = listOfNotNull(
            context.getString(R.string.settings_hw_os_api, Build.VERSION.SDK_INT),
            Build.VERSION.SECURITY_PATCH?.takeIf { it.isNotBlank() }?.let {
                context.getString(R.string.settings_hw_patch, it)
            },
        ).joinToString(" · ").ifBlank { null },
        processor = soc.marketing,
        // Lowercase part number (mt6886, not MT6886) as the
        // user asked; it sits small and faint under the name.
        processorCodename = soc.codename?.lowercase(),
        processorLogo = processorLogoMark(soc.maker),
        cores = Runtime.getRuntime().availableProcessors(),
        arch = Build.SUPPORTED_ABIS.firstOrNull()
            ?: System.getProperty("os.arch")
            ?: "arm64",
        // Real metrics first; resources metrics as fallback so
        // the card never shows a bare dash on a normal phone.
        screen = metrics?.let { "${it.widthPixels} × ${it.heightPixels}" }
            ?: context.resources.displayMetrics.let {
                "${it.widthPixels} × ${it.heightPixels}"
            },
        // Supported max + current rate: display.refreshRate alone
        // is only the rate right now (90 Hz on a 120 Hz panel when
        // the system setting caps it), which undersold the screen.
        refreshRates = readDisplayRefreshRates(context),
        ramTotalBytes = mem.totalMem,
        ramFreeBytes = mem.availMem,
        storageTotalBytes = stat?.let { it.blockCountLong * it.blockSizeLong } ?: 0L,
        storageFreeBytes = stat?.let { it.availableBlocksLong * it.blockSizeLong } ?: 0L,
        batteryPercent = if (level >= 0 && scale > 0) {
            level * 100 / scale
        } else {
            runCatching {
                (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
                    .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            }.getOrNull()?.takeIf { it in 0..100 }
        },
        batteryDetail = batteryDetail,
        batteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL,
        // Real GPU name from the GLES renderer (Mali-G610 on
        // the Nothing Phone 2a); the card used to ask only
        // about the NPU and read "Not detected" there
        // (user, 2026-12-15).
        gpuLabel = runCatching { readGpuRenderer() }.getOrNull(),
        vulkanDetail = if (vulkan) {
            context.getString(R.string.settings_hw_vulkan)
        } else {
            null
        },
        engines = engines,
        engineDetail = if (htpLibs > 0) {
            context.getString(R.string.settings_hw_htp_libs, htpLibs)
        } else {
            null
        },
    )
}

// -------------------------------------------------------------- Extensions

@Composable
fun ExtensionsPage(state: SettingsUiState) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_page_extensions)) {
                KeyValueRow(
                    stringResource(R.string.settings_ext_builtin),
                    if (state.nativeAvailable) {
                        stringResource(R.string.settings_provider_native)
                    } else {
                        stringResource(R.string.settings_provider_fallback)
                    },
                )
                Text(
                    text = stringResource(R.string.settings_ext_builtin_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.settings_ext_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** The LAN worker card, shared by Local API server and Remote LAN. */
@Composable
fun LanServerCard(state: SettingsUiState, viewModel: SettingsViewModel) {
    val clipboard = LocalClipboardManager.current
    SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_api_title)) {
        val lan = state.lanState
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.settings_api_body),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(16.dp))
            VibeSwitch(
                checked = lan.enabled,
                onCheckedChange = viewModel::setLanEnabled,
            )
        }
        if (lan.enabled) {
            val base = "http://${lan.ip ?: "127.0.0.1"}:${lan.port}"
            Text(
                text = stringResource(R.string.settings_api_url, base),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = stringResource(R.string.settings_api_endpoints),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
            lan.token?.let { token ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_api_token, token),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(token))
                    }) { Text(stringResource(R.string.common_copy)) }
                }
            }
        }
        lan.error?.let { error ->
            Text(error, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = viewModel::clearLanError) {
                Text(stringResource(R.string.common_dismiss))
            }
        }
    }
}

// ------------------------------------------------------------- HTTPS proxy

@Composable
fun HttpsProxyPage(state: SettingsUiState, viewModel: SettingsViewModel) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_page_proxy)) {
                var url by remember(state.proxyUrl) { mutableStateOf(state.proxyUrl) }
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.settings_proxy_url)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                VibePrimaryButton(onClick = { viewModel.setProxyUrl(url) }) {
                    Text(stringResource(R.string.common_save))
                }
                Text(
                    text = stringResource(R.string.settings_proxy_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

// -------------------------------------------------------------- Remote LAN

@Composable
fun RemoteLanPage(state: SettingsUiState, viewModel: SettingsViewModel) {
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap)) {
        item {
            SectionCard(shape = RoundedCornerShape(24.dp), title = stringResource(R.string.settings_remote_title)) {
                var host by remember(state.remoteHost) { mutableStateOf(state.remoteHost) }
                var hostError by remember { mutableStateOf(false) }
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it; hostError = false },
                    label = { Text(stringResource(R.string.settings_remote_host)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    isError = hostError,
                    modifier = Modifier.fillMaxWidth(),
                )
                var token by remember(state.remoteToken) { mutableStateOf(state.remoteToken) }
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text(stringResource(R.string.settings_remote_token)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                VibePrimaryButton(onClick = {
                    if (viewModel.setRemoteHost(host)) {
                        viewModel.setRemoteToken(token)
                    } else {
                        hostError = true
                    }
                }) { Text(stringResource(R.string.common_save)) }
                Text(
                    text = stringResource(R.string.settings_remote_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item {
            LanServerCard(state, viewModel)
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.2f GB".format(java.util.Locale.US, bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.0f MB".format(java.util.Locale.US, bytes / 1_048_576.0)
    bytes >= 1_024L -> "%.0f KB".format(java.util.Locale.US, bytes / 1_024.0)
    else -> "$bytes B"
}

// ------------------------------------------------------------ Archived chats

/**
 * Archived chats: chats removed from the history list by Archive
 * (not deleted). Each row shows the title and its last-message time
 * with Restore (back to the history list) and Delete (permanent, the
 * same direct delete the drawer uses — no confirm, like there).
 * Empty state when there are none. The rows do not open the chat
 * directly: an archived chat must be restored first, so the open
 * transcript never keeps saving into an archived session.
 */
@Composable
fun ArchivedChatsPage(
    chatViewModel: ChatViewModel = viewModel(factory = ChatViewModel.Factory),
) {
    val chatState by chatViewModel.state.collectAsStateWithLifecycle()
    val dateFormat = remember {
        SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap),
    ) {
        if (chatState.archivedSessions.isEmpty()) {
            item {
                SectionCard(shape = RoundedCornerShape(24.dp)) {
                    Text(stringResource(R.string.settings_archived_empty))
                    Text(
                        text = stringResource(R.string.settings_archived_empty_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        } else {
            item {
                Text(
                    text = stringResource(R.string.settings_archived_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            items(chatState.archivedSessions, key = { it.id }) { session ->
                SectionCard(shape = RoundedCornerShape(24.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = session.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = dateFormat.format(Date(session.updatedAtMs)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        IconButton(onClick = { chatViewModel.unarchiveSession(session.id) }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_keyline_rotate_ccw),
                                contentDescription = stringResource(R.string.settings_archived_restore),
                            )
                        }
                        IconButton(onClick = { chatViewModel.deleteSession(session.id) }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_keyline_bin),
                                contentDescription = stringResource(R.string.drawer_delete),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}
