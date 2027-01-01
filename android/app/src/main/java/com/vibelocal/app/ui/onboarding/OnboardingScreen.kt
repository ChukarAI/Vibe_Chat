package com.vibelocal.app.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vibelocal.app.R
import com.vibelocal.app.VibeLocalApp
import com.vibelocal.app.data.DownloadController
import com.vibelocal.app.ui.common.ErrorBanner
import com.vibelocal.app.ui.common.modelBadgeLabel
import com.vibelocal.app.ui.common.NavigationGuard
import com.vibelocal.app.ui.common.rememberReducedMotion
import com.vibelocal.app.ui.common.topScrollFade
import com.vibelocal.app.ui.vibebench.VibeBenchViewModel
import kotlinx.coroutines.delay

/**
 * First-run onboarding (user, 2026-12-19): black
 * starfield, wireframe globe, the Vibe Chat balloon logo
 * over the globe, one glass bubble that rises
 * from the bottom edge into the globe, prompt chips floating
 * around it, white pill CTA. Steps: Welcome -> phone check
 * (explicit consent before anything is sent) -> model list
 * (community Vibe Bench score + tok/s when a real row exists,
 * direct Hugging Face download) -> Auto-tune on the spot ->
 * two-question survey -> the bubble stretches into the chat
 * capsule and hands over to chat. Skip is on every step.
 *
 * The step is persisted, so a process kill resumes mid-flow.
 * Nothing is sent to the server before the consent tap, and
 * no speed/score/percentage is shown without a real measured
 * row behind it.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val container = (context.applicationContext as VibeLocalApp).container
    val vm: OnboardingViewModel = viewModel(factory = OnboardingViewModel.Factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val reduced = rememberReducedMotion()

    var step by rememberSaveable {
        mutableStateOf(OnboardingStep.fromStored(container.prefs.onboardingStep))
    }
    var selectedFilename by rememberSaveable {
        mutableStateOf(container.prefs.onboardingSelectedModel)
    }

    LaunchedEffect(step) {
        container.prefs.onboardingStep = step.name
        if (step == OnboardingStep.MODEL || step == OnboardingStep.TUNE) vm.load()
    }
    val selectModel: (String) -> Unit = { filename ->
        selectedFilename = filename
        container.prefs.onboardingSelectedModel = filename
    }
    val finish: () -> Unit = {
        container.prefs.onboardingStep = OnboardingStep.WELCOME.name
        container.prefs.onboardingSelectedModel = null
        onDone()
    }
    // Back walks the steps; on the morph exit it finishes
    // instead of reopening the survey behind the user.
    BackHandler(enabled = step != OnboardingStep.WELCOME) {
        if (NavigationGuard.tryNavigate()) {
            if (step == OnboardingStep.MORPH) finish() else step = step.previous()
        }
    }
    // Ordinal of the step being left, for transition direction.
    // LaunchedEffect runs after the transition starts, so during
    // AnimatedContent this still holds the previous step.
    var previousStepOrdinal by remember { mutableStateOf(step.ordinal) }
    LaunchedEffect(step) { previousStepOrdinal = step.ordinal }

    // The bubble rises once: planet -> orb. Reference
    // opening is swipe-up-to-enter; a slow auto-rise is the
    // fallback so nobody is stuck on the dome.
    val bubble = remember { Animatable(if (reduced) 1f else 0f) }
    var bubbleStarted by remember { mutableStateOf(reduced) }
    val enterBubble: () -> Unit = { bubbleStarted = true }
    LaunchedEffect(bubbleStarted) {
        if (bubbleStarted && bubble.value < 1f) {
            bubble.animateTo(
                1f,
                animationSpec = tween(1150, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
            )
        }
    }
    LaunchedEffect(Unit) {
        if (!reduced) {
            delay(900)
            bubbleStarted = true
        }
    }

    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    CompositionLocalProvider(
        LocalBalloonPalette provides if (dark) BalloonDarkPalette else BalloonLightPalette,
    ) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BalloonBlack),
    ) {
        // Globe + bubble sit behind the welcome/check heroes;
        // later steps keep a dimmer globe as a backdrop. Its
        // own composable so download-progress recompositions
        // of this screen never redraw the starfield/globe.
        OnboardingBackdrop(
            heroAlpha = when (step) {
                OnboardingStep.WELCOME -> 1f
                OnboardingStep.CHECK -> 0.55f
                OnboardingStep.MORPH -> 0.35f
                else -> 0.16f
            },
            bubbleAlpha = if (step == OnboardingStep.MORPH) 0f else 1f,
            bubble = bubble.asState(),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            // Back (from the second step), progress dots, and
            // Skip on every step (the morph step is the exit
            // itself, so it keeps only the dots).
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.CenterStart) {
                    if (step != OnboardingStep.WELCOME &&
                        step != OnboardingStep.MORPH
                    ) {
                        val backLabel = stringResource(R.string.onboarding_back)
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(BalloonGlass.copy(alpha = 0.72f))
                                .border(0.5.dp, BalloonHairline, CircleShape)
                                .semantics { contentDescription = backLabel }
                                .clickable(role = Role.Button) {
                                    if (NavigationGuard.tryNavigate()) {
                                        step = step.previous()
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(
                                    R.drawable.ic_keyline_arrow_left,
                                ),
                                contentDescription = null,
                                tint = BalloonMuted,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                StepDots(
                    step = step,
                    modifier = Modifier.weight(1f),
                )
                Box(Modifier.width(76.dp), contentAlignment = Alignment.CenterEnd) {
                    if (step != OnboardingStep.MORPH) {
                        TextButton(
                            onClick = finish,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(BalloonGlass.copy(alpha = 0.72f))
                                .border(0.5.dp, BalloonHairline, RoundedCornerShape(50)),
                        ) {
                            Text(
                                stringResource(R.string.onboarding_skip_short),
                                color = BalloonMuted,
                                fontSize = 14.sp,
                            )
                        }
                    }
                }
            }

            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val forward = targetState.ordinal >= previousStepOrdinal
                    (fadeIn(tween(260)) + slideInVertically(tween(320)) {
                        if (forward) it / 14 else -it / 14
                    }).togetherWith(fadeOut(tween(160)))
                },
                label = "onboardingStep",
                modifier = Modifier.weight(1f),
            ) { current ->
                when (current) {
                    OnboardingStep.WELCOME -> WelcomeStep(
                        bubble = bubble.asState(),
                        onSwipeEnter = enterBubble,
                        onStart = { step = OnboardingStep.CHECK },
                    )
                    OnboardingStep.CHECK -> CheckStep(
                        state = state,
                        onCheck = {
                            vm.checkCommunity()
                            step = OnboardingStep.MODEL
                        },
                        onLocal = { step = OnboardingStep.MODEL },
                    )
                    OnboardingStep.MODEL -> ModelStep(
                        state = state,
                        downloads = downloads,
                        statFor = { vm.statFor(it) },
                        fits = { vm.fits(it) },
                        ramNeedMb = { vm.ramNeedMb(it) },
                        isDownloaded = { vm.isDownloaded(it) },
                        onDownload = { entry ->
                            selectModel(entry.filename)
                            vm.download(entry)
                        },
                        onCancel = { vm.cancelDownload(it) },
                        onUse = { entry ->
                            selectModel(entry.filename)
                            step = OnboardingStep.TUNE
                        },
                        onContinue = { step = OnboardingStep.TUNE },
                    )
                    OnboardingStep.TUNE -> TuneStep(
                        state = state,
                        downloads = downloads,
                        selectedFilename = selectedFilename,
                        modelPath = { entry -> vm.modelPath(entry) },
                        onCancelDownload = { vm.cancelDownload(it) },
                        onRetryDownload = { entry -> vm.download(entry) },
                        onContinue = { step = OnboardingStep.SURVEY },
                    )
                    OnboardingStep.SURVEY -> SurveyStep(
                        onDone = { name, picks, style ->
                            vm.saveSurvey(name, picks, style)
                            step = OnboardingStep.MORPH
                        },
                    )
                    OnboardingStep.MORPH -> MorphStep(onEnterChat = finish)
                }
            }
        }
    }
    }
}

/**
 * Starfield + globe + bubble, isolated from the screen's
 * state/download recompositions: with stable params Compose
 * skips it entirely, and the bubble value is read only in
 * the canvas draw block.
 */
