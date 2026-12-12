package com.vibelocal.app.ui.pals

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vibelocal.app.R
import com.vibelocal.app.data.Pal
import com.vibelocal.app.data.PalStore
import com.vibelocal.app.ui.common.BackTopBar
import com.vibelocal.app.ui.common.SectionCard
import com.vibelocal.app.ui.common.VibeDropdownMenu
import com.vibelocal.app.ui.common.VibePrimaryButton
import com.vibelocal.app.ui.common.VibeSlider
import com.vibelocal.app.ui.common.VibeSwitch

/**
 * "My Assistant" (user, 2026-12-12): the robot's personality. The
 * user can keep several assistants with different personalities —
 * name, icon, colour, tone preset, system prompt, temperature —
 * and one of them is active: new chats start with it. The same
 * surface serves the drawer destination and Settings → My
 * Assistant, so there is exactly one assistant list in the app.
 */
@Composable
fun PalsScreen(
    onStartChat: (Pal) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PalsViewModel = viewModel(factory = PalsViewModel.Factory),
) {
    AssistantListContent(
        onStartChat = onStartChat,
        modifier = modifier.padding(12.dp),
        header = {
            BackTopBar(
                title = stringResource(R.string.settings_page_assistant),
                onBack = onBack,
            )
        },
        viewModel = viewModel,
    )
}

