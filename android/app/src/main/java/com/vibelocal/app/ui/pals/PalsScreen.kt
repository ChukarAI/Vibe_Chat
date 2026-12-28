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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vibelocal.app.R
import com.vibelocal.app.data.Pal
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.data.PalStore
import com.vibelocal.app.ui.common.BackTopBar
import com.vibelocal.app.ui.common.SectionCard
import com.vibelocal.app.ui.common.VibeDropdownMenu
import com.vibelocal.app.ui.common.VibePrimaryButton
import com.vibelocal.app.ui.common.VibeSlider
import com.vibelocal.app.ui.common.VibeSwitch
import com.vibelocal.app.ui.common.topScrollFade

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
    val context = LocalContext.current
    val container = remember(context) {
        (context.applicationContext as VibeLocalApp).container
    }
    var agentMode by remember {
        mutableStateOf(container.prefs.agentModeEnabled)
    }
    AssistantListContent(
        onStartChat = onStartChat,
        modifier = modifier.padding(12.dp),
        header = {
            BackTopBar(
                title = stringResource(
                    if (agentMode) R.string.settings_my_agent
                    else R.string.settings_page_assistant,
                ),
                onBack = onBack,
            )
        },
        onAgentModeChange = { agentMode = it },
        viewModel = viewModel,
    )
}

@Composable
fun AssistantListContent(
    onStartChat: (Pal) -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    // Settings hosts this same list on its grey page under its
    // own top fade, so it passes false: no second fade, and
    // never a fade to the app background over the Settings
    // page colour.
    showTopFade: Boolean = true,
    onAgentModeChange: (Boolean) -> Unit = {},
    viewModel: PalsViewModel = viewModel(factory = PalsViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val container = remember(context) {
        (context.applicationContext as VibeLocalApp).container
    }
    var agentMode by remember {
        mutableStateOf(container.prefs.agentModeEnabled)
    }
    var deletePal by remember { mutableStateOf<Pal?>(null) }
    val copySuffix = stringResource(R.string.pals_copy_name, "%s")
    val listState = rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .then(
                if (showTopFade) {
                    Modifier.topScrollFade(listState)
                } else {
                    Modifier
                },
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (header != null) {
            item { header() }
        }
        // Agent mode toggle lives inside My Assistant (user,
        // 2026-12-23), not on the Settings landing. On, this
        // page and its Settings row read My Agent.
        item {
            SectionCard(shape = RoundedCornerShape(24.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                R.string.settings_agent_mode,
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(
                                R.string.settings_agent_mode_sub,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                    VibeSwitch(
                        checked = agentMode,
                        onCheckedChange = {
                            agentMode = it
                            container.prefs.agentModeEnabled = it
                            onAgentModeChange(it)
                        },
                    )
                }
            }
        }
        items(state.pals, key = { it.id }) { pal ->
            AssistantCard(
                pal = pal,
                isActive = pal.id == state.activeId,
                onStartChat = { onStartChat(pal) },
                onSetActive = { viewModel.setActive(pal) },
                onEdit = { viewModel.startEdit(pal) },
                onDuplicate = {
                    viewModel.duplicate(pal, copySuffix.format(pal.name))
                },
                onDelete = { deletePal = pal },
            )
        }
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                NeutralPillButton(
                    text = stringResource(R.string.pals_create),
                    onClick = {
                        viewModel.startCreate(PalsViewModel.PalTemplate.ASSISTANT)
                    },
                    modifier = Modifier.weight(1f),
                )
                NeutralPillButton(
                    text = stringResource(R.string.pals_create_roleplay),
                    onClick = {
                        viewModel.startCreate(PalsViewModel.PalTemplate.ROLEPLAY)
                    },
                    modifier = Modifier.weight(1f),
                )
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

/**
 * One assistant, kept deliberately quiet (user, 2026-12-13: the
 * page was confusing and too colourful). The disc is neutral with
 * only the icon in the theme tint, Active is a muted chip, and
 * Start chat is the card's single coloured action. Everything
 * else — use, edit, duplicate, delete — lives in the overflow
 * menu, so the action row can never overflow or clip (the old
 * row cut Duplicate off the card edge).
 */
@Composable
private fun AssistantCard(
    pal: Pal,
    isActive: Boolean,
    onStartChat: () -> Unit,
    onSetActive: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember(pal.id) { mutableStateOf(false) }
    SectionCard(shape = RoundedCornerShape(24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AssistantDisc(pal, neutral = true)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Text(
                        text = stringResource(R.string.pals_active),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (pal.description.isNotBlank()) {
            Text(
                text = pal.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            VibePrimaryButton(onClick = onStartChat) {
                Text(stringResource(R.string.pals_start_chat))
            }
            Spacer(Modifier.weight(1f))
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        painter = painterResource(
                            R.drawable.ic_keyline_more_horizontal,
                        ),
                        contentDescription = stringResource(R.string.chat_more),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
                VibeDropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    if (!isActive) {
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(R.string.pals_set_active))
                            },
                            onClick = {
                                menuExpanded = false
                                onSetActive()
                            },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(
                                        R.drawable.ic_keyline_circle_check,
                                    ),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.pals_edit)) },
                        onClick = {
                            menuExpanded = false
                            onEdit()
                        },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(
                                    R.drawable.ic_keyline_pen_line,
                                ),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.pals_duplicate)) },
                        onClick = {
                            menuExpanded = false
                            onDuplicate()
                        },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(
                                    R.drawable.ic_keyline_copy,
                                ),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.pals_delete)) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(
                                    R.drawable.ic_keyline_bin,
                                ),
                                contentDescription = null,
                            )
                        },
                        colors = MenuDefaults.itemColors(
                            textColor = MaterialTheme.colorScheme.error,
                            leadingIconColor = MaterialTheme.colorScheme.error,
                        ),
                    )
                }
            }
        }
    }
}

