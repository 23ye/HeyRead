package cn.heyread.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import cn.heyread.app.navigation.PaneEdges
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import cn.heyread.app.ui.motion.MotionFrameRateHint
import cn.heyread.app.ui.motion.pageInputGate
import kotlin.math.abs

internal val LocalScrollEdges = androidx.compose.runtime.compositionLocalOf { PaneEdges() }

// Draw through the system bars without giving them an opaque strip or a touch target.
@Composable
internal fun Modifier.systemBarFade(edges: PaneEdges, chrome: ScrollChromeState?): Modifier {
  if (edges == PaneEdges()) return this
  val surface = MaterialTheme.colorScheme.background
  return drawWithCache {
    val clear = surface.copy(alpha = 0f)
    val top = if (edges.top > 0.dp) Brush.verticalGradient(
      0f to surface.copy(alpha = 0.95f), 0.60f to surface.copy(alpha = 0.78f), 1f to clear,
      endY = edges.top.toPx() + 12.dp.toPx(),
    ) else null
    val bottom = if (edges.bottom > 0.dp) Brush.verticalGradient(
      0f to clear, 1f to surface.copy(alpha = 0.82f),
      startY = size.height - edges.bottom.toPx() - 12.dp.toPx(), endY = size.height,
    ) else null
    onDrawWithContent {
      drawContent()
      if (top != null && chrome?.hideTop == true) drawRect(top)
      if (bottom != null) drawRect(bottom)
    }
  }
}

internal val LocalScrollChrome = staticCompositionLocalOf<ScrollChromeState?> { null }
internal val LocalScrollChromeInputSuspended = staticCompositionLocalOf { false }

internal class ScrollChromeState(
  val enabled: Boolean,
  private val scope: String,
  val motionEnabled: Boolean,
) {
  private var hidden by mutableStateOf(false)
  private var distance = 0f

  val managesTop: Boolean get() = enabled && scope != "bottom"
  val hideTop: Boolean get() = hidden && managesTop
  val hideBottom: Boolean get() = hidden && scope != "top"

  fun show() {
    hidden = false
    distance = 0f
  }

  fun onUserScroll(dyDp: Float) {
    if (!enabled || dyDp == 0f) return
    if ((distance > 0f && dyDp < 0f) || (distance < 0f && dyDp > 0f)) distance = 0f
    distance += dyDp
    if ((!hidden && distance <= -32f) || (hidden && distance >= 12f)) {
      hidden = !hidden
      distance = 0f
    }
  }
}

@Composable
internal fun rememberScrollChromeState(
  enabled: Boolean,
  scope: String,
  motionEnabled: Boolean,
  sessionKey: Any? = Unit,
): ScrollChromeState =
  remember(enabled, scope, motionEnabled, sessionKey) {
    ScrollChromeState(enabled, scope, motionEnabled)
  }

@Composable
internal fun rememberScrollChromeConnection(
  chrome: ScrollChromeState?,
  listState: LazyListState,
  active: Boolean,
  refreshing: Boolean,
): NestedScrollConnection =
  rememberScrollChromeConnection(chrome, listState, active, refreshing) { listState.canScrollBackward }

@Composable
internal fun rememberScrollChromeConnection(
  chrome: ScrollChromeState?,
  scrollState: ScrollState,
  active: Boolean,
  refreshing: Boolean,
): NestedScrollConnection =
  rememberScrollChromeConnection(chrome, scrollState, active, refreshing) { scrollState.canScrollBackward }