@Composable
fun AssistantListContent(
    onStartChat: (Pal) -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    viewModel: PalsViewModel = viewModel(factory = PalsViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var deletePal by remember { mutableStateOf<Pal?>(null) }
    val copySuffix = stringResource(R.string.pals_copy_name, "%s")

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            header?.invoke()
            Text(
                text = stringResource(R.string.pals_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        items(state.pals, key = { it.id }) { pal ->
            val isActive = pal.id == state.activeId
            SectionCard(shape = RoundedCornerShape(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AssistantDisc(pal)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = pal.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = toneLabel(pal.tone),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isActive) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.pals_active),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                if (pal.description.isNotBlank()) {
                    Text(pal.description)
                }
                if (pal.greeting != null) {
                    Text(
                        text = stringResource(R.string.pals_greeting, pal.greeting),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    VibePrimaryButton(onClick = { onStartChat(pal) }) {
                        Text(stringResource(R.string.pals_start_chat))
                    }
                    if (!isActive) {
                        TextButton(onClick = { viewModel.setActive(pal) }) {
                            Text(stringResource(R.string.pals_set_active))
                        }
                    }
                    TextButton(onClick = { viewModel.startEdit(pal) }) {
                        Text(stringResource(R.string.pals_edit))
                    }
                    TextButton(
                        onClick = {
                            viewModel.duplicate(pal, copySuffix.format(pal.name))
                        },
                    ) {
                        Text(stringResource(R.string.pals_duplicate))
                    }
                    TextButton(onClick = { deletePal = pal }) {
                        Text(
                            text = stringResource(R.string.pals_delete),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VibePrimaryButton(
                    onClick = { viewModel.startCreate(PalsViewModel.PalTemplate.ASSISTANT) },
                ) {
                    Text(stringResource(R.string.pals_create))
                }
                VibePrimaryButton(
                    onClick = { viewModel.startCreate(PalsViewModel.PalTemplate.ROLEPLAY) },
                ) {
                    Text(stringResource(R.string.pals_create_roleplay))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    state.editing?.let { pal ->
        PalEditorSheet(
            pal = pal,
            models = state.models,
            onSave = viewModel::save,
            onDismiss = viewModel::cancelEdit,
        )
    }

    deletePal?.let { pal ->
        AlertDialog(
            onDismissRequest = { deletePal = null },
            title = { Text(stringResource(R.string.pals_delete_title)) },
            text = { Text(stringResource(R.string.pals_delete_body, pal.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(pal)
                    deletePal = null
                }) { Text(stringResource(R.string.pals_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { deletePal = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

/** The assistant's disc: its colour with its icon, theme-readable. */
@Composable
fun AssistantDisc(pal: Pal, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val fallback = MaterialTheme.colorScheme.primaryContainer
    val color = remember(pal.colorHex, fallback) {
        runCatching { Color(android.graphics.Color.parseColor(pal.colorHex)) }
            .getOrDefault(fallback)
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.22f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(assistantIconRes(pal.icon)),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(size * 0.55f),
        )
    }
}

fun assistantIconRes(icon: String): Int = when (icon) {
    "sparkles" -> R.drawable.ic_keyline_sparkles
    "brain" -> R.drawable.ic_keyline_brain
    "message" -> R.drawable.ic_keyline_message_circle
    "code" -> R.drawable.ic_keyline_code
    "palette" -> R.drawable.ic_keyline_palette
    "shield" -> R.drawable.ic_keyline_shield
    "rocket" -> R.drawable.ic_keyline_rocket
    else -> R.drawable.ic_keyline_bot
}

@Composable
fun toneLabel(tone: String): String = stringResource(
    when (tone) {
        "professional" -> R.string.pals_tone_professional
        "playful" -> R.string.pals_tone_playful
        "concise" -> R.string.pals_tone_concise
        "mentor" -> R.string.pals_tone_mentor
        "custom" -> R.string.pals_tone_custom
        else -> R.string.pals_tone_friendly
    },
)

@Composable
private fun PalEditorSheet(
    pal: Pal,
    models: List<com.vibelocal.app.core.ModelFile>,
    onSave: (Pal) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable(pal.id) { mutableStateOf(pal.name) }
    var description by rememberSaveable(pal.id) { mutableStateOf(pal.description) }
    var systemPrompt by rememberSaveable(pal.id) { mutableStateOf(pal.systemPrompt) }
    var greeting by rememberSaveable(pal.id) { mutableStateOf(pal.greeting ?: "") }
    var promptsText by rememberSaveable(pal.id) {
        mutableStateOf(pal.suggestedPrompts.joinToString("\n"))
    }
    var defaultModelPath by rememberSaveable(pal.id) { mutableStateOf(pal.defaultModelPath) }
    var colorHex by rememberSaveable(pal.id) { mutableStateOf(pal.colorHex) }
    var tone by rememberSaveable(pal.id) { mutableStateOf(pal.tone) }
    var icon by rememberSaveable(pal.id) { mutableStateOf(pal.icon) }
    var useTemperature by rememberSaveable(pal.id) { mutableStateOf(pal.temperature != null) }
    var temperature by rememberSaveable(pal.id) {
        mutableStateOf(pal.temperature ?: 0.7f)
    }
    var modelExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (pal.name.isBlank()) stringResource(R.string.pals_create_title)
                else stringResource(R.string.pals_edit_title),
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AssistantDisc(
                        pal.copy(colorHex = colorHex, icon = icon),
                        size = 52.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.pals_field_name)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                // Icon picker: the design-system icon set, no emoji.
                Text(
                    text = stringResource(R.string.pals_field_icon),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    PalStore.ICONS.forEach { key ->
                        val selected = key == icon
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                )
                                .then(
                                    if (selected) {
                                        Modifier.border(
                                            2.dp,
                                            MaterialTheme.colorScheme.primary,
                                            CircleShape,
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { icon = key },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(assistantIconRes(key)),
                                contentDescription = key,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                // Colour picker.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = stringResource(R.string.pals_field_color),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PalStore.PALETTE.forEach { hex ->
                        val selected = hex == colorHex
                        val color = runCatching {
                            Color(android.graphics.Color.parseColor(hex))
                        }.getOrDefault(MaterialTheme.colorScheme.primary)
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(color.copy(alpha = 0.25f))
                                .then(
                                    if (selected) {
                                        Modifier.border(2.dp, color, CircleShape)
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { colorHex = hex },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(color),
                            )
                        }
                    }
                }
                // Tone presets.
                Text(
                    text = stringResource(R.string.pals_field_tone),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    PalStore.TONES.forEach { key ->
                        val selected = key == tone
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                )
                                .clickable { tone = key }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = toneLabel(key),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.pals_field_description)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    label = { Text(stringResource(R.string.pals_field_system)) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = greeting,
                    onValueChange = { greeting = it },
                    label = { Text(stringResource(R.string.pals_field_greeting)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = promptsText,
                    onValueChange = { promptsText = it },
                    label = { Text(stringResource(R.string.pals_field_prompts)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                // Temperature: optional per-assistant override.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.pals_field_temperature),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = if (useTemperature) {
                                "%.2f".format(temperature)
                            } else {
                                stringResource(R.string.pals_temperature_default)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    VibeSwitch(
                        checked = useTemperature,
                        onCheckedChange = { useTemperature = it },
                    )
                }
                if (useTemperature) {
                    VibeSlider(
                        value = temperature,
                        onValueChange = { temperature = it },
                        valueRange = 0f..2f,
                        steps = 39,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.pals_field_model),
                        modifier = Modifier.weight(1f),
                    )
                    Box {
                        TextButton(onClick = { modelExpanded = true }) {
                            Text(
                                models.firstOrNull { it.path == defaultModelPath }?.name
                                    ?: stringResource(R.string.pals_model_none),
                            )
                        }
                        VibeDropdownMenu(
                            expanded = modelExpanded,
                            onDismissRequest = { modelExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.pals_model_none)) },
                                onClick = { modelExpanded = false; defaultModelPath = null },
                            )
                            models.forEach { model ->
                                DropdownMenuItem(
                                    text = { Text(model.name) },
                                    onClick = {
                                        modelExpanded = false
                                        defaultModelPath = model.path
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    onSave(
                        pal.copy(
                            name = name.trim(),
                            description = description.trim(),
                            systemPrompt = systemPrompt.trim(),
                            defaultModelPath = defaultModelPath,
                            greeting = greeting.trim().takeIf { it.isNotBlank() },
                            suggestedPrompts = promptsText.lines()
                                .map { it.trim() }
                                .filter { it.isNotBlank() },
                            colorHex = colorHex,
                            tone = tone,
                            icon = icon,
                            temperature = if (useTemperature) temperature else null,
                        ),
                    )
                },
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}
