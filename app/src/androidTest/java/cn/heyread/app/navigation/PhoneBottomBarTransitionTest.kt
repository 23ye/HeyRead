package cn.heyread.app.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PhoneBottomBarTransitionTest {
  @get:Rule val compose = createComposeRule()

  @Test fun floatingBarAndGestureAreaMoveWithTheirPages() = checkTransition(true)
  @Test fun traditionalBarAndGestureAreaMoveWithTheirPages() = checkTransition(false)

  private fun checkTransition(floating: Boolean) {
    val open = mutableStateOf(false)
    compose.setContent {
      MaterialTheme(colorScheme = lightColorScheme(background = Color.White)) {
        Box(Modifier.size(340.dp, 480.dp)) {
          AdaptiveSplitPane(
            savedLeftFraction = SPLIT_PANE_DEFAULT_LEFT_FRACTION,
            paneOpen = open.value,
            bottomBarVisible = true,
            floatingBottomBar = floating,
            systemEdges = PaneEdges(bottom = 24.dp),
            onFractionChanged = {},
            mainContent = { modifier, _ ->
              Box(modifier.background(Color.Red).testTag("home-layer"))
            },
            detailContent = { _, _, _ ->
              AnimatedVisibility(visible = true) {
                SharedMotionPage(
                  visibilityScope = this,
                  entryId = "article",
                  originId = "home",
                  isDetail = true,
                  fixedActions = true,
                  motionEnabled = false,
                ) { Box(Modifier.fillMaxSize().background(Color.Blue)) }
              }
            },
            bottomBar = { Box(it.background(Color.Green).testTag("home-bar")) },
          )
        }
      }
    }
    compose.waitForIdle()
    compose.mainClock.autoAdvance = false
    val bar = compose.onNodeWithTag("home-bar", useUnmergedTree = true)
    val home = compose.onNodeWithTag("home-layer", useUnmergedTree = true)
    val start = home.getUnclippedBoundsInRoot()
    open.value = true
    compose.mainClock.advanceTimeBy(112)
    val moving = home.getUnclippedBoundsInRoot()
    assertTrue(moving.left < start.left)
    assertEquals(moving.bottom, start.bottom)
    assertEquals(moving.left.value, bar.getUnclippedBoundsInRoot().left.value, 1f)
    // The white detail background must cover the green bar and red feed down to the last pixel.
    val pixels = compose.onNodeWithTag("adaptive-pane-layout").captureToImage().toPixelMap()
    val x = pixels.width * 3 / 4
    assertEquals(Color.White, pixels[x, pixels.height - 3])
    assertEquals(Color.Blue, pixels[x, pixels.height - with(compose.density) { 48.dp.roundToPx() }])
    compose.mainClock.advanceTimeBy(640)
    bar.assertDoesNotExist()
    open.value = false
    compose.mainClock.advanceTimeBy(112)
    assertEquals(home.getUnclippedBoundsInRoot().left.value, bar.getUnclippedBoundsInRoot().left.value, 1f)
    compose.mainClock.advanceTimeBy(640)
    assertEquals(start, home.getUnclippedBoundsInRoot())
    assertEquals(start.left, bar.getUnclippedBoundsInRoot().left)
  }
}
