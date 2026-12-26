package cn.heyread.app.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import cn.heyread.app.ui.components.LocalScrollEdges
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.heyread.app.ui.components.ScrollChromePage
import cn.heyread.app.ui.components.rememberScrollChromeConnection
import cn.heyread.app.ui.components.rememberScrollChromeState
import cn.heyread.app.ui.screens.SettingsCategory
import cn.heyread.app.ui.screens.SettingsCategoryScreen
import cn.heyread.app.ui.theme.HeyReadTheme
import cn.heyread.app.viewmodel.UiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScrollChromeTest {
  @get:Rule val compose = createComposeRule()

  @Test
  fun railReflowsAtTabletBreakpointAndIgnoresBottomStyle() {
    val wide = mutableStateOf(true)
    val rail = mutableStateOf(true)
    val floating = mutableStateOf(true)
    val calls = mutableListOf<String>()
    compose.setContent {
      HeyReadTheme("light", motionEnabled = false) {
        AdaptiveSplitPane(
          modifier = Modifier.width(if (wide.value) 840.dp else 839.dp),
          savedLeftFraction = 0.4f, paneOpen = false, bottomBarVisible = true,
          floatingBottomBar = floating.value, motionEnabled = false, onFractionChanged = {},
          mainContent = { m, _ -> Box(m.testTag("rail-list")) },
          detailContent = { m, _, dual -> if (dual) Box(m.testTag("rail-detail")) },
          navigationRail = if (rail.value) {
            { HeyReadNavigationRail(route.value, false, { calls.add(it) }) { route.value = it } }
          } else null,
          bottomBar = { HeyReadBottomBar(route.value, false, floating.value) { route.value = it } },
        )
      }
    }
    val side = compose.onNodeWithTag("tablet-navigation-rail")
    val bottom = compose.onNodeWithTag("heyread-bottom-tabs")
    side.assertIsDisplayed()
    bottom.assertDoesNotExist()
    compose.onNodeWithTag("rail-detail").assertIsDisplayed()
    assertEquals(side.getBoundsInRoot().right, compose.onNodeWithTag("rail-list").getBoundsInRoot().left)
    compose.runOnIdle { floating.value = false }
    side.assertIsDisplayed()
    for (name in listOf("discover", "games", "dynamic", "mine")) {
      val tab = compose.onNodeWithTag("root-tab-$name")
      tab.performTouchInput { click() }
      tab.assertIsSelected().performTouchInput { doubleClick() }
    }
    compose.runOnIdle {
      assertEquals(listOf("discover", "games", "dynamic"), calls)
      floating.value = true
      wide.value = false
    }
    side.assertDoesNotExist()
    compose.onNodeWithTag("floating-bottom-bar").assertIsDisplayed()
    compose.runOnIdle { wide.value = true }
    side.assertIsDisplayed()
    compose.onNodeWithTag("root-tab-mine").assertIsSelected()
    compose.runOnIdle { rail.value = false }
    side.assertDoesNotExist()
    bottom.assertIsDisplayed()
    compose.onNodeWithTag("rail-detail").assertIsDisplayed()
  }

  @Test
  fun doubleTapRefreshesOnlyTheSelectedFeed() {
    val floating = mutableStateOf(false)
    val refreshed = mutableListOf<String>()
    compose.setContent {
      HeyReadTheme("light", motionEnabled = false) {
        Box(Modifier.fillMaxWidth().height(80.dp)) {
          HeyReadBottomBar(route.value, false, floating.value, { refreshed.add(it) }) { route.value = it }
        }
      }
    }
    for (style in listOf(false, true)) {
      compose.runOnIdle { floating.value = style }
      for (name in listOf("discover", "games", "dynamic", "mine")) {
        val tab = compose.onNodeWithTag("root-tab-$name")
        tab.performTouchInput { click() }
        tab.assertIsSelected()
        compose.runOnIdle { assertEquals(emptyList<String>(), refreshed) }
        tab.performTouchInput { doubleClick() }
        compose.runOnIdle {
          assertEquals(if (name == "mine") emptyList() else listOf(name), refreshed)
          refreshed.clear()
        }
      }
    }
  }

  private val enabled = mutableStateOf(true)
  private val scope = mutableStateOf("both")
  private val route = mutableStateOf("discover")
  private val refreshing = mutableStateOf(false)
  private val topClicks = mutableIntStateOf(0)
  private val rowClicks = mutableIntStateOf(0)
  private lateinit var connection: NestedScrollConnection

  @Test
  fun verticalGestureReleasesBothReservationsAndReverseGestureRestoresThem() {
    setContent(motionEnabled = true)
    val initial = listBounds()
    assertBars(top = true, bottom = true)
    tapTopOverlayRegion()
    assertClickCounts(top = 1, rows = 0)

    touchBrowse()
    assertBars(top = false, bottom = false)
    val expanded = listBounds()
    assertEquals(initial.top, expanded.top)
    assertEquals(80f, (expanded.bottom - initial.bottom).value, 1f)
    tapTopOverlayRegion()
    assertClickCounts(top = 1, rows = 1)

    touchBrowse(reverse = true)
    assertBars(top = true, bottom = true)
    assertEquals(initial, listBounds())
    tapTopOverlayRegion()
    assertClickCounts(top = 2, rows = 1)
  }

  @Test
  fun onlyConsumedUserDeltasCountAndChangingDirectionDiscardsThePreviousTotal() {
    setContent(motionEnabled = false)
    reportDelta(y = -100, source = NestedScrollSource.SideEffect)
    reportDelta(x = -100, availableY = -100)
    reportDelta(y = -24)
    assertBars(top = true, bottom = true)
    reportDelta(y = 8)
    reportDelta(y = -24)
    assertBars(top = true, bottom = true)
    reportDelta(y = -9)
    assertBars(top = false, bottom = false)
    reportDelta(y = 8)
    assertBars(top = false, bottom = false)
    reportDelta(y = -2)
    reportDelta(y = 8)
    assertBars(top = false, bottom = false)
    reportDelta(y = 5)
    assertBars(top = true, bottom = true)
  }

  @Test
  fun scopeAndResetKeepTheCorrectBarsAvailable() {
    scope.value = "top"
    setContent(motionEnabled = false)
    val initial = listBounds()
    touchBrowse()
    assertBars(top = false, bottom = true)
    assertEquals(initial.bottom, listBounds().bottom)

    compose.runOnIdle {
      scope.value = "bottom"
      route.value = "games"
    }
    assertBars(top = true, bottom = true)
    val bottomOnlyShown = listBounds()
    touchBrowse()
    assertBars(top = true, bottom = false)
    assertEquals(bottomOnlyShown.top, listBounds().top)

    compose.runOnIdle { refreshing.value = true }
    assertBars(top = true, bottom = true)
    compose.runOnIdle { refreshing.value = false }
    touchBrowse()
    assertBars(top = true, bottom = false)

    compose.runOnIdle { enabled.value = false }
    assertBars(top = true, bottom = true)
    touchBrowse()
    assertBars(top = true, bottom = true)
    assertEquals(bottomOnlyShown, listBounds())
  }

  @Test
  fun settingsToggleRetainsTheSelectedScope() {
    val ui = mutableStateOf(UiState())
    compose.setContent {
      HeyReadTheme("light", motionEnabled = false) {
        CompositionLocalProvider(LocalTabletWindow provides true) {
          SettingsCategoryScreen(
            category = SettingsCategory.Appearance,
            ui = ui.value,
            gatewayValue = "",
            advanced = false,
            onGatewayChange = {},
            onAdvancedChange = {},
            onThemeChange = {},
            onHomeLayoutChange = {},
            onAccentChange = {},
            onMotionChange = {},
            onNoImagesChange = {},
            onGatewaySave = {},
            onClearCache = {},
            onOpenStory = {},
            onClearHistory = {},
            onBack = {},
            onFloatingArticleActionsChange = { ui.value = ui.value.copy(floatingArticleActions = it) },
            onTabletRailChange = { ui.value = ui.value.copy(tabletRail = it) },
            onFloatingBottomBarChange = { ui.value = ui.value.copy(floatingBottomBar = it) },
            onScrollChromeEnabledChange = { ui.value = ui.value.copy(scrollChromeEnabled = it) },
            onScrollChromeScopeChange = { ui.value = ui.value.copy(scrollChromeScope = it) },
          )
        }
      }
    }
    val railSwitch = compose.onNodeWithTag("settings-tablet-rail")
    railSwitch.performScrollTo().assertIsOff().performClick().assertIsOn()
    val traditional = compose.onNodeWithTag("settings-bar-traditional")
    traditional.performScrollTo().assertIsSelected()
    compose.onNodeWithTag("settings-bar-floating").performScrollTo().performClick().assertIsSelected()
    traditional.performScrollTo().performClick().assertIsSelected()
    railSwitch.performScrollTo().assertIsOn().performClick().assertIsOff()
    val fixed = compose.onNodeWithTag("article-actions-fixed")
    fixed.performScrollTo().assertIsSelected()
    compose.onNodeWithTag("article-actions-floating").performScrollTo().performClick().assertIsSelected()
    traditional.performScrollTo().assertIsSelected()
    fixed.performScrollTo().performClick().assertIsSelected()
    val toggle = compose.onNodeWithTag("settings-scroll-chrome")
    val both = compose.onNodeWithTag("settings-scroll-chrome-both")
    val bottom = compose.onNodeWithTag("settings-scroll-chrome-bottom")
    toggle.performScrollTo().assertIsOn()
    both.performScrollTo().assertIsSelected()
    bottom.performScrollTo().performClick().assertIsSelected()

    toggle.performScrollTo().performClick().assertIsOff()
    bottom.performScrollTo().assertIsNotEnabled().assertIsSelected()
    toggle.performScrollTo().performClick().assertIsOn()
    bottom.performScrollTo().assertIsSelected()
  }

  @Test
  fun floatingTabsNavigateAndHideWithoutResizingTheList() {
    setContent(motionEnabled = false, floating = true)
    val initial = listBounds()
    val bar = compose.onNodeWithTag("heyread-bottom-tabs")
    val bounds = bar.assertIsDisplayed().getBoundsInRoot()
    check(bounds.right - bounds.left < initial.right - initial.left && bounds.bottom < initial.bottom)
    for (name in listOf("games", "dynamic", "mine", "discover")) {
      val tab = compose.onNodeWithTag("root-tab-$name")
      val size = tab.getBoundsInRoot()
      check(size.right - size.left >= 48.dp && size.bottom - size.top >= 48.dp)
      tab.performClick().assertIsSelected()
    }
    touchBrowse()
    bar.assertIsNotDisplayed()
    assertEquals(initial, listBounds())
    touchBrowse(reverse = true)
    bar.assertIsDisplayed()
    assertEquals(initial, listBounds())
  }

  @Test
  fun gestureEdgesKeepControlsSafeAndLetTheListReachBothWindowEdges() {
    val edges = PaneEdges(top = 36.dp, bottom = 24.dp)
    setContent(motionEnabled = false, floating = true, edges = edges)
    val viewport = compose.onNodeWithTag("adaptive-pane-layout").getBoundsInRoot()
    val header = compose.onNodeWithTag("test-top-bar").getBoundsInRoot()
    val bar = compose.onNodeWithTag("heyread-bottom-tabs").getBoundsInRoot()
    assertEquals(36f, (header.top - viewport.top).value, 1f)
    assertEquals(34f, (viewport.bottom - bar.bottom).value, 1f)
    assertEquals(viewport, listBounds())
    touchBrowse()
    compose.onNodeWithTag("test-top-bar").assertIsNotDisplayed()
    compose.onNodeWithTag("heyread-bottom-tabs").assertIsNotDisplayed()
    assertEquals(viewport, listBounds())
    touchBrowse(reverse = true)
    compose.onNodeWithTag("test-top-bar").assertIsDisplayed()
    compose.onNodeWithTag("heyread-bottom-tabs").assertIsDisplayed()
  }

  @Test
  fun glassTabsRemainInteractiveAfterScrolling() {
    setContent(motionEnabled = false, floating = true, miuix = true)
    val initial = listBounds()
    touchBrowse()
    touchBrowse(reverse = true)
    compose.onNodeWithTag("root-tab-games").performClick().assertIsSelected()
    assertEquals(initial, listBounds())
  }

  private fun setContent(
    motionEnabled: Boolean,
    floating: Boolean = false,
    edges: PaneEdges = PaneEdges(),
    miuix: Boolean = false,
  ) {
    compose.setContent {
      HeyReadTheme("light", motionEnabled = motionEnabled, miuix = miuix) {
        val chrome = rememberScrollChromeState(
          enabled = enabled.value,
          scope = scope.value,
          motionEnabled = motionEnabled,
          sessionKey = route.value,
        )
        AdaptiveSplitPane(
          savedLeftFraction = SPLIT_PANE_DEFAULT_LEFT_FRACTION,
          paneOpen = false,
          bottomBarVisible = true,
          floatingBottomBar = floating,
          systemEdges = edges,
          motionEnabled = motionEnabled,
          onFractionChanged = {},
          scrollChrome = chrome,
          mainContent = { modifier, active ->
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = 2)
            val listConnection =
              rememberScrollChromeConnection(chrome, listState, active, refreshing.value)
            SideEffect { connection = listConnection }
            CompositionLocalProvider(LocalScrollEdges provides LocalPaneEdges.current) {
              ScrollChromePage(
                chrome = chrome,
                modifier = modifier,
                initialTopHeight = 56.dp,
                topBar = {
                  Box(
                    Modifier.fillMaxWidth().height(56.dp).testTag("test-top-bar")
                      .clickable { topClicks.intValue++ },
                  )
                },
              ) { topOverlayHeight ->
                LazyColumn(
                  modifier = Modifier.weight(1f).fillMaxWidth().nestedScroll(listConnection)
                    .testTag("test-chrome-list"),
                  state = listState,
                  contentPadding = PaddingValues(top = topOverlayHeight, bottom = LocalFloatingBarInset.current + LocalScrollEdges.current.bottom),
                ) {
                  items(100) {
                    Box(
                      Modifier.fillMaxWidth().height(56.dp)
                        .clickable { rowClicks.intValue++ },
                    )
                  }
                }
              }
            }
          },
          detailContent = { _, _, _ -> },
          bottomBar = { modifier ->
            if (floating) HeyReadBottomBar(route.value, motionEnabled, true) { route.value = it }
            else Box(modifier.fillMaxSize().testTag("test-bottom-bar"))
          },
        )
      }
    }
  }

  private fun touchBrowse(reverse: Boolean = false) {
    compose.onNodeWithTag("test-chrome-list").performTouchInput {
      val upper = Offset(center.x, center.y - height * 0.16f)
      val lower = Offset(center.x, center.y + height * 0.16f)
      if (reverse) swipe(upper, lower, durationMillis = 520)
      else swipe(lower, upper, durationMillis = 520)
    }
  }

  private fun tapTopOverlayRegion() {
    val y = with(compose.density) { 24.dp.toPx() }
    compose.onNodeWithTag("test-chrome-list").performTouchInput {
      click(Offset(center.x, y))
    }
  }

  private fun assertClickCounts(top: Int, rows: Int) {
    compose.runOnIdle {
      assertEquals(top, topClicks.intValue)
      assertEquals(rows, rowClicks.intValue)
    }
  }

  private fun reportDelta(
    x: Int = 0,
    y: Int = 0,
    availableY: Int = 0,
    source: NestedScrollSource = NestedScrollSource.UserInput,
  ) {
    val density = compose.density
    compose.runOnIdle {
      with(density) {
        assertEquals(
          Offset.Zero,
          connection.onPostScroll(
            consumed = Offset(x.dp.toPx(), y.dp.toPx()),
            available = Offset(0f, availableY.dp.toPx()),
            source = source,
          ),
        )
      }
    }
  }

  private fun listBounds() = compose.onNodeWithTag("test-chrome-list").getBoundsInRoot()

  private fun assertBars(top: Boolean, bottom: Boolean) {
    val topBar = compose.onNodeWithTag("test-top-bar", useUnmergedTree = true)
    val bottomBar = compose.onNodeWithTag("test-bottom-bar", useUnmergedTree = true)
    if (top) topBar.assertIsDisplayed() else topBar.assertIsNotDisplayed()
    if (bottom) bottomBar.assertIsDisplayed() else bottomBar.assertIsNotDisplayed()
  }
}
