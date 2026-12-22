package cn.heyread.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cn.heyread.app.data.account.CloudFolder
import cn.heyread.app.data.account.CY_SCOPE
import cn.heyread.app.viewmodel.AccountUiState
import cn.heyread.app.viewmodel.AccountViewModel

@Composable
internal fun FavoriteBrowserControls(state: AccountUiState, account: AccountViewModel, selecting: Boolean) {
  var query by rememberSaveable(state.revision, state.cloudFolderId, state.favoriteQuery) {
    mutableStateOf(state.favoriteQuery)
  }
  val keyboard = LocalSoftwareKeyboardController.current
  val current = if (state.cloudFolderId == CY_SCOPE) "CY" else state.folders.firstOrNull { it.id == state.cloudFolderId }?.name ?: "所有收藏"
  fun search() {
    keyboard?.hide()
    account.searchFavorites(query)
  }
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      FilterChip(selected = state.cloudFolderId == null, enabled = !selecting,
        onClick = { query = ""; account.selectAllCloudFavorites() }, label = { Text("所有收藏") })
      FilterChip(modifier = Modifier.testTag("favorite-cy"), selected = state.cloudFolderId == CY_SCOPE, enabled = !selecting,
        onClick = { query = ""; account.selectCloudFolder(CloudFolder(CY_SCOPE, "CY")) },
        label = { Text("CY") })
      state.folders.forEach { folder ->
        FilterChip(selected = folder.id == state.cloudFolderId, enabled = !selecting,
          onClick = { query = ""; account.selectCloudFolder(folder) }, label = { Text(folder.name) })
      }
    }
    if (!selecting) {
      OutlinedTextField(
        value = query, onValueChange = { query = it.take(120) },
        modifier = Modifier.fillMaxWidth().testTag("favorite-search"),
        singleLine = true, label = { Text("搜索 · " + current, maxLines = 1) },
        placeholder = { Text("标题、摘要或作者") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { search() }),
        trailingIcon = { TextButton(onClick = { search() }) { Text("搜索") } },
      )
      Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        if (state.favoriteScanning) {
          Text("已查找 " + state.favoriteOffset + " 条")
          TextButton(onClick = account::stopFavoriteScan) { Text("停止") }
        } else if (state.favoritesHasMore && !state.cloudLoading && state.favoriteQuery.isBlank()) {
          TextButton(onClick = { query = ""; account.searchFavorites("", readAll = true) }) { Text("加载全部") }
        }
        if (query.isNotEmpty() || state.favoriteQuery.isNotEmpty()) {
          TextButton(onClick = { query = ""; account.searchFavorites("") }) { Text("清除搜索") }
        }
      }
      state.favoriteNotice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    }
  }
}

@Composable
internal fun FavoriteSelectionBar(state: AccountUiState, account: AccountViewModel, eligible: Set<String>) {
  var picking by remember { mutableStateOf(false) }
  var confirming by remember { mutableStateOf(false) }
  var target by remember { mutableStateOf<CloudFolder?>(null) }
  val busy = state.favoriteBatchBusy
  val count = state.favoriteSelection.size
  val folders = state.folders.filterNot { it.id == state.cloudFolderId }
  Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      TextButton(enabled = !busy, onClick = { account.setFavoriteSelection(emptySet()) }) { Text("取消") }
      Text("已选 " + count + " 篇", Modifier.weight(1f))
      TextButton(enabled = !busy, onClick = {
        account.setFavoriteSelection(if (state.favoriteSelection == eligible) emptySet() else eligible)
      }) { Text(if (state.favoriteSelection == eligible) "取消全选" else "全选") }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
      TextButton(enabled = !busy && folders.isNotEmpty(), onClick = { picking = true }) { Text("移动到…") }
      TextButton(enabled = !busy, onClick = { target = null; confirming = true }) {
        Text("删除收藏", color = MaterialTheme.colorScheme.error)
      }
      if (state.favoritesHasMore) Text("仅选已加载结果", style = MaterialTheme.typography.labelSmall)
    }
    state.favoriteNotice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    HorizontalDivider()
  }
  if (picking) AlertDialog(
    onDismissRequest = { picking = false },
    title = { Text("移动到收藏夹") },
    text = {
      LazyColumn(Modifier.heightIn(max = 360.dp)) {
        items(folders, key = { it.id }) { folder ->
          TextButton(onClick = { target = folder; picking = false; confirming = true },
            modifier = Modifier.fillMaxWidth()) { Text(folder.name) }
        }
      }
    },
    confirmButton = { TextButton(onClick = { picking = false }) { Text("取消") } },
  )
  if (confirming) AlertDialog(
    onDismissRequest = { confirming = false },
    title = { Text(if (target == null) "取消收藏 " + count + " 篇文章？" else "移动 " + count + " 篇文章？") },
    text = { Text((target?.let { "将所选文章移至小黑盒收藏夹「" + it.name + "」。" }
      ?: "将从小黑盒账号取消收藏，文章本身不会被删除。") + "逐条处理，失败时停止。") },
    confirmButton = {
      TextButton(enabled = !busy, onClick = { confirming = false; account.manageFavorites(target) }) {
        Text(if (target == null) "确认取消收藏" else "确认移动")
      }
    },
    dismissButton = { TextButton(onClick = { confirming = false }) { Text("返回") } },
  )
}


@Composable
internal fun CyRecordCard(
  story: cn.heyread.app.data.model.Story,
  record: cn.heyread.app.data.model.CyRecord,
  noImages: Boolean,
  open: () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  OutlinedCard(onClick = open, modifier = Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = MaterialTheme.shapes.small, color = colors.primaryContainer) {
          Text(if (record.reply) "评论 CY" else "正文 CY",
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.weight(1f))
        Text(story.date, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
      }
      if (record.text.isNotBlank()) cn.heyread.app.ui.components.RichText(
        text = record.text, noImages = noImages, lineHeight = MaterialTheme.typography.bodyLarge.lineHeight,
      )
      if (record.reply) {
        val target = record.quotedAuthor.takeIf { it.isNotBlank() }?.plus("：").orEmpty() +
          record.quotedText.ifBlank { "原评论暂无文字" }
        cn.heyread.app.ui.components.RichText(text = target, noImages = noImages,
          color = colors.onSurfaceVariant, fontSize = MaterialTheme.typography.bodyMedium.fontSize)
      }
      Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainer) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          if (story.author.isNotBlank()) Text(story.author, style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant)
          cn.heyread.app.ui.components.RichText(text = story.title, noImages = noImages,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        }
      }
    }
  }
}
