package com.vibelocal.app.ui.settings

import android.Manifest
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.vibelocal.app.R
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.core.SPECULATIVE_DRAFT_LENGTHS
import com.vibelocal.app.data.AccentColor
import com.vibelocal.app.data.UserProfile
import com.vibelocal.app.ui.common.VibeDropdownMenu
import com.vibelocal.app.ui.common.SectionCard
import com.vibelocal.app.ui.common.VibePrimaryButton
import com.vibelocal.app.ui.common.VibeSwitch
import com.vibelocal.app.ui.theme.LocalVibeAccent
import com.vibelocal.app.ui.theme.LocalVibeDark
import com.vibelocal.app.ui.theme.VibeSpacing
import java.io.File
import kotlinx.coroutines.launch

/**
 * "My Profile" (user, 2026-12-12): the person themselves — photo,
 * name, what to call them, about/interests/notes. The model reads
 * it as system-prompt context (ChatViewModel) so it knows who it
 * is talking to; the photo is shared only with the toggle on and
 * only to a vision-capable loaded model. Everything is stored in
 * the app-private data directory, never uploaded.
 */
@Composable
fun ProfilePage() {
    val context = LocalContext.current
    val container = remember {
        (context.applicationContext as VibeLocalApp).container
    }
    val scope = rememberCoroutineScope()
    // Instant form: the cached profile when this process has one
    // (prefetched when Settings opened), else an empty profile —
    // never a blank page waiting on IO while the model is
    // thinking (user, 2026-12-13). The real load replaces it
    // when it lands (keyed fields refill).
    var profile by remember {
        mutableStateOf(container.profile.cached() ?: UserProfile())
    }
    var photoVersion by remember { mutableIntStateOf(0) }
    // The form fields are keyed on this, NOT on the profile
    // object: replacing `profile` (photo import/remove, Save)
    // must never reset the form and wipe unsaved edits — the
    // same bug the share-photo toggle fix removed. Only the
    // initial load refills the fields.
    var formGeneration by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        profile = container.profile.load()
        formGeneration++
    }

    fun importPhoto(uri: Uri) {
        scope.launch {
            try {
                val ok = container.profile.importPhoto(uri)
                if (ok) {
                    photoVersion++
                    profile = profile.copy(hasPhoto = true)
                } else {
                    Toast.makeText(
                        context,
                        R.string.profile_photo_failed,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            } finally {
                // The camera capture is staging only; the profile
                // store keeps its own cropped copy.
                runCatching {
                    File(File(context.cacheDir, "camera"), "profile-capture.jpg")
                        .delete()
                }
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> if (uri != null) importPhoto(uri) }

    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val cameraCapture = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = cameraUri
        if (success && uri != null) {
            importPhoto(uri)
        } else {
            runCatching {
                File(File(context.cacheDir, "camera"), "profile-capture.jpg")
                    .delete()
            }
        }
        cameraUri = null
    }
    fun launchCamera() {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "profile-capture.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        cameraUri = uri
        cameraCapture.launch(uri)
    }
    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) launchCamera() }

    val current = profile
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(VibeSpacing.sectionGap),
    ) {
        run {
            item {
                SectionCard(shape = RoundedCornerShape(24.dp)) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        ProfileAvatar(
                            photoPath = container.profile.photoPath(),
                            photoVersion = photoVersion,
                            displayName = current.displayName,
                            size = 104.dp,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            VibePrimaryButton(
                                onClick = {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.ImageOnly,
                                        ),
                                    )
                                },
                            ) {
                                Text(
                                    stringResource(
                                        if (current.hasPhoto) {
                                            R.string.profile_photo_change
                                        } else {
                                            R.string.profile_photo_add
                                        },
                                    ),
                                )
                            }
                            TextButton(
                                onClick = {
                                    cameraPermission.launch(Manifest.permission.CAMERA)
                                },
                            ) {
                                Text(stringResource(R.string.profile_photo_camera))
                            }
                            if (current.hasPhoto) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            container.profile.removePhoto()
                                            photoVersion++
                                            profile = profile.copy(
                                                hasPhoto = false,
                                            )
                                        }
                                    },
                                ) {
                                    Text(
                                        text = stringResource(R.string.profile_photo_remove),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item {
              key(formGeneration) {
                ProfileFields(
                    initial = current,
                    onSharePhotoChange = { enabled ->
                        // Immediate, like Pro mode below: the
                        // switch must not wait for Save. The
                        // result is deliberately NOT assigned to
                        // `profile`: the fields below are keyed
                        // on it, so a fresh profile object would
                        // reset the form and wipe any unsaved
                        // edits. The switch's own state already
                        // shows the new value, and Save carries
                        // it too.
                        scope.launch {
                            container.profile.setSharePhoto(enabled)
                        }
                    },
                    onSave = { edited ->
                        scope.launch {
                            profile = container.profile.save(edited)
                            Toast.makeText(
                                context,
                                R.string.profile_saved,
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )
              }
            }
        }
        // Pro mode lives here (user, 2026-12-13): he could not
        // find the Thinking levels toggle buried in Advanced
        // model settings, so the one Pro switch sits in
        // My Profile, default off. It controls the thinking
        // wheel, message metadata, context numbers and speed;
        // off keeps the chat clean for beginners.
        item {
            var proMode by remember {
                mutableStateOf(container.prefs.proMode)
            }
            SectionCard(shape = RoundedCornerShape(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.profile_pro_mode),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(
                                R.string.profile_pro_mode_body,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    VibeSwitch(
                        checked = proMode,
                        onCheckedChange = { enabled ->
                            proMode = enabled
                            container.prefs.proMode = enabled
                        },
                    )
                }
                // Speculative decoding settings live in the
                // Pro mode section (user, 2026-12-16): they are
                // Pro controls, so they appear with Pro mode
                // and nowhere else in Settings.
                if (proMode) {
                    var speculative by remember {
                        mutableStateOf(container.prefs.speculativeEnabled)
                    }
                    var draftPath by remember {
                        mutableStateOf(container.prefs.draftModelPath)
                    }
                    var draftLength by remember {
                        mutableStateOf(container.prefs.draftLength)
                    }
                    var draftBackend by remember {
                        mutableStateOf(container.prefs.draftBackend)
                    }
                    val models = remember {
                        container.repository.listModels()
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(
                                R.string.settings_speculative,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(16.dp))
                        VibeSwitch(
                            checked = speculative,
                            onCheckedChange = { enabled ->
                                speculative = enabled
                                container.prefs.speculativeEnabled =
                                    enabled
                            },
                        )
                    }
                    var draftExpanded by remember {
                        mutableStateOf(false)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.settings_draft),
                            modifier = Modifier.weight(1f),
                        )
                        Box {
                            TextButton(
                                onClick = { draftExpanded = true },
                            ) {
                                Text(
                                    models.firstOrNull {
                                        it.path == draftPath
                                    }?.name ?: stringResource(
                                        R.string.settings_draft_none,
                                    ),
                                )
                            }
                            VibeDropdownMenu(
                                expanded = draftExpanded,
                                onDismissRequest = {
                                    draftExpanded = false
                                },
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                R.string.settings_draft_none,
                                            ),
                                        )
                                    },
                                    onClick = {
                                        draftExpanded = false
                                        draftPath = null
                                        container.prefs.draftModelPath =
                                            null
                                    },
                                )
                                models.forEach { model ->
                                    DropdownMenuItem(
                                        text = { Text(model.name) },
                                        onClick = {
                                            draftExpanded = false
                                            draftPath = model.path
                                            // DFlash2 drafts a
                                            // 15-token block.
                                            if (model.path.contains(
                                                    "dflash2",
                                                    ignoreCase = true,
                                                )
                                            ) {
                                                draftLength = 15
                                                container.prefs
                                                    .draftLength = 15
                                            }
                                            container.prefs
                                                .draftModelPath =
                                                model.path
                                        },
                                    )
                                }
                            }
                        }
                    }
                    OptionDropdown(
                        label = stringResource(
                            R.string.settings_draft_length,
                        ),
                        value = draftLength.toString(),
                        options = SPECULATIVE_DRAFT_LENGTHS.map {
                            it.toString() to it.toString()
                        },
                        onSelect = { selected ->
                            selected?.toIntOrNull()?.let { length ->
                                draftLength = length
                                container.prefs.draftLength = length
                            }
                        },
                    )
                    OptionDropdown(
                        label = stringResource(
                            R.string.settings_draft_backend,
                        ),
                        value = draftBackend,
                        options = listOf(
                            "cpu" to stringResource(
                                R.string.settings_draft_backend_cpu,
                            ),
                            "vulkan" to stringResource(
                                R.string.settings_draft_backend_gpu,
                            ),
                            "hybrid" to stringResource(
                                R.string.settings_draft_backend_hybrid,
                            ),
                            "hexagon" to stringResource(
                                R.string.settings_draft_backend_hexagon,
                            ),
                        ),
                        onSelect = { selected ->
                            selected?.let { backend ->
                                draftBackend = backend
                                container.prefs.draftBackend = backend
                            }
                        },
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_draft_hint,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_draft_backend_hint,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        // Privacy note last (user, 2026-12-13): the form leads,
        // the reassurance sits at the bottom of the page.
        item {
            SectionCard(shape = RoundedCornerShape(24.dp)) {
                Text(
                    text = stringResource(R.string.profile_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ProfileFields(
    initial: UserProfile,
    onSharePhotoChange: (Boolean) -> Unit,
    onSave: (UserProfile) -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var callName by remember { mutableStateOf(initial.callName) }
    var about by remember { mutableStateOf(initial.about) }
    var interests by remember { mutableStateOf(initial.interests) }
    var notes by remember { mutableStateOf(initial.notes) }
    var sharePhoto by remember {
        mutableStateOf(initial.sharePhotoWithModel)
    }

    SectionCard(shape = RoundedCornerShape(24.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.profile_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = callName,
            onValueChange = { callName = it },
            label = { Text(stringResource(R.string.profile_call_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = about,
            onValueChange = { about = it },
            label = { Text(stringResource(R.string.profile_about)) },
            placeholder = { Text(stringResource(R.string.profile_about_hint)) },
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = interests,
            onValueChange = { interests = it },
            label = { Text(stringResource(R.string.profile_interests)) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it },
            label = { Text(stringResource(R.string.profile_notes)) },
            placeholder = { Text(stringResource(R.string.profile_notes_hint)) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.profile_share_photo),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.profile_share_photo_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.width(16.dp))
            VibeSwitch(
                checked = sharePhoto,
                onCheckedChange = {
                    sharePhoto = it
                    onSharePhotoChange(it)
                },
            )
        }
        VibePrimaryButton(
            onClick = {
                onSave(
                    initial.copy(
                        name = name,
                        callName = callName,
                        about = about,
                        interests = interests,
                        notes = notes,
                        sharePhotoWithModel = sharePhoto,
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.common_save))
        }
    }
}

/**
 * Profile avatar: the stored photo when set, else the
 * Wikimedia Commons "Default pfp" person mark recoloured
 * from the selected accent (user, 2027-01-01). The deep
 * accent shade is the disc and its pale bubble shade is
 * the person, matching the supplied blue reference while
 * following every theme in light and dark. BLACK uses its
 * light dark-theme foreground for the person because its
 * bubble shade is charcoal like the disc.
 *
 * The placeholder is always the circular disc from the
 * reference, including in the drawer where a real photo
 * uses a rounded square. No initial letter.
 */
@Composable
fun ProfileAvatar(
    photoPath: String?,
    photoVersion: Int = 0,
    displayName: String = "",
    size: androidx.compose.ui.unit.Dp = 56.dp,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
) {
    val bitmap = remember(photoPath, photoVersion) {
        photoPath?.let { path -> profileAvatarBitmap(path, photoVersion) }
    }
    val ink = MaterialTheme.colorScheme.onSurface
    val dark = LocalVibeDark.current
    val accent = LocalVibeAccent.current
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .then(
                if (bitmap != null) {
                    Modifier
                        .background(
                            Brush.verticalGradient(
                                if (dark) {
                                    listOf(
                                        ink.copy(alpha = 0.16f),
                                        ink.copy(alpha = 0.09f),
                                    )
                                } else {
                                    listOf(
                                        ink.copy(alpha = 0.05f),
                                        ink.copy(alpha = 0.12f),
                                    )
                                },
                            ),
                        )
                        .border(1.dp, ink.copy(alpha = 0.10f), shape)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> Image(
                bitmap = bitmap,
                contentDescription = stringResource(R.string.profile_photo),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            else -> DefaultProfilePlaceholder(
                ground = accent.primaryLight,
                person = if (accent == AccentColor.BLACK) {
                    accent.primaryDark
                } else {
                    accent.bubble
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Default profile picture based on Wikimedia Commons
 * File:Default_pfp.svg: a full circular ground, a pale
 * round head, and a wide shallow shoulder ellipse with
 * clear ground between head and shoulders and below the
 * shoulders. Only the colours are theme-derived; the
 * proportions stay fixed at drawer and profile sizes.
 */
@Composable
private fun DefaultProfilePlaceholder(
    ground: Color,
    person: Color,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.profile_photo)
    Canvas(
        modifier = modifier.semantics {
            contentDescription = description
        },
    ) {
        val diameter = minOf(size.width, size.height)
        val left = (size.width - diameter) / 2f
        val top = (size.height - diameter) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)

        // The reference has light falling from the upper
        // left. Keep the shift small so the disc still
        // reads as the exact selected theme colour.
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(
                    lerp(ground, person, 0.16f),
                    ground,
                    lerp(ground, Color.Black, 0.08f),
                ),
                start = Offset(left, top),
                end = Offset(left + diameter, top + diameter),
            ),
            radius = diameter / 2f,
            center = center,
        )
        drawCircle(
            color = person.copy(alpha = 0.55f),
            radius = diameter * 0.492f,
            center = center,
            style = Stroke(width = diameter * 0.012f),
        )

        val personBrush = Brush.linearGradient(
            colors = listOf(
                lerp(person, Color.White, 0.38f),
                person,
            ),
            start = Offset(left, top),
            end = Offset(left + diameter, top + diameter),
        )
        drawCircle(
            brush = personBrush,
            radius = diameter * 0.145f,
            center = Offset(center.x, top + diameter * 0.375f),
        )
        drawOval(
            brush = personBrush,
            topLeft = Offset(
                left + diameter * 0.165f,
                top + diameter * 0.625f,
            ),
            size = Size(diameter * 0.67f, diameter * 0.27f),
        )
    }
}

/**
 * Process-wide one-entry avatar cache. The avatar lives in a
 * LazyColumn item, so scrolling it off-screen disposed the old
 * remember and scrolling back re-decoded the photo file on the
 * main thread mid-scroll — the chat-thumbnail re-decode, Settings
 * edition. The stored photo is at most 512 px (UserProfile
 * scales on import), so one cached bitmap is bounded. Keyed by
 * path + version + file stamp: the version counter restarts with
 * the page, so the stamp is what stops a re-imported photo from
 * hitting the previous photo's cache entry.
 */
private object ProfileAvatarCache {
    var key: List<Any>? = null
    var bitmap: ImageBitmap? = null
}

private fun profileAvatarBitmap(path: String, version: Int): ImageBitmap? {
    val file = File(path)
    val key = listOf(path, version, file.lastModified(), file.length())
    if (ProfileAvatarCache.key == key) return ProfileAvatarCache.bitmap
    val decoded = runCatching { BitmapFactory.decodeFile(path) }
        .getOrNull()?.asImageBitmap()
    ProfileAvatarCache.key = key
    ProfileAvatarCache.bitmap = decoded
    return decoded
}
