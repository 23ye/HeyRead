package cn.heyread.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.heyread.app.data.model.ArticleLabel
import cn.heyread.app.data.model.HomeLayout
import cn.heyread.app.data.model.Source
import cn.heyread.app.data.model.Story
import cn.heyread.app.ui.screens.HomeStoryCard
import cn.heyread.app.ui.theme.HeyReadTheme
import coil.ImageLoader
import coil.compose.LocalImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeStoryCardTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun favoriteCheckboxStaysInsideStableCardsAndToolsDispatchOnce() {
        val story = sampleStory()
        val layout = mutableStateOf(HomeLayout.A)
        val checked = mutableStateOf<Boolean?>(null)
        val actions = mutableListOf<String>()
        compose.setContent {
            HeyReadTheme("light", miuix = true, accent = "blue") {
                Column(Modifier.width(350.dp).background(MaterialTheme.colorScheme.background)
                    .testTag("favorite-preview").padding(12.dp)) {
                    val toggle = { checked.value = checked.value != true }
                    HomeStoryCard(
                        story, layout.value, true, true, onOpen = { toggle() },
                        selected = checked.value == true, onManageFavorite = toggle,
                        favoriteChecked = checked.value,
                    )
                    if (checked.value != null) {
                        androidx.compose.foundation.layout.Spacer(Modifier.padding(6.dp))
                        cn.heyread.app.ui.screens.FavoriteFloatingTools(
                            1, false, false, true, null, { actions.add("all") },
                            { actions.add("move") }, { actions.add("remove") }, { actions.add("exit") },
                        )
                    }
                }
            }
        }
        HomeLayout.entries.forEach { mode ->
            compose.runOnIdle { layout.value = mode; checked.value = null }
            val card = compose.onNodeWithTag("home-card-${mode.name}-${story.id}")
            val before = card.fetchSemanticsNode().boundsInRoot
            compose.runOnIdle { checked.value = false }
            val box = compose.onNodeWithTag("favorite-check-${story.id}", useUnmergedTree = true)
            val bounds = box.fetchSemanticsNode().boundsInRoot
            assertTrue(bounds.left >= before.left && bounds.right <= before.right &&
                bounds.top >= before.top && bounds.bottom <= before.bottom)
            assertEquals(before, card.fetchSemanticsNode().boundsInRoot)
            box.performClick()
            card.assertIsSelected()
            assertEquals(before, card.fetchSemanticsNode().boundsInRoot)
        }
        if (InstrumentationRegistry.getArguments().getString("preview") == "true") {
            val bitmap = compose.onNodeWithTag("favorite-preview").captureToImage().asAndroidBitmap()
            val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
            java.io.File(cache, "favorite.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        listOf("全选已加载收藏", "移动到收藏夹", "取消收藏", "退出多选").forEach {
            compose.onNodeWithContentDescription(it).assertIsDisplayed().performClick()
        }
        compose.runOnIdle { assertEquals(listOf("all", "move", "remove", "exit"), actions) }
    }

    @Test
    fun largeTextWrapsSectionsAndKeepsTheirTargets() {
        val story = sampleStory().copy(
            date = "2026-12-22 12:30",
            sections = listOf(ArticleLabel("one", "开放世界"), ArticleLabel("two", "独立游戏推荐")),
        )
        val opened = mutableListOf<String>()
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, 2f)) {
                HeyReadTheme("light") {
                    Column(Modifier.width(280.dp).verticalScroll(rememberScrollState())) {
                        HomeStoryCard(
                            story = story,
                            layout = HomeLayout.A,
                            featured = false,
                            noImages = true,
                            onOpen = { error("Unexpected article click") },
                            onOpenSection = { opened.add(it.id) },
                        )
                    }
                }
            }
        }
        val first = compose.onNodeWithContentDescription("分区：开放世界", useUnmergedTree = true)
        val second = compose.onNodeWithContentDescription("分区：独立游戏推荐", useUnmergedTree = true)
        first.performScrollTo().assertIsDisplayed()
        assertTrue(first.fetchSemanticsNode().boundsInRoot.bottom <= second.fetchSemanticsNode().boundsInRoot.top)
        second.performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("two"), opened) }
    }

    @Test
    fun blueCardsStayDistinctFromLightAndDarkBackgrounds() {
        val mode = mutableStateOf("light")
        val story = sampleStory().copy(
            title = "从山脚到云端，一次开放世界的徒步旅行",
            excerpt = "沿着溪流寻找山间小路，穿过松林，在日落前抵达观景台。",
            author = "山野手记",
            date = "2 小时前",
        )
        compose.setContent {
            HeyReadTheme(mode.value, accent = "blue") {
                Column(
                    Modifier.width(372.dp).testTag("card-preview")
                        .background(MaterialTheme.colorScheme.background).padding(top = 24.dp)
                ) {
                    cn.heyread.app.ui.components.PageTopBar("发现", true, {}, scrolled = true)
                    Column(Modifier.padding(16.dp)) {
                        HomeStoryCard(story, HomeLayout.A, true, true, onOpen = {}, onOpenSection = {})
                    }
                }
            }
        }
        val card = compose.onNodeWithTag("card-preview")
        val colors = listOf("light", "dark").map { theme ->
            compose.runOnIdle { mode.value = theme }
            compose.waitForIdle()
            val bitmap = card.assertIsDisplayed().captureToImage().asAndroidBitmap()
            if (InstrumentationRegistry.getArguments().getString("preview") == "true") {
                val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
                java.io.File(cache, "card-$theme.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            val barPixel = bitmap.getPixel(bitmap.width / 2, with(compose.density) { 40.dp.roundToPx() })
            val cardPixel = bitmap.getPixel(bitmap.width / 2, with(compose.density) { 106.dp.roundToPx() })
            val pagePixel = bitmap.getPixel(bitmap.width / 2, 2)
            assertEquals(pagePixel, barPixel)
            val title = compose.onNodeWithText(story.title, useUnmergedTree = true).captureToImage().asAndroidBitmap()
            val base = android.graphics.Color.luminance(cardPixel) + 0.05f
            val readable = (0 until title.height).any { y ->
                (0 until title.width).any { x ->
                    val ink = android.graphics.Color.luminance(title.getPixel(x, y)) + 0.05f
                    maxOf(ink, base) / minOf(ink, base) >= 4.5f
                }
            }
            assertTrue("Title contrast in $theme", readable)
            assertTrue(kotlin.math.abs(android.graphics.Color.green(cardPixel) - android.graphics.Color.green(pagePixel)) >= 16)
            cardPixel
        }
        assertTrue(android.graphics.Color.luminance(colors.first()) > android.graphics.Color.luminance(colors.last()))
    }

    @Test
    fun allLayoutsKeepArticleAndSectionClicksSeparateWithoutCovers() {
        val story = sampleStory()
        val selectedLayout = mutableStateOf(HomeLayout.A)
        val openedStories = mutableIntStateOf(0)
        val openedSections = mutableIntStateOf(0)
        compose.setContent {
            val deviceDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(deviceDensity.density, 1.3f)) {
                HeyReadTheme("dark") {
                    Column(Modifier.width(285.dp).verticalScroll(rememberScrollState())) {
                        HomeStoryCard(
                            story = story,
                            layout = selectedLayout.value,
                            featured = true,
                            noImages = true,
                            onOpen = { openedStories.intValue++ },
                            onOpenSection = { openedSections.intValue++ },
                        )
                    }
                }
            }
        }

        HomeLayout.entries.forEach { layout ->
            compose.runOnIdle { selectedLayout.value = layout }
            compose.waitForIdle()
            compose.onNodeWithTag("home-card-${layout.name}-${story.id}").assertIsDisplayed()
            val title = compose.onNodeWithText(story.title, useUnmergedTree = true)
            title.assertIsDisplayed()
            val author =
                compose.onNodeWithContentDescription("作者：${story.author}", useUnmergedTree = true)
            author.assertIsDisplayed()
            val titleTop = title.fetchSemanticsNode().boundsInRoot.top
            val authorTop = author.fetchSemanticsNode().boundsInRoot.top
            if (layout == HomeLayout.C) assertTrue(authorTop > titleTop)
            else assertTrue(authorTop < titleTop)
            val section = compose.onNodeWithContentDescription("分区：开放世界", useUnmergedTree = true)
            section.assertIsDisplayed()
            assertTrue(
                section.fetchSemanticsNode().boundsInRoot.height >=
                    with(compose.density) { 48.dp.toPx() }
            )
            section.performClick()
            compose.runOnIdle { assertEquals(1, openedSections.intValue) }
            assertEquals("A section click must not open its article", 0, openedStories.intValue)

            compose
                .onNode(hasTestTag("home-card-${layout.name}-${story.id}") and hasClickAction())
                .performClick()
            compose.runOnIdle { assertEquals(1, openedStories.intValue) }
            compose.runOnIdle {
                openedSections.intValue = 0
                openedStories.intValue = 0
            }
        }
    }

    @Test
    fun coverLayoutsUseDistinctImageSizesAndNoImageModeCollapsesCoverSpace() {
        val context =
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val requested = java.util.Collections.synchronizedList(mutableListOf<String>())
        val imageLoader = syntheticImageLoader(context, syntheticJpeg(), requested)
        val story = sampleStory().copy(image = "https://images.invalid/home-cover.jpg")
        val selectedLayout = mutableStateOf(HomeLayout.A)
        val noImages = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalImageLoader provides imageLoader) {
                HeyReadTheme("light") {
                    Column(Modifier.width(300.dp).verticalScroll(rememberScrollState())) {
                        HomeStoryCard(
                            story = story,
                            layout = selectedLayout.value,
                            featured = true,
                            noImages = noImages.value,
                            onOpen = {},
                        )
                    }
                }
            }
        }

        HomeLayout.entries.forEach { layout ->
            compose.runOnIdle {
                selectedLayout.value = layout
                noImages.value = false
            }
            compose.waitUntil(5_000) { requested.isNotEmpty() }
            val cover = compose.onNodeWithTag("home-cover-${story.id}", useUnmergedTree = true)
            cover.assertIsDisplayed()
            val withCoverHeight =
                compose
                    .onNodeWithTag("home-card-${layout.name}-${story.id}")
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .height
            val coverWidth = cover.fetchSemanticsNode().boundsInRoot.width
            val titleWidthWithCover =
                compose
                    .onNodeWithText(story.title, useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .width
            if (layout == HomeLayout.B) {
                assertTrue(coverWidth < with(compose.density) { 130.dp.toPx() })
            } else {
                assertTrue(coverWidth > with(compose.density) { 200.dp.toPx() })
            }

            compose.runOnIdle { noImages.value = true }
            compose.waitForIdle()
            compose
                .onNodeWithTag("home-cover-${story.id}", useUnmergedTree = true)
                .assertDoesNotExist()
            val withoutCoverHeight =
                compose
                    .onNodeWithTag("home-card-${layout.name}-${story.id}")
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .height
            val titleWidthWithoutCover =
                compose
                    .onNodeWithText(story.title, useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .width
            if (layout == HomeLayout.B) {
                assertTrue(
                    "compact layout should not grow when its thumbnail is removed",
                    withoutCoverHeight <= withCoverHeight + with(compose.density) { 2.dp.toPx() },
                )
                assertTrue(
                    "text should gain the thumbnail's space",
                    titleWidthWithoutCover - titleWidthWithCover >
                        with(compose.density) { 48.dp.toPx() },
                )
            } else {
                assertTrue(
                    "large cover space should collapse",
                    withCoverHeight - withoutCoverHeight > with(compose.density) { 48.dp.toPx() },
                )
            }
        }
    }

    @Test
    fun selectedCardRetriesFailedCoverWithoutOpeningArticle() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val requests = java.util.Collections.synchronizedList(mutableListOf<String>())
        val loader = syntheticImageLoader(context, syntheticJpeg(), requests)
        val story = sampleStory().copy(image = "https://images.invalid/retry.jpg")
        compose.setContent {
            CompositionLocalProvider(LocalImageLoader provides loader) {
                HeyReadTheme("dark") {
                    HomeStoryCard(story, HomeLayout.C, true, false, onOpen = { error("article opened") }, selected = true)
                }
            }
        }
        compose.onNodeWithTag("home-card-C-${story.id}").assertIsSelected()
        val retry = compose.onAllNodesWithContentDescription("重新加载封面", useUnmergedTree = true)
        compose.waitUntil(5000) { retry.fetchSemanticsNodes().size == 1 }
        retry[0].assertIsDisplayed().performClick()
        compose.waitUntil(5000) { requests.size >= 2 && retry.fetchSemanticsNodes().isEmpty() }
        assertEquals(2, requests.size)
    }

    private fun syntheticImageLoader(
        context: Context,
        bytes: ByteArray,
        requested: MutableList<String>,
    ): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(
                    object : Fetcher.Factory<Uri> {
                        override fun create(
                            data: Uri,
                            options: Options,
                            imageLoader: ImageLoader,
                        ): Fetcher? {
                            val url = data.toString()
                            if (!url.startsWith("https://images.invalid/")) return null
                            return object : Fetcher {
                                override suspend fun fetch(): FetchResult {
                                    requested += url
                                    if (url.endsWith("/retry.jpg") && requested.size == 1)
                                        throw java.io.IOException("synthetic first request failure")
                                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    return DrawableResult(
                                        android.graphics.drawable.BitmapDrawable(
                                            context.resources,
                                            bitmap,
                                        ),
                                        false,
                                        DataSource.MEMORY,
                                    )
                                }
                            }
                        }
                    }
                )
            }
            .build()

    private fun syntheticJpeg(): ByteArray =
        java.io.ByteArrayOutputStream().use { output ->
            Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).apply {
                eraseColor(android.graphics.Color.rgb(60, 120, 180))
                compress(Bitmap.CompressFormat.JPEG, 90, output)
                recycle()
            }
            output.toByteArray()
        }

    private fun sampleStory() =
        Story(
            id = "home-layout-fixture",
            source = Source.HEYBOX,
            title = "长标题在窄屏和大字体下仍然有合理换行",
            excerpt = "没有封面时应收敛为可读的文字卡片，不保留大块空白。",
            body = "",
            author = "一位名字较长的真实作者",
            date = "刚刚发布",
            sections = listOf(ArticleLabel("section-1", "开放世界")),
        )
}