@Composable
private fun OnboardingBackdrop(
    heroAlpha: Float,
    bubbleAlpha: Float,
    bubble: State<Float>,
) {
    // Hero geometry follows the real screen: the globe, ring
    // and orb share one centre at 43% of the height, sized
    // from the width, so a short or narrow phone keeps the
    // orb inside the globe instead of drifting off it (the
    // old fixed 234dp/300dp offsets only lined up at
    // 390x844).
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val globeSize = minOf(maxWidth * 0.80f, maxHeight * 0.38f, 300.dp)
        val heroCenterY = maxHeight * 0.43f
        PrismStreaks(Modifier.fillMaxSize().alpha(heroAlpha))
        Starfield(Modifier.fillMaxSize().alpha(0.4f + heroAlpha * 0.6f))
        WireGlobe(
            modifier = Modifier
                .size(globeSize)
                .align(Alignment.TopCenter)
                .offset(y = heroCenterY - globeSize / 2)
                .alpha(heroAlpha),
        )
        // Tilted prism ring around the globe, arriving
        // with the orb (draw-phase progress read only).
        PrismRing(
            progress = { bubble.value },
            modifier = Modifier
                .size(width = globeSize * 1.22f, height = globeSize * 0.68f)
                .align(Alignment.TopCenter)
                .offset(y = heroCenterY - globeSize * 0.34f)
                .alpha(heroAlpha),
        )
        GlassBubble(
            progress = { bubble.value },
            modifier = Modifier
                .fillMaxSize()
                .alpha(heroAlpha * bubbleAlpha),
        )
    }
}

/** Five quiet dots: where the user is in the setup. */
@Composable
private fun StepDots(step: OnboardingStep, modifier: Modifier = Modifier) {
    val total = OnboardingStep.SURVEY.ordinal + 1
    val current = minOf(step.ordinal, total - 1)
    val description = stringResource(
        R.string.onboarding_step_progress,
        current + 1,
        total,
    )
    Row(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = description
        },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(total) { index ->
            val active = index == current
            val done = index < current || step == OnboardingStep.MORPH
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(width = if (active) 18.dp else 6.dp, height = 6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        when {
                            active -> BalloonText
                            done -> BalloonMuted
                            else -> BalloonMuted.copy(alpha = 0.35f)
                        },
                    ),
            )
        }
    }
}

/** White pill CTA, the reference's "Let's go" button. */
@Composable
private fun BalloonCta(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    heightDp: Int = 58,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(RoundedCornerShape(50))
            .background(if (enabled) LocalBalloonPalette.current.ctaBackground else LocalBalloonPalette.current.ctaBackground.copy(alpha = 0.35f))
            .border(1.dp, PrismCtaBrush, RoundedCornerShape(50))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = LocalBalloonPalette.current.ctaText,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun BalloonGhost(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = BalloonMuted, fontSize = 14.5.sp)
    }
}

