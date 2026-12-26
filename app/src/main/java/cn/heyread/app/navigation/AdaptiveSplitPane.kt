package cn.heyread.app.navigation

import cn.heyread.app.ui.theme.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.padding
import cn.heyread.app.ui.components.ScrollChromeState
import cn.heyread.app.ui.components.rememberChromeBarMotion
import cn.heyread.app.ui.motion.CoverCoordinateTransform
import cn.heyread.app.ui.motion.LocalCoverCoordinateTransforms
import cn.heyread.app.ui.motion.MotionFrameRateHint
import cn.heyread.app.ui.motion.MotionTokens
import cn.heyread.app.ui.motion.pageInputGate

// Only root lists need trailing space. The detail pane owns its own safe area.
internal data class PaneEdges(val top: Dp = 0.dp, val bottom: Dp = 0.dp)
internal val LocalPaneEdges = compositionLocalOf { PaneEdges() }
internal val LocalTabletWindow = compositionLocalOf { false }
internal val LocalFloatingBarInset = compositionLocalOf { 0.dp }

@Composable
internal fun AdaptiveSplitPane(
    modifier: Modifier = Modifier,
    savedLeftFraction: Float,
    paneOpen: Boolean,
    bottomBarVisible: Boolean,
    motionEnabled: Boolean = true,
    onFractionChanged: (Float) -> Unit,
    onResizeStarted: () -> Unit = {},
    onResizeFinished: () -> Unit = {},
    onWindowWidthChanged: () -> Unit = {},
    mainContent: @Composable (Modifier, Boolean) -> Unit,
    detailContent:
        @Composable
        (modifier: Modifier, paneVisible: Boolean, isDualPane: Boolean) -> Unit,
    scrollChrome: ScrollChromeState? = null,
    floatingBottomBar: Boolean = false,
    systemEdges: PaneEdges = PaneEdges(),
    navigationRail: (@Composable () -> Unit)? = null,
    bottomBar: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val isDualPane = maxWidth.value >= SPLIT_PANE_BREAKPOINT_DP
        val useRail = isDualPane && bottomBarVisible && navigationRail != null
        val railWidth = if (useRail) 80.dp else 0.dp
        val availableWidth = (maxWidth - railWidth).value
        val viewportWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
        var previousAvailableWidth by remember { mutableFloatStateOf(availableWidth) }
        SideEffect {
            if (previousAvailableWidth != availableWidth) {
                previousAvailableWidth = availableWidth
                onWindowWidthChanged()
            }
        }
        val dividerWidth = SPLIT_PANE_DIVIDER_DP.coerceAtMost(availableWidth)
        var fraction by remember {
            mutableFloatStateOf(
                if (isDualPane) clampSplitFraction(availableWidth, dividerWidth, savedLeftFraction)
                else savedLeftFraction.takeIf(Float::isFinite) ?: SPLIT_PANE_DEFAULT_LEFT_FRACTION
            )
        }
        LaunchedEffect(availableWidth, dividerWidth, isDualPane) {
            if (isDualPane) fraction = clampSplitFraction(availableWidth, dividerWidth, fraction)
        }
        val widths = splitPaneWidths(availableWidth, dividerWidth, fraction)
        val rootVisible = isDualPane || !paneOpen
        val detailVisible = isDualPane || paneOpen
        val barMotion = key(scrollChrome) {
            rememberChromeBarMotion(
                hidden = scrollChrome?.hideBottom == true,
                motionEnabled = scrollChrome?.motionEnabled == true,
            )
        }
        // Keep the home layout stable even when the phone detail temporarily covers it.
        val hasBar = !useRail && bottomBarVisible && barMotion.occupiesSpace
        val barHeight = if (floatingBottomBar) {
            80.dp + 16.dp * (LocalDensity.current.fontScale - 1f).coerceAtLeast(0f)
        } else 80.dp
        val floatingInset = if (floatingBottomBar && hasBar && barMotion.acceptsInput) barHeight else 0.dp
        val reservesBar = !floatingBottomBar && hasBar && barMotion.acceptsInput
        val mainEdges = if (reservesBar) systemEdges.copy(bottom = 0.dp) else systemEdges
        val animatePhonePane = motionEnabled && !isDualPane
        val phoneTransition =
            if (animatePhonePane) remember { Animatable(if (paneOpen) 1f else 0f) } else null
        var previousPaneOpen by remember { mutableStateOf(paneOpen) }
        var paneAnimationActive by remember { mutableStateOf(false) }
        SideEffect { previousPaneOpen = paneOpen }
        LaunchedEffect(phoneTransition, paneOpen) {
            val progress = phoneTransition ?: return@LaunchedEffect
            paneAnimationActive = progress.value != if (paneOpen) 1f else 0f
            try {
                progress.animateTo(
                    if (paneOpen) 1f else 0f,
                    tween(MotionTokens.PAGE, easing = MotionTokens.EMPHASIZED),
                )
            } finally {
                paneAnimationActive = false
            }
        }
        MotionFrameRateHint(phoneTransition?.isRunning == true)
        val transitionStarted = animatePhonePane && paneOpen != previousPaneOpen
        val transitioning =
            animatePhonePane &&
                (paneAnimationActive || phoneTransition?.isRunning == true || transitionStarted)
        val showBottomBar = hasBar && (rootVisible || transitioning)
        val homeLayer = if (animatePhonePane) {
            Modifier.graphicsLayer {
                translationX = -size.width * (phoneTransition?.value ?: 0f) * 0.25f
            }
        } else Modifier
        val parentTransforms = LocalCoverCoordinateTransforms.current
        val rootTransforms =
            if (animatePhonePane) {
                remember(parentTransforms, phoneTransition, viewportWidthPx) {
                    derivedStateOf {
                        parentTransforms.value +
                            CoverCoordinateTransform(
                                translationX =
                                    -(phoneTransition?.value ?: 0f) * viewportWidthPx * 0.25f
                            )
                    }
                }
            } else parentTransforms
        val detailTransforms =
            if (animatePhonePane) {
                remember(parentTransforms, phoneTransition, viewportWidthPx) {
                    derivedStateOf {
                        parentTransforms.value +
                            CoverCoordinateTransform(
                                translationX =
                                    (1f - (phoneTransition?.value ?: 0f)) * viewportWidthPx * 0.25f
                            )
                    }
                }
            } else parentTransforms
        val glass = rememberGlassSource(showBottomBar && floatingBottomBar)
        SideEffect { onFractionChanged(fraction) }
        Layout(
            content = {
                CompositionLocalProvider(
                    LocalCoverCoordinateTransforms provides rootTransforms,
                    LocalFloatingBarInset provides floatingInset,
                    LocalTabletWindow provides isDualPane,
                    LocalPaneEdges provides mainEdges,
                ) {
                    Box(
                        Modifier.fillMaxSize().then(homeLayer).glassSource(glass)
                    ) {
                        mainContent(Modifier.fillMaxSize(), rootVisible)
                    }
                }
                CompositionLocalProvider(
                    LocalCoverCoordinateTransforms provides detailTransforms,
                    LocalTabletWindow provides isDualPane,
                    LocalPaneEdges provides systemEdges,
                ) {
                    Box(
                        Modifier.fillMaxSize()
                            .then(
                                if (animatePhonePane)
                                    Modifier.graphicsLayer {
                                        translationX =
                                            size.width *
                                                (1f - (phoneTransition?.value ?: 0f)) *
                                                0.25f
                                    }
                                else Modifier
                            )
                    ) {
                        detailContent(Modifier.fillMaxSize(), detailVisible, isDualPane)
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    if (isDualPane) {
                        SplitPaneDivider(
                            availableWidth = availableWidth,
                            dividerWidth = dividerWidth,
                            fraction = fraction,
                            onFractionChange = { fraction = it },
                            onResizeStarted = onResizeStarted,
                            onResizeFinished = onResizeFinished,
                        )
                    }
                }
                Box(
                    Modifier.fillMaxSize()
                        .then(homeLayer)
                        .graphicsLayer { translationY = size.height * barMotion.fraction }
                        .pageInputGate(showBottomBar && rootVisible && !transitioning && barMotion.acceptsInput),
                ) {
                    if (showBottomBar) {
                        Box(Modifier.fillMaxSize().padding(bottom = systemEdges.bottom)) {
                            CompositionLocalProvider(LocalBarGlass provides glass) {
                                bottomBar(Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            },
            modifier = Modifier.absolutePadding(left = railWidth).fillMaxSize().clipToBounds().testTag("adaptive-pane-layout"),
        ) { measurables, constraints ->
            val widthPx = constraints.maxWidth
            val heightPx = constraints.maxHeight
            val gapPx = (if (isDualPane) widths.divider else 0f).dp.roundToPx()
            val leftPx = if (isDualPane) widths.left.dp.roundToPx() else widthPx
            val rightPx = if (isDualPane) (widthPx - leftPx - gapPx).coerceAtLeast(0) else widthPx
            val barHeightPx = if (hasBar) barHeight.roundToPx() + systemEdges.bottom.roundToPx() else 0
            val reservedBarHeight = if (reservesBar) barHeightPx else 0
            val rootHeight = (heightPx - reservedBarHeight).coerceAtLeast(0)
            val root = measurables[0].measure(Constraints.fixed(leftPx, rootHeight))
            val detail = measurables[1].measure(Constraints.fixed(rightPx, heightPx))
            val divider =
                measurables[2].measure(
                    Constraints.fixed(
                        if (isDualPane) 48.dp.roundToPx() else 0,
                        if (isDualPane) heightPx else 0,
                    )
                )
            val barWidth = if (isDualPane) leftPx else widthPx
            val bar = measurables[3].measure(Constraints.fixed(barWidth, barHeightPx))
            layout(widthPx, heightPx) {
                if (isDualPane || rootVisible || transitioning) root.place(0, 0, zIndex = 0f)
                if (isDualPane || detailVisible || transitioning)
                    detail.place(
                        if (isDualPane) leftPx + gapPx else 0,
                        0,
                        zIndex = if (isDualPane) 0f else 1f,
                    )
                if (isDualPane)
                    divider.place(leftPx + gapPx / 2 - divider.width / 2, 0, zIndex = 2f)
                if (showBottomBar) bar.place(0, heightPx - barHeightPx, zIndex = 0.5f)
            }
        }
        if (useRail) {
            Box(
                Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft)
                    .width(railWidth).fillMaxHeight()
                    .padding(top = systemEdges.top, bottom = systemEdges.bottom),
            ) { navigationRail?.invoke() }
        }
    }
}

@Composable
internal fun SplitPaneDivider(
    availableWidth: Float,
    dividerWidth: Float,
    fraction: Float,
    onFractionChange: (Float) -> Unit,
    onResizeStarted: () -> Unit,
    onResizeFinished: () -> Unit,
) {
    val currentFraction by rememberUpdatedState(fraction)
    Box(Modifier.fillMaxSize().testTag("split-pane-divider-slot")) {
        Box(
            Modifier.align(Alignment.Center)
                .width(2.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
        Box(
            Modifier.align(Alignment.Center)
                .requiredSize(48.dp, 72.dp)
                .pointerInput(availableWidth, dividerWidth) {
                    detectDragGestures(
                        onDragStart = { onResizeStarted() },
                        onDragEnd = { onResizeFinished() },
                        onDragCancel = { onResizeFinished() },
                    ) { change, dragAmount ->
                        change.consume()
                        onFractionChange(
                            adjustSplitFractionForDrag(
                                availableWidth,
                                dividerWidth,
                                currentFraction,
                                dragAmount.x / density,
                            )
                        )
                    }
                }
                .semantics {
                    contentDescription = "调整左右栏宽度"
                    val paneWidth = (availableWidth - dividerWidth).coerceAtLeast(1f)
                    val minimum =
                        (availableWidth * SPLIT_PANE_MIN_FRACTION / paneWidth).coerceAtMost(0.5f)
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, minimum..(1f - minimum))
                    setProgress { requested ->
                        onResizeStarted()
                        onFractionChange(
                            clampSplitFraction(availableWidth, dividerWidth, requested)
                        )
                        onResizeFinished()
                        true
                    }
                    customActions =
                        listOf(
                            CustomAccessibilityAction("恢复默认左右比例") {
                                onResizeStarted()
                                onFractionChange(
                                    clampSplitFraction(
                                        availableWidth,
                                        dividerWidth,
                                        SPLIT_PANE_DEFAULT_LEFT_FRACTION,
                                    )
                                )
                                onResizeFinished()
                                true
                            }
                        )
                }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    val step = 0.025f
                    val next =
                        when (event.key) {
                            Key.DirectionLeft -> fraction - step
                            Key.DirectionRight -> fraction + step
                            Key.Home -> SPLIT_PANE_DEFAULT_LEFT_FRACTION
                            else -> return@onKeyEvent false
                        }
                    onResizeStarted()
                    onFractionChange(clampSplitFraction(availableWidth, dividerWidth, next))
                    onResizeFinished()
                    true
                }
                .focusable()
                .testTag("split-pane-divider")
        )
        Box(
            Modifier.align(Alignment.Center)
                .width(5.dp)
                .heightIn(min = 20.dp, max = 32.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.outline)
        )
    }
}
