package cn.heyread.app.ui

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.heyread.app.data.account.AccountSession
import cn.heyread.app.data.model.ContentBlockKind
import cn.heyread.app.data.model.ContentBlockRule
import cn.heyread.app.data.model.ContentBlockingConfig
import cn.heyread.app.data.model.HomeLayout
import cn.heyread.app.data.model.Source
import cn.heyread.app.data.model.Story
import cn.heyread.app.data.model.StoryPage
import cn.heyread.app.data.remote.DestinationData
import cn.heyread.app.data.remote.DestinationLoader
import cn.heyread.app.data.remote.DestinationPage
import cn.heyread.app.data.remote.DestinationTarget
import cn.heyread.app.data.remote.DestinationType
import cn.heyread.app.ui.components.ContentBlockingContext
import cn.heyread.app.ui.components.ProvideContentBlockingContext
import cn.heyread.app.ui.screens.AccountLibraryScreen
import cn.heyread.app.ui.screens.DestinationScreen
import cn.heyread.app.ui.screens.DynamicFeedScreen
import cn.heyread.app.ui.theme.HeyReadTheme
import cn.heyread.app.viewmodel.AccountUiState
import cn.heyread.app.viewmodel.AccountViewModel
import cn.heyread.app.viewmodel.DestinationViewModel
import cn.heyread.app.viewmodel.DynamicFeedViewModel
import cn.heyread.app.viewmodel.UiState
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ContentBlockingListSurfacesTest {
  @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

  private val owner = ViewModelStore()

  @After
  fun clearFixture() {
    compose.activityRule.scenario.onActivity { owner.clear() }
  }

  @Test
  fun dynamicFeedBlocksTailAutoPagingAndManualContinueLoadsOnlyOneRawPage() {
    val offsets = CopyOnWriteArrayList<Int>()
    val vm =
      DynamicFeedViewModel(
        loadRecommendations = { offset, _ ->
          offsets += offset
          if (offset == 0) {
            StoryPage(
              listOf(
                story("dynamic-visible", "visible title"),
                story("dynamic-tail", "blocked title"),
              ),
              hasMore = true,
            )
          } else StoryPage(listOf(story("dynamic-next", "second batch visible")), hasMore = true)
        }
      )
    compose.activityRule.scenario.onActivity { owner.put("content-blocking-dynamic", vm) }
    vm.ensureLoaded(334)
    compose.waitUntil(5_000) { vm.state.value.recommendations.items.size == 2 }

    compose.setContent {
      HeyReadTheme("light", motionEnabled = false) {
        ProvideContentBlockingContext(context()) {
          DynamicFeedScreen(
            state = vm.state.collectAsState().value,
            ui = UiState(noImages = true),
            viewModel = vm,
            isCurrentPage = true,
            onLogin = {},
            onOpenStory = {},
          )
        }
      }
    }
    compose.onNodeWithText("visible title").assertIsDisplayed()
    compose.onNodeWithText("blocked title").assertDoesNotExist()
    compose.onNodeWithTag("content-blocking-notice").assertIsDisplayed()
    compose.waitForIdle()
    assertEquals("A blocked raw tail cannot auto-paginate", listOf(0), offsets.toList())

    compose.onNodeWithText("加载更多").performScrollTo().performClick()
    compose.waitUntil(5_000) {
      offsets.size == 2 &&
        !vm.state.value.recommendations.loadingMore &&
        vm.state.value.recommendations.items.size == 3
    }
    compose.waitForIdle()
    assertEquals("Manual continue requests one original page", listOf(0, 30), offsets.toList())
    assertEquals("The raw VM list stays intact", 3, vm.state.value.recommendations.items.size)
    assertFalse(
      "A successful manual page must not immediately auto-request another page",
      runCatching { compose.waitUntil(750) { offsets.size > 2 } }.isSuccess,
    )
  }

  @Test
  fun destinationAllBlockedPageOffersManualContinueAndKeepsRawStories() {
    val offsets = CopyOnWriteArrayList<Int>()
    val loader = DestinationLoader { _, offset, _, _, _, _, _, _, _, _ ->
      offsets += offset
      val pageStories =
        if (offset == 0) listOf(story("destination-blocked", "blocked destination"))
        else listOf(story("destination-next", "next destination"))
      DestinationPage(
        data = DestinationData(title = "合成分区"),
        stories = pageStories,
        nextOffset = offset + pageStories.size,
        hasMore = true,
      )
    }
    val target = DestinationTarget(DestinationType.SECTION, "section-id", "分区")
    val vm = DestinationViewModel(loader)
    compose.activityRule.scenario.onActivity { owner.put("content-blocking-destination", vm) }

    compose.setContent {
      HeyReadTheme("light", motionEnabled = false) {
        ProvideContentBlockingContext(context()) {
          DestinationScreen(
            target = target,
            viewModel = vm,
            ui = UiState(noImages = true),
            onBack = {},
            onOpenStory = {},
            onOpenSection = {},
          )
        }
      }
    }
    compose.waitUntil(5_000) {
      offsets.isNotEmpty() && (!vm.state.value.loading || vm.state.value.error != null)
    }
    compose.waitForIdle()
    assertEquals(
      "Synthetic destination request starts at the original offset",
      listOf(0),
      offsets.toList(),
    )
    assertEquals("Initial destination load must succeed", null, vm.state.value.error)
    assertEquals(1, vm.state.value.stories.size)
    compose.onNodeWithTag("content-blocking-notice").assertIsDisplayed()
    compose.onNodeWithText("blocked destination").assertDoesNotExist()
    compose.waitForIdle()
    assertEquals("A fully blocked page cannot auto-paginate", listOf(0), offsets.toList())

    compose.onNodeWithTag("destination-content-blocking-continue").performScrollTo().performClick()
    compose.waitUntil(5_000) { offsets.size == 2 || vm.state.value.error != null }
    assertEquals(
      "Manual continue must request the next original destination offset; error=${vm.state.value.error}, hasMore=${vm.state.value.hasMore}",
      listOf(0, 1),
      offsets.toList(),
    )
    compose.waitUntil(5_000) { !vm.state.value.loadingMore && vm.state.value.stories.size == 2 }
    compose.waitForIdle()
    assertEquals("Continue preserves the VM's offset behavior", listOf(0, 1), offsets.toList())
    assertEquals(2, vm.state.value.stories.size)
    assertFalse(
      "A successful manual page must not immediately auto-request another page",
      runCatching { compose.waitUntil(750) { offsets.size > 2 } }.isSuccess,
    )
  }

  @Test
  fun foldersKeepOffsetAndOfferManagementAndCyConfirmation() {
    val account = AccountViewModel(IsolatedSessionApplication(compose.activity.applicationContext))
    compose.activityRule.scenario.onActivity { owner.put("folder-test", account) }
    val folders = (1..10).map { cn.heyread.app.data.account.CloudFolder(it.toString(), "分类 $it") }
    val row = story("42", "同一篇文章").copy(source = Source.HEYBOX,
      cyRecord = cn.heyread.app.data.model.CyRecord("82", "插眼留言", false, "", "", ""))
    val state = mutableStateOf(AccountUiState(
      session = AccountSession("synthetic", "synthetic-user", "合成读者", ""),
      loadingSession = false, cloudFavorites = listOf(row.copy(cyRecord = null)),
      favoritesHasMore = false, cloudMode = "favorites", folders = folders,
    ))
    compose.setContent {
      HeyReadTheme("light", motionEnabled = false) {
        ProvideContentBlockingContext(context()) {
          AccountLibraryScreen(state.value, account, {}, {}, noImages = true, scrollChromeEnabled = true)
        }
      }
    }
    val add = compose.onNodeWithTag("add-favorite-folder")
    add.performScrollTo().performClick()
    compose.onNodeWithText("新增").assertIsDisplayed()
    compose.onNodeWithText("取消").performClick()
    val chip = compose.onNodeWithTag("folder-10", useUnmergedTree = true)
    val x = chip.fetchSemanticsNode().boundsInRoot.left
    chip.performTouchInput { longClick() }
    compose.onNodeWithText("保存名称").assertIsDisplayed()
    compose.onNodeWithText("删除收藏夹").performClick()
    compose.onNodeWithText("确认删除").assertIsDisplayed()
    compose.onNodeWithText("取消").performClick()
    compose.onNodeWithText("取消").performClick()
    compose.runOnIdle { state.value = state.value.copy(cloudFolderId = "10", cloudFavorites = emptyList(), cloudLoading = true) }
    compose.waitForIdle()
    assertEquals(x, chip.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left, 1f)
    compose.runOnIdle { state.value = state.value.copy(cloudFolderId = cn.heyread.app.data.account.CY_SCOPE,
      cloudLoading = false, cloudFavorites = listOf(row, row.copy(cyRecord = row.cyRecord!!.copy(commentId = "83"))),
      favoriteSelection = setOf("82")) }
    compose.onNodeWithTag("cy-record-82").assertIsDisplayed()
    compose.onNodeWithContentDescription("取消 CY").performClick()
    compose.onNodeWithText("确认取消 CY").assertIsDisplayed()
    compose.onNodeWithText("返回").performClick()
  }

  @Test
  fun favoriteToolsFloatAboveLastCardAndRemovalRequiresConfirmation() {
    val account = AccountViewModel(IsolatedSessionApplication(compose.activity.applicationContext))
    compose.activityRule.scenario.onActivity { owner.put("selection-account", account) }
    val rows = (1..10).map { index ->
      story(index.toString(), "旅行笔记 · 第 ${index} 站").copy(
        source = Source.HEYBOX, author = "山野手记", date = "昨天",
        excerpt = "沿着山道穿过松林，傍晚抵达湖边。",
      )
    }
    val state = AccountUiState(
      session = AccountSession("synthetic", "synthetic-user", "合成读者", ""),
      loadingSession = false, cloudFavorites = rows, favoriteSelection = setOf("9"),
      favoritesHasMore = false, cloudMode = "favorites",
      folders = listOf(cn.heyread.app.data.account.CloudFolder("2", "游记")),
    )
    compose.setContent {
      HeyReadTheme("light", accent = "blue", motionEnabled = false) {
        ProvideContentBlockingContext(context(applyToFavorites = false)) {
          AccountLibraryScreen(state, account, {}, {}, noImages = true)
        }
      }
    }
    val tools = compose.onNodeWithTag("favorite-floating-tools")
    val position = tools.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
    val list = compose.onNodeWithTag("account-library-list")
    list.performScrollToIndex(11)
    compose.waitForIdle()
    assertEquals(position, tools.fetchSemanticsNode().boundsInRoot)
    val last = compose.onNodeWithTag("home-card-A-10").assertIsDisplayed().fetchSemanticsNode()
    org.junit.Assert.assertTrue(last.boundsInRoot.bottom <= position.top)
    if (InstrumentationRegistry.getArguments().getString("preview") == "true") {
      val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
      val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
      java.io.File(cache, "favorite-list.png").outputStream().use {
        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
      }
    }
    compose.onNodeWithContentDescription("移动到收藏夹").performClick()
    compose.onNodeWithText("游记").performClick()
    compose.onNodeWithText("移动 1 篇文章？").assertIsDisplayed()
    compose.onNodeWithText("返回").performClick()
    compose.onNodeWithContentDescription("取消收藏").performClick()
    compose.onNodeWithText("确认取消收藏").assertIsDisplayed()
    compose.onNodeWithText("返回").performClick()
  }

  @Test
  fun cloudFavoritesRespectScopeAndTemporaryVisibilityWithoutMutatingRawList() {
    val account =
      AccountViewModel(IsolatedSessionApplication(compose.activity.applicationContext)).also { vm ->
        compose.activityRule.scenario.onActivity { owner.put("content-blocking-account", vm) }
      }
    val raw =
      listOf(
        story("favorite-blocked", "blocked favorite title").copy(source = Source.HEYBOX),
        story("favorite-visible", "visible favorite title").copy(source = Source.HEYBOX),
      )
    val state =
      AccountUiState(
        session = AccountSession("pkey=synthetic-only", "synthetic-user", "合成读者", ""),
        loadingSession = false,
        cloudFavorites = raw,
        favoritesHasMore = false,
        cloudMode = "favorites",
      )
    val blocking = mutableStateOf(context(applyToFavorites = false))

    compose.setContent {
      HeyReadTheme("light", motionEnabled = false) {
        ProvideContentBlockingContext(blocking.value) {
          AccountLibraryScreen(
            state = state,
            account = account,
            onLogin = {},
            onOpen = {},
            noImages = true,
            homeLayout = HomeLayout.A,
          )
        }
      }
    }
    compose.onNodeWithText("blocked favorite title").assertIsDisplayed()
    compose.onNodeWithTag("content-blocking-notice").assertDoesNotExist()

    compose.runOnIdle {
      blocking.value =
        blocking.value.copy(config = blocking.value.config.copy(applyToFavorites = true))
    }
    compose.onNodeWithText("blocked favorite title").assertDoesNotExist()
    compose.onNodeWithText("visible favorite title").assertIsDisplayed()
    compose.onNodeWithTag("content-blocking-notice").assertIsDisplayed()
    compose.onNodeWithTag("content-blocking-temporary-toggle").performClick()
    compose.onNodeWithText("blocked favorite title").assertIsDisplayed()
    compose.onNodeWithTag("content-blocking-temporary-toggle").performClick()
    compose.onNodeWithText("blocked favorite title").assertDoesNotExist()
    assertEquals("Filtering and temporary reveal preserve raw favorites", raw, state.cloudFavorites)
  }

  private fun context(applyToFavorites: Boolean = false) =
    ContentBlockingContext(
      config =
        ContentBlockingConfig(
          enabled = true,
          applyToFavorites = applyToFavorites,
          rules =
            listOf(
              ContentBlockRule(
                id = "test-keyword",
                kind = ContentBlockKind.KEYWORD,
                value = "blocked",
              )
            ),
        ),
      ready = true,
      sessionKey = "synthetic-test-session",
    )

  private fun story(id: String, title: String) =
    Story(id, Source.DEMO, title, "summary", "body", "author", "today")

  private class IsolatedSessionApplication(base: Context) : Application() {
    private val prefix = "content-blocking-list-${java.util.UUID.randomUUID()}-"

    init {
      attachBaseContext(base)
    }

    override fun getSharedPreferences(name: String, mode: Int) =
      baseContext.getSharedPreferences("$prefix$name", mode)
  }
}