@Composable
private fun WelcomeStep(
    bubble: State<Float>,
    onSwipeEnter: () -> Unit,
    onStart: () -> Unit,
) {
    // Reference sequence: balloon wordmark over the rising
    // dome ("Swipe up to enter"), wordmark dissolves as the
    // bubble shrinks into the globe orb, stickers burst
    // upward, headline + white pill settle below. The bubble
    // value is read only in layer blocks below (plus three
    // threshold booleans), so its entry animation recomposes
    // nothing — it used to recompose this whole step, logo
    // and stickers included, every frame.
    val reduced = rememberReducedMotion()
    val clock = rememberBalloonClock(reduced)
    val swipeVisible by remember { derivedStateOf { bubble.value < 0.4f } }
    val revealed by remember { derivedStateOf { bubble.value > 0.962f } }
    // Rotating third headline line, like the reference.
    val rotating = listOf(
        stringResource(R.string.onboarding_welcome_rot1),
        stringResource(R.string.onboarding_welcome_rot2),
        stringResource(R.string.onboarding_welcome_rot3),
    )
    var rotIndex by remember { mutableStateOf(0) }
    LaunchedEffect(revealed, reduced) {
        if (revealed && !reduced) {
            while (true) {
                delay(2600)
                rotIndex = (rotIndex + 1) % rotating.size
            }
        }
    }
    val swipeLabel = stringResource(R.string.onboarding_swipe_up)
    val density = LocalDensity.current
    val logoRisePx = with(density) { 44.dp.toPx() }
    val darkPalette = LocalBalloonPalette.current.dark
    val rotatingColors = if (darkPalette) {
        listOf(Color(0xFFD6BCFA), Color(0xFFA8E6FF), Color(0xFFFFD9B3))
    } else {
        listOf(Color(0xFF6D28D9), Color(0xFF0369A1), Color(0xFFC2410C))
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            // Tap anywhere (or swipe up) to enter; nobody has
            // to wait for the auto-rise fallback.
            .semantics {
                contentDescription = swipeLabel
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = !revealed,
                role = Role.Button,
                onClick = onSwipeEnter,
            )
            .pointerInput(Unit) {
                detectVerticalDragGestures { _, dragAmount ->
                    if (dragAmount < -6f && bubble.value < 0.05f) onSwipeEnter()
                }
            },
    ) {
        // Content-area hero centre, matching the backdrop's
        // 43%-of-screen globe centre once the top bar is
        // subtracted; chips orbit the orb, not a fixed offset.
        val heroCenterY = maxHeight * 0.39f
        val chipRadius = (maxWidth.value * 0.38f).coerceAtMost(150f)
        val headlineSp = if (maxHeight < 640.dp) 24.sp else 27.sp
        val headlineLineSp = if (maxHeight < 640.dp) 29.sp else 33.sp
        // Wordmark, upper-middle, dissolves on entry.
        run {
            VibeChatBalloonLogo(
                clock = clock,
                reduced = reduced,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = maxHeight * 0.045f)
                    .graphicsLayer {
                        val p = bubble.value.coerceIn(0f, 1f)
                        // The wordmark settles smaller above
                        // the orb instead of dissolving away.
                        // Rise is in dp (converted once), not a
                        // raw pixel count that changed with
                        // screen density.
                        val settle = 1f - p * 0.32f
                        scaleX = settle
                        scaleY = settle
                        translationY = -p * logoRisePx
                    },
            )
        }
        // Sticker burst above the globe orb.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = heroCenterY - 14.dp)
                .graphicsLayer {
                    val reveal = ((bubble.value - 0.62f) / 0.38f).coerceIn(0f, 1f)
                    alpha = reveal
                    translationY = (1f - reveal) * 90f
                    val grow = 0.55f + reveal * 0.45f
                    scaleX = grow
                    scaleY = grow
                },
            contentAlignment = Alignment.Center,
        ) {
            FloatingChip(
                R.drawable.ic_keyline_message_sparkles,
                stringResource(R.string.onboarding_chip_poem),
                angleDeg = -128f, radiusDp = chipRadius, phase = 0.1f, rotationDeg = -6f,
                clock = clock, reduced = reduced,
            )
            FloatingChip(
                R.drawable.ic_keyline_eye,
                stringResource(R.string.onboarding_chip_photo),
                angleDeg = -52f, radiusDp = chipRadius * 0.99f, phase = 0.45f, rotationDeg = 5f,
                clock = clock, reduced = reduced,
            )
            FloatingChip(
                R.drawable.ic_keyline_code,
                stringResource(R.string.onboarding_chip_code),
                angleDeg = -162f, radiusDp = chipRadius * 0.79f, phase = 0.7f, rotationDeg = -4f,
                clock = clock, reduced = reduced,
            )
            FloatingChip(
                R.drawable.ic_keyline_mic,
                stringResource(R.string.onboarding_chip_voice),
                angleDeg = -18f, radiusDp = chipRadius * 0.81f, phase = 0.25f, rotationDeg = 7f,
                clock = clock, reduced = reduced,
            )
        }
        // Swipe hint inside the dome, below the orb.
        if (swipeVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = heroCenterY + maxHeight * 0.16f)
                    .graphicsLayer {
                        alpha = 1f - bubble.value.coerceIn(0f, 1f) * 2.5f
                    }
                    .clearAndSetSemantics { },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_chevron_down),
                    contentDescription = null,
                    tint = BalloonMuted,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = 180f },
                )
                Text(
                    stringResource(R.string.onboarding_swipe_up),
                    color = BalloonMuted,
                    fontSize = 13.sp,
                )
            }
        }
        // Headline + pill, settled frame proportions: big
        // empty gap above the button.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(
                    if (revealed) Modifier else Modifier.clearAndSetSemantics { },
                )
                .graphicsLayer {
                    val reveal = ((bubble.value - 0.62f) / 0.38f).coerceIn(0f, 1f)
                    alpha = reveal
                    translationY = (1f - reveal) * 36f
                },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.onboarding_welcome_line1),
                color = BalloonText,
                fontSize = headlineSp,
                lineHeight = headlineLineSp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(R.string.onboarding_welcome_line2),
                color = BalloonText,
                fontSize = headlineSp,
                lineHeight = headlineLineSp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
            AnimatedContent(
                targetState = rotIndex,
                transitionSpec = {
                    (fadeIn(tween(320)) + slideInVertically(tween(320)) { it / 2 })
                        .togetherWith(fadeOut(tween(200)))
                },
                label = "welcomeRotating",
            ) { index ->
                Text(
                    rotating[index],
                    color = rotatingColors[index % rotatingColors.size],
                    fontSize = headlineSp,
                    lineHeight = headlineLineSp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.onboarding_welcome_sub),
                color = BalloonMuted,
                fontSize = 14.5.sp,
                lineHeight = 21.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
            Spacer(Modifier.height(30.dp))
            BalloonCta(
                stringResource(R.string.onboarding_lets_go),
                onStart,
                modifier = Modifier.padding(horizontal = 4.dp),
                // The pill fades in with the headline; until
                // then it must not take taps it cannot show.
                enabled = revealed,
            )
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun CheckStep(
    state: OnboardingUiState,
    onCheck: () -> Unit,
    onLocal: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Text(
            stringResource(R.string.onboarding_check_title),
            color = BalloonText,
            fontSize = 26.sp,
            lineHeight = 33.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.onboarding_check_body),
            color = BalloonMuted,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        Spacer(Modifier.height(22.dp))
        // Exactly what leaves the phone, shown before it does.
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(BalloonGlass.copy(alpha = 0.9f))
                .border(0.5.dp, BalloonHairline, RoundedCornerShape(50))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // (pill wraps to two lines on narrow phones
            // instead of ellipsising the consent text)
            Icon(
                painter = painterResource(R.drawable.ic_keyline_smartphone),
                contentDescription = null,
                tint = BalloonText,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(8.dp))
            // Exactly the two values the request carries:
            // the model code and the chip name. The friendly
            // label is not what leaves the phone.
            Text(
                if (state.socChip.isNullOrBlank()) {
                    stringResource(R.string.onboarding_check_sends, state.deviceModel)
                } else {
                    stringResource(
                        R.string.onboarding_check_sends_soc,
                        state.deviceModel,
                        state.socChip,
                    )
                },
                color = BalloonText,
                fontSize = 13.5.sp,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.onboarding_check_nothing_else),
            color = BalloonMuted,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.weight(1f))
        BalloonCta(stringResource(R.string.onboarding_check_button), onCheck)
        Spacer(Modifier.height(6.dp))
        BalloonGhost(stringResource(R.string.onboarding_check_local), onLocal)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ModelStep(
    state: OnboardingUiState,
    downloads: Map<String, DownloadController.DownloadState>,
    statFor: (MobileCatalogEntry) -> com.vibelocal.app.core.DeviceSpeedStat?,
    fits: (MobileCatalogEntry) -> Boolean?,
    ramNeedMb: (MobileCatalogEntry) -> Long,
    isDownloaded: (MobileCatalogEntry) -> Boolean,
    onDownload: (MobileCatalogEntry) -> Unit,
    onCancel: (String) -> Unit,
    onUse: (MobileCatalogEntry) -> Unit,
    onContinue: () -> Unit,
) {
    // Ranked once per real input (RAM scan, community rows,
    // downloaded set) — download progress ticks recompose
    // this step and must not re-rank the catalog each time.
    val ranked = remember(state.ramFreeMb, state.communityStats, state.downloadedFilenames) {
        val entries = MOBILE_CATALOG_ANDROID.filter { it.standalone }
        val byId = entries.associateBy { it.id }
        rankOnboardingModels(
            entries.map { entry ->
                ModelFitInput(
                    id = entry.id,
                    fits = fits(entry),
                    isOnboardingDefault = entry.isOnboarding,
                    sizeBytes = entry.sizeBytes,
                    hasCommunityRow = statFor(entry) != null,
                    downloaded = isDownloaded(entry),
                )
            },
        ).mapNotNull { byId[it.id] }
    }
    // Freeze the order once the scan (and the community
    // check, when the user asked for it) has landed: a
    // finished download or a late stats row must not make
    // cards jump under the user's finger. Card state still
    // flips in place.
    var frozenOrder by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(state.loading, state.communityLoading, ranked) {
        if (frozenOrder == null && !state.loading && !state.communityLoading) {
            frozenOrder = ranked.map { it.id }
        }
    }
    val ordered = frozenOrder?.let { order ->
        val rank = order.withIndex().associate { it.value to it.index }
        ranked.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
    } ?: ranked
    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        Text(
            stringResource(R.string.onboarding_choose_model),
            color = BalloonText,
            fontSize = 26.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (state.communityChecked && state.communityStats.isNotEmpty()) {
                stringResource(R.string.onboarding_model_sub_known)
            } else {
                stringResource(R.string.onboarding_model_sub_local)
            },
            color = BalloonMuted,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        if (state.loading || state.communityLoading) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    color = BalloonText,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(
                        if (state.communityLoading) {
                            R.string.onboarding_checking
                        } else {
                            R.string.onboarding_finding_fit
                        },
                    ),
                    color = BalloonMuted,
                    fontSize = 13.5.sp,
                )
            }
        }
        state.error?.let {
            Spacer(Modifier.height(12.dp))
            ErrorBanner(it)
        }
        state.downloadError?.let {
            Spacer(Modifier.height(12.dp))
            ErrorBanner(it)
        }
        state.lastCompletedName?.let { readyName ->
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(BalloonGlass.copy(alpha = 0.92f))
                    .border(0.5.dp, BalloonHairline, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_circle_check),
                    contentDescription = null,
                    tint = BalloonText,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.onboarding_download_ready, readyName),
                    color = BalloonText,
                    fontSize = 13.5.sp,
                )
            }
        }
        if (!state.loading && state.error == null && state.tier.isEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.onboarding_no_recommendation),
                color = Color(0xFFF2C879),
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
            )
        }
        Spacer(Modifier.height(16.dp))
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .topScrollFade(listState),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(ordered, key = { _, entry -> entry.id }) { index, entry ->
                ModelCard(
                    entry = entry,
                    index = index,
                    downloaded = isDownloaded(entry),
                    download = downloads[entry.filename],
                    fits = fits(entry),
                    ramNeedMb = ramNeedMb(entry),
                    stat = statFor(entry),
                    communityChecked = state.communityChecked,
                    recommended = index == 0 && fits(entry) != false &&
                        !isDownloaded(entry),
                    deviceLabel = state.deviceLabel,
                    onDownload = onDownload,
                    onCancel = onCancel,
                    onUse = onUse,
                )
            }
            item { Spacer(Modifier.height(4.dp)) }
        }
        Spacer(Modifier.height(12.dp))
        // One way forward, labelled by what it means: with a
        // model on the phone it is Continue; without one it
        // says so. (Two buttons doing the same thing only
        // made the user guess which one was right.)
        BalloonCta(
            stringResource(
                if (state.downloadedFilenames.isEmpty()) {
                    R.string.onboarding_continue_without
                } else {
                    R.string.onboarding_continue
                },
            ),
            onContinue,
        )
        Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelCard(
    entry: MobileCatalogEntry,
    index: Int,
    downloaded: Boolean,
    download: DownloadController.DownloadState?,
    fits: Boolean?,
    ramNeedMb: Long,
    stat: com.vibelocal.app.core.DeviceSpeedStat?,
    communityChecked: Boolean,
    recommended: Boolean,
    deviceLabel: String,
    onDownload: (MobileCatalogEntry) -> Unit,
    onCancel: (String) -> Unit,
    onUse: (MobileCatalogEntry) -> Unit,
) {
    // Staggered entrance, one card after another (infrequent
    // first-run moment, so the stagger is earned).
    val reduced = rememberReducedMotion()
    var shown by remember(entry.id) { mutableStateOf(reduced) }
    LaunchedEffect(entry.id) {
        if (!shown) {
            delay(60L * index.coerceAtMost(8))
            shown = true
        }
    }
    val enter by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(420, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
        label = "modelCardEnter",
    )
    val active = download?.takeIf {
        it.status == DownloadController.Status.QUEUED ||
            it.status == DownloadController.Status.RUNNING ||
            it.status == DownloadController.Status.IMPORTING
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = enter
                translationY = (1f - enter) * 26f
            }
            .clip(RoundedCornerShape(22.dp))
            .background(BalloonGlass.copy(alpha = 0.92f))
            .border(0.5.dp, BalloonHairline, RoundedCornerShape(22.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(
                    when {
                        entry.mmprojId != null -> R.drawable.ic_keyline_eye
                        entry.supportsThinking -> R.drawable.ic_keyline_brain
                        else -> R.drawable.ic_keyline_package
                    },
                ),
                contentDescription = null,
                tint = BalloonText,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                entry.name,
                color = BalloonText,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.onboarding_download_size, formatSize(entry.sizeBytes)),
                color = BalloonMuted,
                fontSize = 12.5.sp,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(entry.descriptionRes),
            color = BalloonMuted,
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (downloaded) {
                BalloonChip(stringResource(R.string.onboarding_on_device))
            } else if (recommended) {
                BalloonChip(stringResource(R.string.onboarding_recommended))
            }
            entry.badges.forEach { badge -> BalloonChip(modelBadgeLabel(badge)) }
            if (entry.forceCpu) {
                BalloonChip(stringResource(R.string.onboarding_cpu_only))
            }
            Text(
                stringResource(R.string.onboarding_ram_needed, ramNeedMb / 1024.0),
                color = BalloonMuted,
                fontSize = 12.sp,
                modifier = Modifier.align(Alignment.CenterVertically),
            )
        }
        // Community truth only: a real row shows score + tok/s
        // + sample count; no row says so, never an estimate
        // dressed as a measurement.
        Spacer(Modifier.height(10.dp))
        when {
            stat != null -> {
                val parts = mutableListOf<String>()
                stat.deviceScore?.takeIf { !stat.estimated }?.let { score ->
                    parts += stringResource(
                        R.string.onboarding_bench_score,
                        score.formattedScore,
                    )
                }
                stat.decodeTokSMedian?.let { median ->
                    parts += stringResource(
                        R.string.hub_speed_line_other,
                        median,
                        deviceLabel,
                        stat.samples,
                    )
                }
                if (parts.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(R.drawable.ic_keyline_trophy),
                            contentDescription = null,
                            tint = Color(0xFFF2C879),
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            if (stat.estimated) {
                                stringResource(
                                    R.string.hub_speed_estimate,
                                    parts.joinToString(" · "),
                                )
                            } else {
                                parts.joinToString(" · ")
                            },
                            color = BalloonText,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
            communityChecked -> Text(
                stringResource(R.string.onboarding_no_community_yet),
                color = BalloonMuted,
                fontSize = 12.5.sp,
            )
        }
        if (fits == false) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.onboarding_no_fit_title),
                color = Color(0xFFF2C879),
                fontSize = 13.5.sp,
            )
        }
        Spacer(Modifier.height(12.dp))
        when {
            downloaded -> BalloonCta(
                stringResource(R.string.onboarding_use_model, entry.name),
                onClick = { onUse(entry) },
                heightDp = 48,
            )
            active != null -> {
                val progress = active.progress
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (active.status == DownloadController.Status.IMPORTING || progress == null) {
                        LinearProgressIndicator(
                            color = BalloonText,
                            trackColor = BalloonMuted.copy(alpha = 0.30f),
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = BalloonText,
                            trackColor = BalloonMuted.copy(alpha = 0.30f),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    progress?.let {
                        Text(
                            stringResource(R.string.download_progress_pct, (it * 100).toInt()),
                            color = BalloonMuted,
                            fontSize = 13.sp,
                        )
                    }
                    TextButton(onClick = { onCancel(entry.filename) }) {
                        Text(stringResource(R.string.common_cancel), color = BalloonMuted)
                    }
                }
            }
            fits == false -> BalloonCta(
                stringResource(R.string.onboarding_download_anyway),
                onClick = { onDownload(entry) },
                heightDp = 48,
            )
            else -> BalloonCta(
                stringResource(R.string.common_download),
                onClick = { onDownload(entry) },
                heightDp = 48,
            )
        }
    }
}

