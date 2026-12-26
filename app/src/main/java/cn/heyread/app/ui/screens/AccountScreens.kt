package cn.heyread.app.ui.screens

import cn.heyread.app.ui.components.LocalScrollEdges
import cn.heyread.app.navigation.LocalFloatingBarInset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.nestedscroll.nestedScroll
import cn.heyread.app.ui.components.rememberScrollChromeConnection
import cn.heyread.app.ui.components.rememberScrollChromeState
import cn.heyread.app.ui.components.ScrollChromePage
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.heyread.app.data.model.ArticleLabel
import cn.heyread.app.data.model.ContentBlockingScope
import cn.heyread.app.data.model.HomeLayout
import cn.heyread.app.data.model.Story
import cn.heyread.app.data.model.libraryKey
import cn.heyread.app.ui.components.ContentBlockingNotice
import cn.heyread.app.ui.components.LocalPaneResizeEpoch
import cn.heyread.app.ui.components.PageTopBar
import cn.heyread.app.ui.components.rememberContentBlockingList
import cn.heyread.app.ui.motion.HomeLayoutPaginationGate
import cn.heyread.app.ui.motion.LocalMotionEnabled
import cn.heyread.app.ui.motion.LocalSharedCoverCoordinator
import cn.heyread.app.ui.motion.LocalSharedCoverEntryId
import cn.heyread.app.ui.motion.StaggeredCard
import cn.heyread.app.ui.motion.cancelSharedCoverOnScroll
import cn.heyread.app.ui.motion.pageInputGate
import cn.heyread.app.ui.motion.rememberFirstVisibleBatch
import cn.heyread.app.viewmodel.managementId
import cn.heyread.app.data.account.CY_SCOPE
import cn.heyread.app.viewmodel.AccountUiState
import cn.heyread.app.viewmodel.AccountViewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun LoginScreen(viewModel: AccountViewModel, onBack: () -> Unit, isCurrentPage: Boolean = true) {
  val state by viewModel.state.collectAsState()
  val secondsLeft by
    produceState(0L, state.challenge?.expiresAtMillis) {
      while (state.challenge != null) {
        value =
          ((state.challenge!!.expiresAtMillis - System.currentTimeMillis()).coerceAtLeast(0L) /
            1000L)
        delay(1_000L)
      }
      value = 0L
    }
  val lifecycleOwner = LocalLifecycleOwner.current
  val context = LocalContext.current

  LaunchedEffect(Unit) { viewModel.startQr() }
  DisposableEffect(lifecycleOwner, viewModel) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_START -> viewModel.resumeQr()
        Lifecycle.Event.ON_STOP -> viewModel.pauseQr()
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      viewModel.stopQr()
    }
  }

  Column(
    Modifier.fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .pageInputGate(isCurrentPage)
  ) {
    PageTopBar("登录小黑盒", isRoot = false, onBack = onBack)
    Column(
      Modifier.fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp, vertical = 16.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Spacer(Modifier.height(20.dp))
      Text(
        "扫码后阅读文章全文与评论",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
      )
      Text(
        "使用小黑盒官方 App 扫描并确认。无需把密码或 Cookie 提供给任何人。",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
      )
      Spacer(Modifier.height(24.dp))
      val qrBitmap = remember(state.challenge?.url) { state.challenge?.url?.let(::makeQrBitmap) }
      if (qrBitmap != null) {
        Image(
          bitmap = qrBitmap.asImageBitmap(),
          contentDescription = "小黑盒登录二维码",
          modifier = Modifier.size(256.dp).clip(RoundedCornerShape(18.dp)),
        )
        val shareLabel = "分享二维码图片"
        OutlinedButton(
          onClick = {
            runCatching {
              val folder = File(context.cacheDir, "shared_qr").apply { mkdirs() }
              val image = File(folder, "heybox-login.png")
              FileOutputStream(image).use { stream ->
                qrBitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
              }
              val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", image)
              val send =
                Intent(Intent.ACTION_SEND)
                  .setType("image/png")
                  .putExtra(Intent.EXTRA_STREAM, uri)
                  .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
              context.startActivity(Intent.createChooser(send, shareLabel))
            }
          },
          modifier = Modifier.padding(top = 12.dp),
        ) {
          Icon(Icons.Default.Share, null)
          Spacer(Modifier.width(8.dp))
          Text(shareLabel)
        }
      } else if (state.loadingQr) {
        Box(Modifier.size(256.dp), contentAlignment = Alignment.Center) {
          CircularProgressIndicator()
        }
      } else {
        Surface(
          modifier = Modifier.size(256.dp),
          shape = RoundedCornerShape(18.dp),
          color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
          Box(contentAlignment = Alignment.Center) {
            Text("二维码暂不可用", color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
      Text(
        state.message,
        modifier = Modifier.padding(top = 18.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (state.challenge != null && secondsLeft > 0L) {
        Text(
          "二维码剩余约 $secondsLeft 秒",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (state.session == null && !state.loadingQr) {
        Button(onClick = viewModel::startQr, modifier = Modifier.padding(top = 12.dp)) {
          Text("重新获取二维码")
        }
      }
      state.session?.let { session ->
        Text(
          session.nickname.ifBlank { "小黑盒用户" },
          modifier = Modifier.padding(top = 12.dp),
          fontWeight = FontWeight.SemiBold,
        )
        Text("账号 ID：${session.userId}", color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun AccountLibraryScreen(
  state: AccountUiState,
  account: AccountViewModel,
  onLogin: () -> Unit,
  onOpen: (Story) -> Unit,
  noImages: Boolean = false,
  homeLayout: HomeLayout = HomeLayout.A,
  onOpenSection: ((ArticleLabel) -> Unit)? = null,
  history: Boolean = false,
  isRoot: Boolean = !history,
  onBack: () -> Unit = {},
  isCurrentPage: Boolean = true,
  selectedStoryIdentity: String? = null,
  scrollChromeEnabled: Boolean = false,
) {
  var lastInitialLoadKey by rememberSaveable { mutableStateOf("") }
  val initialLoadKey = "${state.session?.userId.orEmpty()}:${state.revision}:$history"
  LaunchedEffect(initialLoadKey, isCurrentPage) {
    if (isCurrentPage && state.session != null && lastInitialLoadKey != initialLoadKey) {
      lastInitialLoadKey = initialLoadKey
      if (history) account.loadCloudHistory(0) else account.loadCloudFavorites()
    }
  }
  val title = if (history) "小黑盒浏览历史" else "收藏"
  val stories = if (history) state.cloudHistory else state.cloudFavorites
  val listState = rememberLazyListState()
  val storyIdsByListKey =
    remember(stories, history) {
      stories
        .filter { history && it.source == cn.heyread.app.data.model.Source.HEYBOX }
        .associate { "${it.source}:${it.id}" to it.id }
    }
  val lifecycleOwner = LocalLifecycleOwner.current
  LaunchedEffect(
    history,
    listState,
    lifecycleOwner,
    state.session?.userId,
    state.revision,
    state.cloudMode,
    state.cloudLoading,
    state.historyAuthorGeneration,
    isCurrentPage,
    storyIdsByListKey,
  ) {
    if (
      !history ||
        !isCurrentPage ||
        state.session == null ||
        state.cloudMode != "history" ||
        state.cloudLoading
    )
      return@LaunchedEffect
    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      snapshotFlow {
          val visibleKeys =
            listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }.toSet()
          visibleKeys.mapNotNull(storyIdsByListKey::get).toSet()
        }
        .distinctUntilChanged()
        .collectLatest { storyIds ->
          if (account.state.value.historyAuthorGeneration == state.historyAuthorGeneration)
            account.resolveHistoryAuthors(storyIds)
        }
    }
  }
  cancelSharedCoverOnScroll(
    listState,
    LocalSharedCoverEntryId.current,
    LocalSharedCoverCoordinator.current,
  )
  val motion = LocalMotionEnabled.current
  val listIdentity =
    "account:${state.session?.userId.orEmpty()}:${if (history) "history" else state.cloudFolderId.orEmpty()}"
  val blocking =
    rememberContentBlockingList(
      raw = stories,
      scope = if (history) ContentBlockingScope.HISTORY else ContentBlockingScope.FAVORITES,
      identity = listIdentity,
      isCurrentPage = isCurrentPage,
      listState = listState,
    )
  val selecting = !history && (state.favoriteSelection.isNotEmpty() || state.favoriteBatchBusy)
  val folderScroll = rememberScrollState()
  val cy = state.cloudFolderId == CY_SCOPE
  val eligible = remember(blocking.items, history, cy) {
    if (history) emptySet() else blocking.items.mapNotNull { it.managementId(cy) }.toSet()
  }
  fun toggleFavorite(story: Story) {
    val id = story.managementId(cy) ?: return
    if (id !in eligible || state.favoriteBatchBusy) return
    val ids = state.favoriteSelection
    account.setFavoriteSelection(if (id in ids) ids - id else ids + id)
  }
  androidx.activity.compose.BackHandler(enabled = selecting && isCurrentPage) {
    if (!state.favoriteBatchBusy) account.setFavoriteSelection(emptySet())
  }
  LaunchedEffect(state.favoriteQuery, history) {
    if (!history && isCurrentPage && (state.cloudFavorites.isEmpty() || state.cloudLoading))
      listState.scrollToItem(0)
  }
  val storyKeys =
    remember(blocking.items) { blocking.items.map { it.libraryKey }.toSet() }
  val firstBatch = rememberFirstVisibleBatch(listIdentity, listState, storyKeys, motion)
  val paneResizeEpoch = LocalPaneResizeEpoch.current
  val layoutGateSaver =
    listSaver<HomeLayoutPaginationGate, String>(
      save = { listOf(it.observedLayout.name, it.suppressAutoPagination.toString()) },
      restore = {
        HomeLayoutPaginationGate(HomeLayout.valueOf(it[0]), it[1].toBooleanStrictOrNull() ?: false)
      },
    )
  var historyLayoutGate by
    rememberSaveable(listIdentity, stateSaver = layoutGateSaver) {
      mutableStateOf(HomeLayoutPaginationGate(homeLayout))
    }
  LaunchedEffect(homeLayout, history) {
    if (history) historyLayoutGate = historyLayoutGate.observeLayout(homeLayout)
  }
  var resizePaginationSuppressed by rememberSaveable(listIdentity) { mutableStateOf(false) }
  LaunchedEffect(paneResizeEpoch, history) {
    if (paneResizeEpoch > 0) {
      resizePaginationSuppressed = true
      if (history) historyLayoutGate = historyLayoutGate.suppressForPaneResize()
    }
  }
  LaunchedEffect(listState) {
    listState.interactionSource.interactions.collect { interaction ->
      if (interaction is DragInteraction.Start) {
        resizePaginationSuppressed = false
        historyLayoutGate = historyLayoutGate.copy(observedLayout = homeLayout).userScrolled()
      }
    }
  }
  val animatedKeys =
    rememberSaveable(
      listIdentity,
      saver = listSaver({ it.toList() }, { it.toMutableStateList() }),
    ) {
      mutableStateListOf<String>()
    }
  val hasMore = if (history) state.historyHasMore else state.favoritesHasMore && !selecting
  val allowAutoLoad = history || (state.favoriteQuery.isEmpty() && state.favoriteNotice == null)

  LaunchedEffect(
    listState,
    stories.size,
    allowAutoLoad,
    hasMore,
    state.cloudLoading,
    state.cloudError,
    blocking.canAutoPaginate,
    isCurrentPage,
    if (history) homeLayout else null,
    history,
    if (history) historyLayoutGate.observedLayout else null,
    if (history) historyLayoutGate.suppressAutoPagination else null,
  ) {
    snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
      .collect { last ->
        if (
          isCurrentPage && allowAutoLoad &&
            !resizePaginationSuppressed &&
            (!history ||
              (historyLayoutGate.observedLayout == homeLayout &&
                !historyLayoutGate.suppressAutoPagination)) &&
            state.session != null &&
            stories.isNotEmpty() &&
            hasMore &&
            blocking.canAutoPaginate &&
            !state.cloudLoading &&
            state.cloudError == null &&
            listState.layoutInfo.totalItemsCount - last <= 3
        )
          account.loadMoreCloud()
      }
  }
  val chrome = rememberScrollChromeState(
    scrollChromeEnabled && !selecting && state.session != null && blocking.items.isNotEmpty(),
    "top", motion, listIdentity,
  )
  val chromeConnection = rememberScrollChromeConnection(
    chrome, listState, isCurrentPage, state.cloudRefreshing,
  )
  ScrollChromePage(
    chrome = chrome,
    modifier = Modifier.fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .pageInputGate(isCurrentPage),
    topBar = {
      PageTopBar(title, isRoot = isRoot, onBack = {
        if (!selecting) onBack()
        else if (!state.favoriteBatchBusy) account.setFavoriteSelection(emptySet())
      })
    },
  ) { topOverlayHeight ->
    val pullState = rememberPullToRefreshState()
    ReaderRefreshBox(
      isRefreshing = state.cloudRefreshing,
      state = pullState,
      failed = state.cloudError != null, topInset = topOverlayHeight,
      onRefresh = {
        chrome.show()
        if (!selecting && !state.favoriteScanning) account.refreshCloud()
      },
      modifier = Modifier.weight(1f),
    ) {
      val density = LocalDensity.current
      val bottom = LocalScrollEdges.current.bottom + LocalFloatingBarInset.current
      var toolbarHeight by remember { mutableIntStateOf(0) }
      val clearance = if (selecting) with(density) { toolbarHeight.toDp() } else 0.dp
      LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().nestedScroll(chromeConnection).testTag("account-library-list"),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = topOverlayHeight + 24.dp, bottom = 24.dp + bottom + clearance),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (blocking.loading || blocking.error != null || blocking.matchedCount > 0) {
          item(key = "account-library-content-blocking-notice") { ContentBlockingNotice(blocking) }
        }
        if (state.session == null) {
          item {
            Text(
              "登录后读取小黑盒账号${if (history) "浏览历史" else "收藏夹"}。",
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          item { Button(onClick = onLogin) { Text("登录小黑盒") } }
        } else {
          if (!history) item(key = "favorite-controls") {
            FavoriteBrowserControls(state, account, selecting || state.folderBusy, folderScroll)
          }
          item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(
                if (history) "来自小黑盒账号" else if (state.favoriteQuery.isNotEmpty())
                  "「" + state.favoriteQuery + "」匹配 " + stories.size + " 篇 · 小黑盒收藏"
                else if (state.cloudFolderId == cn.heyread.app.data.account.CY_SCOPE) "小黑盒 CY · 长按记录可多选取消插眼"
                else "小黑盒收藏 · 长按文章可多选",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              if (history && state.historyAuthorErrorIds.isNotEmpty())
                Text("部分作者资料暂不可用，下拉刷新重试。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
          state.cloudError?.let { error ->
            item {
              Text(error, color = MaterialTheme.colorScheme.error)
              TextButton(onClick = account::refreshCloud) { Text("重试") }
            }
          }
          if (state.cloudLoading && stories.isEmpty())
            item { CircularProgressIndicator(Modifier.padding(24.dp)) }
          if (!state.cloudLoading && state.cloudError == null && stories.isEmpty())
            item {
              Text(
                if (history) "账号历史为空。" else if (state.favoriteQuery.isNotBlank())
                  "当前分类未找到匹配的文章。" else if (state.cloudFolderId == cn.heyread.app.data.account.CY_SCOPE) "暂无插眼记录。" else "这个收藏夹还没有内容。",
                modifier = Modifier.padding(vertical = 20.dp),
              )
            }
          itemsIndexed(blocking.items, key = { _, story -> story.libraryKey }) {
            index,
            story ->
            StaggeredCard(story.libraryKey, firstBatch, animatedKeys, motion) {
              if (story.cyRecord != null) {
                val id = story.managementId(true)
                CyRecordCard(
                  story, story.cyRecord, noImages,
                  checked = if (selecting) id in state.favoriteSelection else null,
                  toggle = if (id in eligible && !state.favoriteBatchBusy && !state.favoriteScanning)
                    ({ toggleFavorite(story) }) else null,
                ) { onOpen(story.copy(cyRecord = null)) }
                return@StaggeredCard
              }
              val displayStory =
                when {
                  history && story.id in state.historyAuthorLoadingIds ->
                    story.copy(author = "作者资料加载中…")
                  history && story.id in state.historyAuthorErrorIds ->
                    story.copy(author = "作者资料暂不可用")
                  else -> story
                }
              HomeStoryCard(
                story = displayStory,
                layout = homeLayout,
                featured = index == 0,
                noImages = noImages,
                onOpen = { if (selecting) toggleFavorite(story) else if (!state.favoriteBatchBusy) onOpen(story) },
                onOpenSection = if (selecting) null else onOpenSection,
                selected = if (selecting) story.id in state.favoriteSelection
                  else "${story.source}:${story.id}" == selectedStoryIdentity,
                onManageFavorite = if (history) null else ({ toggleFavorite(story) }),
                favoriteChecked = if (selecting) story.id in state.favoriteSelection else null,
                favoriteEnabled = !state.favoriteBatchBusy && story.id in eligible,
              )
            }
          }
          if (hasMore && (stories.isNotEmpty() || !history && !state.cloudLoading && state.cloudError == null))
            item {
              if (state.cloudAppending || state.favoriteScanning && !history)
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
              else
                TextButton(
                  onClick = {
                    resizePaginationSuppressed = false
                    historyLayoutGate =
                      historyLayoutGate.copy(observedLayout = homeLayout).userScrolled()
                    blocking.beforeManualLoad()
                    account.loadMoreCloud()
                  }
                ) {
                  Text("加载更多")
                }
            }
        }
      }
      val animateTools = cn.heyread.app.ui.theme.LocalMiuix.current &&
        cn.heyread.app.ui.motion.LocalMotionEnabled.current
      androidx.compose.animation.AnimatedVisibility(
        visible = selecting,
        modifier = Modifier.align(Alignment.BottomStart),
        enter = if (animateTools) androidx.compose.animation.fadeIn() +
          androidx.compose.animation.slideInVertically { it / 2 } else androidx.compose.animation.EnterTransition.None,
        exit = if (animateTools) androidx.compose.animation.fadeOut() +
          androidx.compose.animation.slideOutVertically { it / 2 } else androidx.compose.animation.ExitTransition.None,
      ) {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = bottom + 12.dp)
          .onSizeChanged { toolbarHeight = it.height }) {
          FavoriteSelectionBar(state, account, eligible)
        }
      }
    }
  }
}

private fun makeQrBitmap(content: String): android.graphics.Bitmap? =
  runCatching {
      val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 512, 512)
      android.graphics.Bitmap.createBitmap(
          matrix.width,
          matrix.height,
          android.graphics.Bitmap.Config.ARGB_8888,
        )
        .apply {
          for (x in 0 until matrix.width) for (y in 0 until matrix.height) {
            setPixel(
              x,
              y,
              if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE,
            )
          }
        }
    }
    .getOrNull()