@Composable
private fun rememberScrollChromeConnection(
  chrome: ScrollChromeState?,
  stateKey: Any,
  active: Boolean,
  refreshing: Boolean,
  canScrollBackward: () -> Boolean,
): NestedScrollConnection {
  val density = LocalDensity.current.density
  val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
  val suspended =
    LocalScrollChromeInputSuspended.current || !lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
  val canTrack by rememberUpdatedState(
    active && !refreshing && !suspended && chrome?.enabled == true
  )
  LaunchedEffect(chrome, stateKey, active, refreshing, suspended) {
    if (!active || chrome?.enabled != true) return@LaunchedEffect
    chrome.show()
    if (!refreshing && !suspended) {
      snapshotFlow { !canScrollBackward() }
        .collect { atTop -> if (atTop) chrome.show() }
    }
  }
  return remember(chrome, stateKey, density) {
    object : NestedScrollConnection {
      private var sawUserScroll = false
      private var userFling = false

      override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
      ): Offset {
        if (!canTrack || !canScrollBackward()) return Offset.Zero
        if (source == NestedScrollSource.UserInput && consumed.y != 0f) sawUserScroll = true
        if (source == NestedScrollSource.UserInput || userFling) {
          chrome?.onUserScroll(consumed.y / density)
        }
        return Offset.Zero
      }

      override suspend fun onPreFling(available: Velocity): Velocity {
        userFling = canTrack && sawUserScroll && available.y != 0f
        sawUserScroll = false
        return Velocity.Zero
      }

      override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        userFling = false
        return Velocity.Zero
      }
    }
  }
}

@Composable
internal fun rememberChromeBarMotion(hidden: Boolean, motionEnabled: Boolean): ChromeBarMotion {
  if (!motionEnabled) return remember(hidden) { ChromeBarMotion(hidden, null) }
  val progress = remember { Animatable(if (hidden) 1f else 0f) }
  LaunchedEffect(progress, hidden) {
    val target = if (hidden) 1f else 0f
    if (progress.value == target) return@LaunchedEffect
    progress.animateTo(
      target,
      tween(if (hidden) 220 else 180, easing = FastOutSlowInEasing),
    )
  }
  MotionFrameRateHint(progress.isRunning)
  return remember(hidden, progress) { ChromeBarMotion(hidden, progress) }
}

internal class ChromeBarMotion(
  private val hidden: Boolean,
  private val progress: Animatable<Float, *>?,
) {
  val fraction: Float get() = progress?.value ?: if (hidden) 1f else 0f
  val occupiesSpace by derivedStateOf { fraction < 1f }
  val acceptsInput by derivedStateOf { !hidden && fraction == 0f }
}

@Composable
internal fun ScrollChromeTopBar(
  chrome: ScrollChromeState?,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  if (chrome?.managesTop != true) {
    content()
    return
  }
  val bar = key(chrome) { rememberChromeBarMotion(chrome.hideTop, chrome.motionEnabled) }
  if (bar.occupiesSpace) {
    Box(
      modifier.fillMaxWidth()
        .graphicsLayer { translationY = -size.height * bar.fraction }
        .pageInputGate(bar.acceptsInput)
        // Own the overlay's hit region even between its buttons.
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
        .testTag("scroll-chrome-top"),
    ) { content() }
  }
}

@Composable
internal fun ScrollChromePage(
  chrome: ScrollChromeState?,
  modifier: Modifier = Modifier,
  initialTopHeight: Dp = 64.dp,
  topBar: @Composable () -> Unit,
  content: @Composable ColumnScope.(topOverlayHeight: Dp) -> Unit,
) {
  val edges = LocalScrollEdges.current
  val page = modifier.systemBarFade(edges, chrome)
  if (chrome?.managesTop == true) {
    val density = LocalDensity.current
    var topHeight by remember(initialTopHeight, density, edges.top) { mutableStateOf(initialTopHeight + edges.top) }
    // Keep the list at the same coordinates throughout the animation. Only its leading content
    // reserves the bar height, so rows can scroll into the space once the bar slides away.
    Box(page.clipToBounds()) {
      Column(Modifier.fillMaxSize()) { content(topHeight) }
      ScrollChromeTopBar(
        chrome = chrome,
        modifier = Modifier.onSizeChanged { topHeight = with(density) { it.height.toDp() } },
        content = {
          Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(top = edges.top)) {
            topBar()
          }
        },
      )
    }
  } else {
    Column(page.padding(top = edges.top)) {
      topBar()
      content(0.dp)
    }
  }
}
