package com.vibelocal.app.ui.chats

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibelocal.app.R
import com.vibelocal.app.data.ChatSessionMeta
import com.vibelocal.app.ui.common.VibeDropdownMenu
import com.vibelocal.app.ui.common.rememberReducedMotion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.vibelocal.app.ui.common.VibeCheckbox

/**
 * One thread row of the chat history: title (one line, ellipsised —
 * tapping opens the full thread), checkbox in multi-select mode, and
 * the long-press menu (Rename, Pin/Unpin, Archive, Export, Select,
 * Delete). The menu is styled like the reference's per-chat card: a
 * rounded card, the chat's last-message date/time as a header at the
 * top, icon + label rows, Delete in red. Duplicate left the menu to
 * keep it tight (the reference shows four rows; the ViewModel still
 * has duplicateSession, so restoring the row is one line). Lives here
 * so the row is shared by the drawer history section; the rename
 * dialog itself is hoisted to the caller, which owns the rename
 * target state.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatHistoryThreadRow(
    session: ChatSessionMeta,
    // This chat's reply is generating right now: the right-
    // side dot slow-fades. A reply the user has not read yet
    // keeps the same dot solid. No dot otherwise, and never
    // before the title (user, 2026-12-23).
    generating: Boolean = false,
    unread: Boolean = false,
    selectionMode: Boolean,
    selected: Boolean,
    onOpenSession: (String) -> Unit,
    onToggleSelectSession: (String) -> Unit,
    onPinSession: (String, Boolean) -> Unit,
    onRequestRename: (ChatSessionMeta) -> Unit,
    onArchiveSession: (String) -> Unit,
    onExportSession: (String) -> Unit,
    onToggleSelectionMode: () -> Unit,
    onDeleteSession: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        if (selectionMode) {
                            onToggleSelectSession(session.id)
                        } else {
                            onOpenSession(session.id)
                        }
                    },
                    onLongClick = { menuExpanded = true },
                )
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionMode) {
                VibeCheckbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelectSession(session.id) },
                )
            }
            Text(
                text = session.title,
                // Drawer history item: Light 14.5 sp on the drawer's
                // pitch (12 + 21 line + 12 = 45 dp) — same lightened label
                // language as the menu rows.
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Light,
                ),
                // Theme colour (user, 2026-12-13): the title had
                // no explicit colour, so it inherited the default
                // black content colour and vanished on the dark
                // drawer. primary is the accent's readable shade
                // in both themes (deep in light, pastel in dark).
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // A pinned chat carries the pin mark on its own row
            // (user, 2026-12-28): the faint group header alone did
            // not say which rows were pinned, and it scrolls away.
            // Theme primary so it reads at a glance in both themes,
            // in the same right-side cluster as the status dot.
            if (session.pinned) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_pin),
                    contentDescription = stringResource(R.string.drawer_group_pinned),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp),
                )
            }
            if (generating || unread) {
                Spacer(Modifier.width(8.dp))
                ChatHistoryStatusDot(generating = generating)
            }
            // A branched chat shows the branch icon next to its name.
            if (session.branchedFrom != null) {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_git_branch),
                    contentDescription = stringResource(R.string.drawer_branched),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        // Photo-2 dropdown: small floating card anchored to the row,
        // date header on top, red Delete — the rounder 16 dp shape
        // comes from VibeDropdownMenu (M3's default is 4 dp).
        VibeDropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
        ) {
            // Built inside the menu content (composed only when
            // expanded): constructing a SimpleDateFormat for every
            // row that scrolls into the drawer was pure waste for
            // a header most rows never show. The header date is
            // the chat's LAST-message time — updatedAtMs is exactly
            // that (persistCurrent() rewrites it after every turn;
            // rename/pin/archive deliberately do not touch it), and
            // a chat with no messages yet keeps its creation time
            // there, which is the fallback the header wants.
            val dateFormat = remember {
                SimpleDateFormat("d MMMM yyyy 'at' HH:mm", Locale.getDefault())
            }
            Text(
                text = dateFormat.format(Date(session.updatedAtMs)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.drawer_rename)) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_pen_line),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = {
                    menuExpanded = false
                    onRequestRename(session)
                },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        if (session.pinned) stringResource(R.string.drawer_unpin)
                        else stringResource(R.string.drawer_pin),
                    )
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_pin),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = {
                    menuExpanded = false
                    onPinSession(session.id, !session.pinned)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.drawer_archive)) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_package),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = { menuExpanded = false; onArchiveSession(session.id) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.drawer_export)) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_download),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = { menuExpanded = false; onExportSession(session.id) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.drawer_select_item)) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_check),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = {
                    menuExpanded = false
                    if (!selectionMode) onToggleSelectionMode()
                    onToggleSelectSession(session.id)
                },
            )
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.drawer_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_keyline_bin),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                onClick = { menuExpanded = false; onDeleteSession(session.id) },
            )
        }
    }
}

/**
 * The small theme dot at the right of a history row (user,
 * 2026-12-23): solid for an unread reply, slow-fading while
 * its reply is generating. The fade is a lazy alpha
 * fade (1.6 s each way, read in the layer phase so only the
 * dot redraws), never a hard on/off flash; reduced motion
 * keeps it still at a mid alpha.
 */
@Composable
private fun ChatHistoryStatusDot(generating: Boolean) {
    val reducedMotion = rememberReducedMotion()
    val alpha = if (generating && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "historyDotBlink")
        val blink by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "historyDotAlpha",
        )
        blink
    } else if (generating) {
        0.6f
    } else {
        1f
    }
    val description = stringResource(
        if (generating) {
            R.string.drawer_chat_generating
        } else {
            R.string.drawer_chat_unread
        },
    )
    Box(
        modifier = Modifier
            .size(7.dp)
            .graphicsLayer { this.alpha = alpha }
            .background(MaterialTheme.colorScheme.primary, CircleShape)
            .semantics { contentDescription = description },
    )
}

/**
 * Sorts sessions for the drawer list: pinned first, then by last
 * message, newest on top. updatedAtMs IS the last-message time —
 * ChatViewModel.persistCurrent() rewrites it after every turn, and
 * rename/pin deliberately do not touch it — so a chat only moves
 * when a message lands in it. A chat with no messages yet keeps
 * its creation time (persistCurrent no-ops until the first real
 * user turn), which is the fallback the sort wants.
 */
internal fun sortedChatSessions(
    sessions: List<ChatSessionMeta>,
): List<ChatSessionMeta> {
    return sessions.sortedWith(
        compareByDescending<ChatSessionMeta> { it.pinned }
            .thenByDescending { it.updatedAtMs },
    )
}
