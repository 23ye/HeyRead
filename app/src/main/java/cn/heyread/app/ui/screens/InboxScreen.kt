package cn.heyread.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.heyread.app.data.account.*
import cn.heyread.app.data.model.Source
import cn.heyread.app.data.model.Story
import cn.heyread.app.ui.components.LocalScrollEdges
import cn.heyread.app.ui.components.PageTopBar
import cn.heyread.app.ui.motion.pageInputGate
import cn.heyread.app.viewmodel.AccountUiState
import kotlinx.coroutines.CancellationException

@Composable
internal fun InboxScreen(
  state: AccountUiState,
  active: Boolean,
  load: suspend (InboxTab, Int, Long) -> InboxPage,
  onLogin: () -> Unit,
  onBack: () -> Unit,
  onOpen: (Story) -> Unit,
) {
  Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).pageInputGate(active)) {
    PageTopBar("我的消息", isRoot = false, onBack = onBack)
    when {
      state.loadingSession -> LinearProgressIndicator(Modifier.fillMaxWidth())
      state.session == null -> Column(
        Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text("登录后查看小黑盒消息", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onLogin) { Text("登录小黑盒") }
      }
      else -> key(state.revision, state.session.userId) {
        var tab by rememberSaveable { mutableStateOf(InboxTab.COMMENTS) }
        Row(
          Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          InboxTab.entries.forEach { item ->
            FilterChip(tab == item, { tab = item }, { Text(item.label) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("messages-${item.name}"))
          }
        }
        key(tab) { InboxList(tab, state.revision, active, load, onOpen) }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnScope.InboxList(
  tab: InboxTab,
  revision: Long,
  active: Boolean,
  load: suspend (InboxTab, Int, Long) -> InboxPage,
  onOpen: (Story) -> Unit,
) {
  // No message bodies in saved state. A cancelled page is resumed only when visible.
  var entries by remember { mutableStateOf(emptyList<InboxMessage>()) }
  var next by remember { mutableStateOf<Int?>(null) }
  var pending by remember { mutableStateOf<Int?>(0) }
  var failed by remember { mutableStateOf<Int?>(null) }
  val owner = LocalLifecycleOwner.current
  val list = rememberLazyListState()
  val request = pending
  LaunchedEffect(active, owner, request) {
    if (!active || request == null) return@LaunchedEffect
    owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      if (pending != request) return@repeatOnLifecycle
      try {
        val page = load(tab, request, revision)
        val before = if (request == 0) emptyList() else entries
        val combined = (before + page.entries).distinctBy { it.id }
        entries = combined
        next = page.nextOffset.takeIf { combined.size > before.size }
        failed = null
      } catch (cancel: CancellationException) {
        throw cancel
      } catch (_: Exception) {
        failed = request
      }
      pending = null
    }
  }
  fun requestPage(offset: Int) {
    if (pending == null) {
      failed = null
      pending = offset
    }
  }
  ReaderRefreshBox(
    state = rememberPullToRefreshState(), topInset = 0.dp, failed = failed != null,
    isRefreshing = pending == 0 && entries.isNotEmpty(), onRefresh = { requestPage(0) },
    modifier = Modifier.weight(1f).fillMaxWidth(),
  ) {
    LazyColumn(
      Modifier.fillMaxSize(), state = list,
      contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 16.dp + LocalScrollEdges.current.bottom),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Text("小黑盒 · ${tab.label}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
          TextButton({ requestPage(0) }, enabled = pending == null) { Text("刷新") }
        }
      }
      if (failed == 0) item { InboxRetry { requestPage(0) } }
      items(entries, key = { it.id }) { message ->
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
          containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        )) {
          Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(message.sender.ifBlank { tab.label }, style = MaterialTheme.typography.titleMedium)
            if (message.time.isNotBlank()) Text(message.time, style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (message.title.isNotBlank()) Text(message.title, style = MaterialTheme.typography.titleSmall)
            if (message.text.isNotBlank()) Text(message.text)
            if (message.context.isNotBlank()) Text(message.context, style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant)
            message.linkId?.let { id ->
              TextButton(onClick = {
                onOpen(Story(id, Source.HEYBOX, message.linkTitle.ifBlank { "小黑盒文章" }, "", "", "", ""))
              }) { Text(message.linkTitle.ifBlank { "查看原文" }) }
            }
          }
        }
      }
      item {
        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
          when {
            pending != null && (pending != 0 || entries.isEmpty()) -> CircularProgressIndicator()
            failed != null && failed != 0 -> InboxRetry { failed?.let { requestPage(it) } }
            failed == null && pending == null && entries.isEmpty() -> Text("暂无${tab.label}消息")
            next != null && failed == null && pending == null ->
              TextButton({ next?.let { requestPage(it) } }) { Text("加载更多") }
          }
        }
      }
    }
  }
}

@Composable
private fun InboxRetry(retry: () -> Unit) {
  Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Text("暂时无法读取消息，请稍后重试。", color = MaterialTheme.colorScheme.error)
    TextButton(retry) { Text("重试") }
  }
}