/** Secondary creation action: neutral pill, no accent fill. */
@Composable
private fun NeutralPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.height(48.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 12.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_keyline_plus),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

/**
 * The assistant's disc. In the list it is neutral — a quiet grey
 * disc with only the icon in the theme tint — so several
 * assistants do not turn the page into a row of colours. The
 * editor preview keeps the assistant's own colour, because that
 * is where the colour is being picked.
 */
@Composable
fun AssistantDisc(
    pal: Pal,
    size: androidx.compose.ui.unit.Dp = 44.dp,
    neutral: Boolean = false,
) {
    val fallback = MaterialTheme.colorScheme.primaryContainer
    val color = remember(pal.colorHex, fallback) {
        runCatching { Color(android.graphics.Color.parseColor(pal.colorHex)) }
            .getOrDefault(fallback)
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                if (neutral) {
                    MaterialTheme.colorScheme.surfaceVariant
                } else {
                    color.copy(alpha = 0.22f)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(assistantIconRes(pal.icon)),
            contentDescription = null,
            tint = if (neutral) MaterialTheme.colorScheme.primary else color,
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
    var character by rememberSaveable(pal.id) { mutableStateOf(pal.character) }
    var expressiveness by rememberSaveable(pal.id) {
        mutableStateOf(pal.expressiveness)
    }
    var thinkingMode by rememberSaveable(pal.id) {
        mutableStateOf(pal.thinkingMode)
    }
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
            val scrollState = rememberScrollState()
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .topScrollFade(
                        scrollState,
                        background = MaterialTheme.colorScheme
                            .surfaceContainerHigh,
                    )
                    .verticalScroll(scrollState),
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
                                .clickable(interactionSource = null, indication = null) { icon = key },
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
                // Character picker: the PIPO variant this agent
                // wears at the top of the chat in agent mode.
                Text(
                    text = stringResource(R.string.pals_field_character),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PalStore.CHARACTERS.forEach { key ->
                        val selected = key == character
                        Box(
                            modifier = Modifier
                                .size(52.dp)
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
                                .clickable(interactionSource = null, indication = null) {
                                    character = key
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            com.vibelocal.app.ui.common.PipoCharacter(
                                state = com.vibelocal.app.ui.common.PipoState.REST,
                                character = key,
                                modifier = Modifier.size(40.dp),
                            )
                        }
                    }
                }
                // Expressiveness: how often this agent's model may
                // react with emoji + character animation. Idle,
                // thinking and listening always play.
                Text(
                    text = stringResource(R.string.pals_field_expressiveness),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    PalStore.EXPRESSIVENESS.forEach { key ->
                        val selected = key == expressiveness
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
                                .clickable(interactionSource = null, indication = null) {
                                    expressiveness = key
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    when (key) {
                                        "off" -> R.string.pals_expressiveness_off
                                        "rare" -> R.string.pals_expressiveness_rare
                                        "expressive" ->
                                            R.string.pals_expressiveness_expressive
                                        else ->
                                            R.string.pals_expressiveness_balanced
                                    },
                                ),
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
                // Thinking mode: light caps reasoning on simple
                // turns only (tools, code and hard prompts keep
                // full thinking), deep starts Think harder.
                Text(
                    text = stringResource(R.string.pals_field_thinking),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    PalStore.THINKING_MODES.forEach { key ->
                        val selected = key == thinkingMode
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
                                .clickable(interactionSource = null, indication = null) {
                                    thinkingMode = key
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    when (key) {
                                        "light" -> R.string.pals_thinking_light
                                        "deep" -> R.string.pals_thinking_deep
                                        else -> R.string.pals_thinking_standard
                                    },
                                ),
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
                        // Parsed once per swatch, not per editor
                        // recomposition (every keystroke).
                        val fallback = MaterialTheme.colorScheme.primary
                        val color = remember(hex, fallback) {
                            runCatching {
                                Color(android.graphics.Color.parseColor(hex))
                            }.getOrDefault(fallback)
                        }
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
                                .clickable(interactionSource = null, indication = null) { colorHex = hex },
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
                                .clickable(interactionSource = null, indication = null) { tone = key }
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
                                "%.2f".format(java.util.Locale.US, temperature)
                            } else {
                                stringResource(R.string.pals_temperature_default)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(16.dp))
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
                            character = character,
                            expressiveness = expressiveness,
                            thinkingMode = thinkingMode,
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
