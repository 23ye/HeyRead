package cn.heyread.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.heyread.app.data.model.HomeLayout
import cn.heyread.app.data.model.Source
import cn.heyread.app.data.model.Story
import cn.heyread.app.ui.components.ScrollChromeState
import cn.heyread.app.ui.components.rememberScrollChromeConnection
import cn.heyread.app.ui.components.rememberScrollChromeState
import cn.heyread.app.ui.theme.HeyReadTheme
import cn.heyread.app.viewmodel.UiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

@RunWith(AndroidJUnit4::class)
class ScrollChromeReadingTest {
  @get:Rule val compose = createComposeRule()
  private lateinit var fixturePager: PagerState
  private lateinit var fixtureScope: CoroutineScope

  @Test
  fun verticalFlingAndZeroDistancePagerScrollKeepChromeHiddenUntilHorizontalPaging() {
    setContent(scope = "both")
    compose.onNodeWithTag("reading-body").performTouchInput {
      swipe(Offset(center.x, height * 0.8f), Offset(center.x, height * 0.2f), durationMillis = 100)
    }
    assertChrome(shown = false)

    // A pager scroll mutation can run without moving any page, including after a vertical fling.
    val release = CompletableDeferred<Unit>()
    fixtureScope.launch { fixturePager.scroll { release.await() } }
    try {
      compose.waitUntil(timeoutMillis = 5_000) { fixturePager.isScrollInProgress }
      compose.runOnIdle {
        assertTrue(fixturePager.isScrollInProgress)
        assertEquals(0f, fixturePager.currentPageOffsetFraction, 0f)
      }
      assertChrome(shown = false)
    } finally {
      release.complete(Unit)
    }
    assertChrome(shown = false)
    nextPage("reading-body")
    compose.onNodeWithTag("reading-comments").assertIsDisplayed()
    assertChrome(shown = true)
  }

  @Test
  fun eachReadingListHidesAndRestoresTheHeaderAndTabsAndHorizontalPagingResetsThem() {
    setContent(scope = "both")
    assertChrome(shown = true)
    browse("reading-body", forward = true)
    assertChrome(shown = false)
    browse("reading-body", forward = false)
    assertChrome(shown = true)

    browse("reading-body", forward = true)
    assertChrome(shown = false)
    nextPage("reading-body")
    compose.onNodeWithTag("reading-comments").assertIsDisplayed()
    assertChrome(shown = true)

    browse("reading-comments", forward = true)
    assertChrome(shown = false)
    browse("reading-comments", forward = false)
    assertChrome(shown = true)
  }

  @Test
  fun bottomOnlyKeepsReadingHeaderAndTabsFixedOnBothPages() {
    setContent(scope = "bottom")
    browse("reading-body", forward = true)
    assertChrome(shown = true)
    nextPage("reading-body")
    compose.onNodeWithTag("reading-comments").assertIsDisplayed()
    browse("reading-comments", forward = true)
    assertChrome(shown = true)
  }

  @Test
  fun localHistoryHidesAndRestoresItsOwnHeader() {
    val stories = (1..5).map { index ->
      Story(
        id = "scroll-history-$index",
        source = Source.DEMO,
        title = "本机阅读历史条目 $index",
        excerpt = "用于测试本机历史的沉浸滚动",
        body = "",
        author = "",
        date = "",
      )
    }
    compose.setContent {
      HeyReadTheme("light", motionEnabled = false) {
        Box(Modifier.fillMaxWidth().height(300.dp)) {
          SettingsCategoryScreen(
            category = SettingsCategory.LocalHistory,
            ui = UiState(
              history = stories,
              homeLayout = HomeLayout.C,
              noImages = true,
              motionEnabled = false,
              scrollChromeEnabled = true,
              scrollChromeScope = "top",
            ),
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
            showTopBar = true,
          )
        }
      }
    }
    val header = compose.onNodeWithTag("page-top-bar", useUnmergedTree = true)
    header.assertIsDisplayed()
    browse("settings-category-local-history", forward = true)
    header.assertIsNotDisplayed()
    browse("settings-category-local-history", forward = false)
    header.assertIsDisplayed()
  }

  private fun setContent(scope: String) {
    compose.setContent {
      HeyReadTheme("light", motionEnabled = false) {
        val pagerState = rememberPagerState(pageCount = { 2 })
        fixturePager = pagerState
        fixtureScope = rememberCoroutineScope()
        val bodyState = rememberLazyListState(initialFirstVisibleItemIndex = 2)
        val commentsState = rememberLazyListState(initialFirstVisibleItemIndex = 2)
        val chrome = rememberScrollChromeState(
          enabled = true,
          scope = scope,
          motionEnabled = false,
          sessionKey = pagerState.settledPage,
        )
        DetailPagerPages(
          state = pagerState,
          pageCount = 2,
          routeActive = true,
          motionEnabled = false,
          commentLabel = "评论 · 12",
          modifier = Modifier.fillMaxSize(),
          bodyContent = {
            ReadingList("reading-body", bodyState, chrome, pagerState.settledPage == 0, detailChromePagingSuspended(pagerState))
          },
          commentsContent = {
            ReadingList("reading-comments", commentsState, chrome, pagerState.settledPage == 1, detailChromePagingSuspended(pagerState))
          },
          chrome = chrome,
          header = { Text("阅读测试标题", Modifier.testTag("reading-header")) },
        )
      }
    }
  }

  @Composable
  private fun ReadingList(tag: String, listState: LazyListState, chrome: ScrollChromeState, active: Boolean, pagingSuspended: Boolean) {
    val connection = rememberScrollChromeConnection(chrome, listState, active, refreshing = pagingSuspended)
    LazyColumn(
      modifier = Modifier.fillMaxSize().nestedScroll(connection).testTag(tag),
      state = listState,
    ) {
      items(100) { Box(Modifier.fillMaxWidth().height(56.dp)) }
    }
  }

  private fun browse(tag: String, forward: Boolean) {
    compose.onNodeWithTag(tag).performTouchInput {
      val upper = Offset(center.x, height * 0.32f)
      val lower = Offset(center.x, height * 0.68f)
      if (forward) swipe(lower, upper, durationMillis = 520)
      else swipe(upper, lower, durationMillis = 520)
    }
  }

  private fun nextPage(tag: String) {
    compose.onNodeWithTag(tag).performTouchInput {
      swipe(
        start = Offset(width * 0.88f, center.y),
        end = Offset(width * 0.12f, center.y),
        durationMillis = 350,
      )
    }
  }

  private fun assertChrome(shown: Boolean) {
    val header = compose.onNodeWithTag("reading-header", useUnmergedTree = true)
    val commentsTab = compose.onNodeWithText("评论 · 12")
    if (shown) {
      header.assertIsDisplayed()
      commentsTab.assertIsDisplayed()
    } else {
      header.assertIsNotDisplayed()
      commentsTab.assertIsNotDisplayed()
    }
  }
}