@Composable
private fun BalloonChip(label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (LocalBalloonPalette.current.dark) {
                    Color.White.copy(alpha = 0.10f)
                } else {
                    Color(0xFF141A22).copy(alpha = 0.07f)
                },
            )
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(label, color = BalloonText, fontSize = 11.5.sp)
    }
}

@Composable
private fun TuneStep(
    state: OnboardingUiState,
    downloads: Map<String, DownloadController.DownloadState>,
    selectedFilename: String?,
    modelPath: (MobileCatalogEntry) -> String?,
    onCancelDownload: (String) -> Unit,
    onRetryDownload: (MobileCatalogEntry) -> Unit,
    onContinue: () -> Unit,
) {
    val benchVm: VibeBenchViewModel = viewModel(factory = VibeBenchViewModel.Factory)
    val bench by benchVm.state.collectAsStateWithLifecycle()
    val entry = MOBILE_CATALOG_ANDROID.firstOrNull { it.filename == selectedFilename }
        ?: MOBILE_CATALOG_ANDROID.firstOrNull { state.downloadedPaths.containsKey(it.filename) }
    val path = entry?.let(modelPath)
    val downloading = entry?.let { downloads[it.filename] }?.takeIf {
        it.status == DownloadController.Status.QUEUED ||
            it.status == DownloadController.Status.RUNNING ||
            it.status == DownloadController.Status.IMPORTING
    }
    val message = tuneMessage(
        hasModel = path != null,
        communityChecked = state.communityChecked,
        hasCommunityRows = state.communityStats.isNotEmpty(),
    )
    LaunchedEffect(path) {
        if (path != null) {
            benchVm.refreshModels()
            benchVm.select(path)
        }
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Icon(
            painter = painterResource(R.drawable.ic_keyline_gauge),
            contentDescription = null,
            tint = BalloonText,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(18.dp))
        Text(
            stringResource(R.string.onboarding_tune_title),
            color = BalloonText,
            fontSize = 26.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(
                when (message) {
                    TuneMessage.KNOWN_PHONE -> R.string.onboarding_tune_known
                    TuneMessage.NEW_PHONE -> R.string.onboarding_tune_new
                    TuneMessage.UNCHECKED -> R.string.onboarding_tune_unchecked
                    TuneMessage.NO_MODEL -> R.string.onboarding_tune_no_model
                },
            ),
            color = BalloonMuted,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        if (downloading != null && path == null) {
            Spacer(Modifier.height(24.dp))
            val progress = downloading.progress
            if (progress == null) {
                LinearProgressIndicator(
                    color = BalloonText,
                    trackColor = BalloonMuted.copy(alpha = 0.30f),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(
                    progress = { progress },
                    color = BalloonText,
                    trackColor = BalloonMuted.copy(alpha = 0.30f),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                entry?.name ?: "",
                color = BalloonMuted,
                fontSize = 13.5.sp,
            )
            entry?.let { downloadingEntry ->
                TextButton(onClick = { onCancelDownload(downloadingEntry.filename) }) {
                    Text(stringResource(R.string.common_cancel), color = BalloonMuted)
                }
            }
        }
        // The chosen model is neither here nor downloading:
        // its download failed or was cancelled on the model
        // step. Say so and offer the retry here instead of a
        // dead Continue.
        if (entry != null && path == null && downloading == null &&
            selectedFilename == entry.filename
        ) {
            Spacer(Modifier.height(18.dp))
            state.downloadError?.let { ErrorBanner(it) }
            Spacer(Modifier.height(12.dp))
            BalloonCta(
                stringResource(R.string.common_download),
                onClick = { onRetryDownload(entry) },
                heightDp = 48,
            )
        }
        if (bench.running) {
            Spacer(Modifier.height(24.dp))
            CircularProgressIndicator(color = BalloonText, strokeWidth = 2.5.dp)
            bench.autotuneStage?.let { stage ->
                Spacer(Modifier.height(12.dp))
                Text(stage, color = BalloonMuted, fontSize = 13.5.sp)
            }
        }
        bench.autotuneNote?.let { note ->
            Spacer(Modifier.height(14.dp))
            Text(note, color = BalloonMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        bench.error?.let {
            Spacer(Modifier.height(14.dp))
            ErrorBanner(it)
        }
        val fastest = bench.autotuneFastest
        fastest?.result?.let { result ->
            Spacer(Modifier.height(22.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(BalloonGlass.copy(alpha = 0.92f))
                    .border(0.5.dp, BalloonHairline, RoundedCornerShape(22.dp))
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.vb_autotune_fastest),
                    color = BalloonMuted,
                    fontSize = 12.5.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "%.1f tok/s".format(java.util.Locale.US, result.decodeTps),
                    color = BalloonText,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    stringResource(
                        R.string.vb_autotune_setup_line,
                        (fastest.requestedFraction * 100).toInt(),
                        fastest.threads,
                        result.prefillTps,
                        result.decodeTps,
                    ),
                    color = BalloonMuted,
                    fontSize = 12.5.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        when {
            bench.autotuneApplied != null -> {
                Text(
                    stringResource(R.string.onboarding_tune_applied),
                    color = BalloonText,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(12.dp))
                BalloonCta(stringResource(R.string.onboarding_continue), onContinue)
            }
            bench.autotuneFastest != null && !bench.running -> {
                BalloonCta(stringResource(R.string.onboarding_tune_apply_fastest), onClick = {
                    benchVm.applyAutotuneDefaults(coolest = false)
                })
                Spacer(Modifier.height(6.dp))
                BalloonGhost(stringResource(R.string.onboarding_continue), onContinue)
            }
            path != null && !bench.running -> {
                BalloonCta(stringResource(R.string.onboarding_tune_run), onClick = {
                    benchVm.select(path)
                    benchVm.runAutotuneTool()
                })
                Spacer(Modifier.height(6.dp))
                BalloonGhost(stringResource(R.string.onboarding_tune_later), onContinue)
            }
            bench.running -> {
                BalloonGhost(stringResource(R.string.onboarding_tune_later), onContinue)
            }
            else -> BalloonCta(stringResource(R.string.onboarding_continue), onContinue)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SurveyStep(
    onDone: (name: String, picks: List<String>, style: String?) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    // Picks/style survive rotation and process death too,
    // stored as one comma-joined saveable string.
    var picksCsv by rememberSaveable { mutableStateOf("") }
    val picks = picksCsv.split(',').filter { it.isNotEmpty() }
    var style by rememberSaveable { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val useOptions = SurveyUseOptions
    val styleOptions = SurveyStyleOptions
    Column(
        Modifier
            .fillMaxSize()
            .imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        Spacer(Modifier.height(28.dp))
        Text(
            stringResource(R.string.onboarding_survey_title),
            color = BalloonText,
            fontSize = 27.sp,
            lineHeight = 33.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(22.dp))
        Text(
            stringResource(R.string.onboarding_survey_use),
            color = BalloonText,
            fontSize = 15.5.sp,
        )
        Spacer(Modifier.height(12.dp))
        ChipWrap(useOptions, selected = picks.toSet()) { option ->
            val next = if (option in picks) picks - option else picks + option
            picksCsv = next.joinToString(",")
        }
        Spacer(Modifier.height(26.dp))
        Text(
            stringResource(R.string.onboarding_survey_style),
            color = BalloonText,
            fontSize = 15.5.sp,
        )
        Spacer(Modifier.height(12.dp))
        ChipWrap(styleOptions, selected = setOfNotNull(style)) { option ->
            style = if (style == option) null else option
        }
        Spacer(Modifier.height(26.dp))
        Text(
            stringResource(R.string.onboarding_survey_name),
            color = BalloonText,
            fontSize = 15.5.sp,
        )
        Spacer(Modifier.height(12.dp))
        androidx.compose.foundation.text.BasicTextField(
            value = name,
            onValueChange = { name = it.take(40) },
            singleLine = true,
            textStyle = androidx.compose.ui.text.TextStyle(
                color = BalloonText,
                fontSize = 16.sp,
            ),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(BalloonText),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
            decorationBox = { inner ->
                Box {
                    if (name.isEmpty()) {
                        Text(
                            stringResource(R.string.onboarding_survey_name_hint),
                            color = BalloonMuted,
                            fontSize = 16.sp,
                        )
                    }
                    inner()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(BalloonGlass.copy(alpha = 0.92f))
                .border(0.5.dp, BalloonHairline, RoundedCornerShape(50))
                .padding(horizontal = 20.dp, vertical = 16.dp),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.onboarding_survey_local),
            color = BalloonMuted,
            fontSize = 12.5.sp,
            textAlign = TextAlign.Center,
        )
            Spacer(Modifier.height(20.dp))
        }
        BalloonCta(stringResource(R.string.onboarding_continue), onClick = {
            keyboard?.hide()
            onDone(name, picks, style)
        })
        Spacer(Modifier.height(16.dp))
    }
}

/** Localised survey chip label; the stored value stays as-is. */
@Composable
private fun surveyOptionLabel(option: String): String = when (option) {
    "chat" -> stringResource(R.string.onboarding_survey_use_chat)
    "coding" -> stringResource(R.string.onboarding_survey_use_coding)
    "writing" -> stringResource(R.string.onboarding_survey_use_writing)
    "learning" -> stringResource(R.string.onboarding_survey_use_learning)
    "photos" -> stringResource(R.string.onboarding_survey_use_photos)
    "voice" -> stringResource(R.string.onboarding_survey_use_voice)
    "short answers" -> stringResource(R.string.onboarding_survey_style_short)
    "detailed answers" -> stringResource(R.string.onboarding_survey_style_detailed)
    "step by step" -> stringResource(R.string.onboarding_survey_style_step)
    else -> option
}

private val SurveyUseOptions =
    listOf("chat", "coding", "writing", "learning", "photos", "voice")
private val SurveyStyleOptions =
    listOf("short answers", "detailed answers", "step by step")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipWrap(
    options: List<String>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
) {
    // Real wrapping layout: chip widths come from the
    // localised labels themselves, so long German/Persian
    // labels wrap instead of overflowing a row sized from
    // the English stored values.
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            val isSelected = option in selected
            val palette = LocalBalloonPalette.current
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (isSelected) palette.ctaBackground
                        else BalloonGlass.copy(alpha = 0.92f),
                    )
                    .border(
                        if (isSelected) 1.2.dp else 0.5.dp,
                        if (isSelected) palette.ctaBackground else BalloonHairline,
                        RoundedCornerShape(50),
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.Checkbox,
                    ) { onToggle(option) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    surveyOptionLabel(option),
                    color = if (isSelected) palette.ctaText else BalloonText,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

/**
 * The exit: the glass orb stretches sideways into the chat
 * capsule (ask + send disc), then hands over to chat. The
 * morph is the user's own idea from the reference bubble.
 */
@Composable
private fun MorphStep(onEnterChat: () -> Unit) {
    val reduced = rememberReducedMotion()
    val morph = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reduced) {
            delay(350)
            morph.animateTo(1f, animationSpec = spring(dampingRatio = 0.82f, stiffness = 90f))
        }
    }
    // Only the capsule below reads the morph value in
    // composition; title/CTA read it in layer/threshold
    // form so the spring recomposes one small subtree.
    val ctaEnabled by remember { derivedStateOf { morph.value > 0.6f } }
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Text(
            stringResource(R.string.onboarding_morph_title),
            color = BalloonText,
            fontSize = 28.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.graphicsLayer {
                alpha = morph.value.coerceIn(0f, 1f)
            },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.onboarding_morph_sub),
            color = BalloonMuted,
            fontSize = 14.5.sp,
            modifier = Modifier.graphicsLayer {
                alpha = morph.value.coerceIn(0f, 1f)
            },
        )
        Spacer(Modifier.height(40.dp))
        MorphCapsule(morph = morph.asState(), onEnterChat = onEnterChat)
        Spacer(Modifier.weight(1f))
        BalloonCta(
            stringResource(R.string.onboarding_lets_go),
            onClick = onEnterChat,
            enabled = ctaEnabled,
        )
        Spacer(Modifier.height(16.dp))
    }
}

private val MorphCapsuleBrushDark = androidx.compose.ui.graphics.Brush.radialGradient(
    colors = listOf(
        Color(0xFF2C4258),
        Color(0xFF121C27),
    ),
)
private val MorphCapsuleBrushLight = androidx.compose.ui.graphics.Brush.radialGradient(
    colors = listOf(
        Color(0xFFFFFFFF),
        Color(0xFFE9D9FF),
    ),
)

/** Orb (72dp circle) -> capsule (full width, 64dp tall). */
@Composable
private fun MorphCapsule(morph: State<Float>, onEnterChat: () -> Unit) {
    val p = morph.value.coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ((1f - p) * 120f).dp)
            .height((72f - 8f * p).dp)
            .clip(RoundedCornerShape(50))
            .background(
                if (LocalBalloonPalette.current.dark) {
                    MorphCapsuleBrushDark
                } else {
                    MorphCapsuleBrushLight
                },
            )
            .border(0.5.dp, BalloonHairline, RoundedCornerShape(50))
            .clearAndSetSemantics { }
            .clickable(enabled = p > 0.6f, onClick = onEnterChat)
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().alpha(p),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_keyline_plus),
                contentDescription = null,
                tint = BalloonMuted,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(14.dp))
            Text(
                stringResource(R.string.onboarding_ask_hint),
                color = BalloonMuted,
                fontSize = 16.sp,
                modifier = Modifier.weight(1f),
            )
            Icon(
                painter = painterResource(R.drawable.ic_keyline_mic),
                contentDescription = null,
                tint = BalloonMuted,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(14.dp))
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(LocalBalloonPalette.current.ctaBackground),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_keyline_arrow_up),
                    contentDescription = null,
                    tint = LocalBalloonPalette.current.ctaText,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

@Composable
private fun formatSize(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) {
        stringResource(R.string.units_gb, gb)
    } else {
        stringResource(R.string.units_mb, (bytes / (1024 * 1024)).toInt())
    }
}
