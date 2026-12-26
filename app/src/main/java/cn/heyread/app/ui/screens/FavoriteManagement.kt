package cn.heyread.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FavoriteBrowserControls(
  state: AccountUiState, account: AccountViewModel, selecting: Boolean, folderScroll: ScrollState,
) {
  var editing by remember(state.revision, state.cloudFolderId) { mutableStateOf<CloudFolder?>(null) }
  var adding by remember(state.revision, state.cloudFolderId) { mutableStateOf(false) }
  if (adding || editing != null) {
    FolderEditor(editing, onClose = { adding = false; editing = null }) { name ->
      account.updateFolder(editing, name)
      adding = false
      editing = null
    }
  }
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
    Row(Modifier.testTag("favorite-folders").horizontalScroll(folderScroll), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      FilterChip(selected = state.cloudFolderId == null, enabled = !selecting,
        onClick = { query = ""; account.selectAllCloudFavorites() }, label = { Text("所有收藏") })
      FilterChip(modifier = Modifier.testTag("favorite-cy"), selected = state.cloudFolderId == CY_SCOPE, enabled = !selecting,
        onClick = { query = ""; account.selectCloudFolder(CloudFolder(CY_SCOPE, "CY")) },
        label = { Text("CY") })
      state.folders.forEach { folder ->
        val active = folder.id == state.cloudFolderId
        Surface(
          shape = MaterialTheme.shapes.small,
          color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
          border = if (active) null else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          modifier = Modifier.testTag("folder-${folder.id}"),
        ) {
          Box(
            Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
              .semantics { selected = active }
              .combinedClickable(
                enabled = !selecting,
                onLongClickLabel = "管理收藏夹",
                onLongClick = if (folder.isDefault || state.favoriteScanning) null else ({ editing = folder }),
                onClick = { query = ""; account.selectCloudFolder(folder) },
              ).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
          ) { Text(folder.name, style = MaterialTheme.typography.labelLarge) }
        }
      }
      TextButton(enabled = !selecting && !state.favoriteScanning,
        modifier = Modifier.testTag("add-favorite-folder"), onClick = { adding = true }) {
        Text("＋ 新增收藏夹")
      }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      OutlinedTextField(
        enabled = !selecting,
        value = query, onValueChange = { query = it.take(120) },
        modifier = Modifier.fillMaxWidth().testTag("favorite-search"),
        singleLine = true, label = { Text("搜索 · " + current, maxLines = 1) },
        placeholder = { Text("标题、摘要或作者") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { search() }),
        trailingIcon = { TextButton(enabled = !selecting, onClick = { search() }) { Text("搜索") } },
      )
      Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        if (state.favoriteScanning) {
          Text("已查找 " + state.favoriteOffset + " 条")
          TextButton(onClick = account::stopFavoriteScan) { Text("停止") }
        } else if (state.favoritesHasMore && !state.cloudLoading && state.favoriteQuery.isBlank()) {
          TextButton(enabled = !selecting, onClick = { query = ""; account.searchFavorites("", readAll = true) }) { Text("加载全部") }
        }
        if (query.isNotEmpty() || state.favoriteQuery.isNotEmpty()) {
          TextButton(enabled = !selecting, onClick = { query = ""; account.searchFavorites("") }) { Text("清除搜索") }
        }
      }
      if (!selecting) state.favoriteNotice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    }
  }
}

@Composable
internal fun FavoriteSelectionBar(state: AccountUiState, account: AccountViewModel, eligible: Set<String>) {
  var picking by remember { mutableStateOf(false) }
  var confirming by remember { mutableStateOf(false) }
  var target by remember { mutableStateOf<CloudFolder?>(null) }
  val cy = state.cloudFolderId == CY_SCOPE
  val busy = state.favoriteBatchBusy || state.favoriteSelection.isEmpty()
  val count = state.favoriteSelection.size
  val folders = state.folders.filterNot { it.id == state.cloudFolderId }
  FavoriteFloatingTools(
    count = count,
    allSelected = state.favoriteSelection == eligible,
    busy = busy,
    canMove = folders.isNotEmpty(),
    cy = cy,
    notice = state.favoriteNotice ?: if (state.favoritesHasMore) "仅选已加载结果" else null,
    onSelectAll = { account.setFavoriteSelection(if (state.favoriteSelection == eligible) emptySet() else eligible) },
    onMove = { picking = true },
    onRemove = { target = null; confirming = true },
    onClose = { account.setFavoriteSelection(emptySet()) },
  )
  if (picking) cn.heyread.app.ui.components.ReaderDialog(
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
  if (confirming) {
    val heading = when {
      cy -> "取消 $count 条 CY？"
      target == null -> "取消收藏 $count 篇文章？"
      else -> "移动 $count 篇文章？"
    }
    val message = (if (cy) "只取消所选插眼，不删除评论或文章收藏。"
      else target?.let { "将所选文章移至小黑盒收藏夹「${it.name}」。" }
        ?: "将从小黑盒账号取消收藏，文章本身不会被删除。") + "逐条处理，失败时停止。"
    val action = if (cy) "确认取消 CY" else if (target == null) "确认取消收藏" else "确认移动"
    val dismiss = { confirming = false }
    val submit = { confirming = false; account.manageFavorites(target); Unit }
    if (cn.heyread.app.ui.theme.LocalMiuix.current) {
      androidx.compose.ui.window.Dialog(onDismissRequest = dismiss) {
        top.yukonga.miuix.kmp.basic.Card(
          cornerRadius = 28.dp, insideMargin = PaddingValues(20.dp),
        ) {
          Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(heading, style = MaterialTheme.typography.titleLarge)
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (target == null) {
              Button(onClick = submit, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text(action) }
            } else top.yukonga.miuix.kmp.basic.TextButton(action, submit, Modifier.fillMaxWidth(), enabled = !busy, minHeight = 48.dp)
            top.yukonga.miuix.kmp.basic.TextButton("返回", dismiss, Modifier.fillMaxWidth(), minHeight = 48.dp)
          }
        }
      }
    } else cn.heyread.app.ui.components.ReaderDialog(
      onDismissRequest = dismiss, title = { Text(heading) }, text = { Text(message) },
      confirmButton = { TextButton(enabled = !busy, onClick = submit) { Text(action) } },
      dismissButton = { TextButton(onClick = dismiss) { Text("返回") } },
    )
  }
}

@Composable
internal fun FavoriteCheckbox(
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
) {
  if (cn.heyread.app.ui.theme.LocalMiuix.current && cn.heyread.app.ui.motion.LocalMotionEnabled.current) {
    Box(modifier.size(48.dp).toggleable(checked, enabled, androidx.compose.ui.semantics.Role.Checkbox, onCheckedChange),
      contentAlignment = Alignment.Center) {
      top.yukonga.miuix.kmp.basic.Checkbox(checked, null, enabled = enabled)
    }
  } else Checkbox(checked, onCheckedChange, modifier, enabled)
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CyRecordCard(
  story: cn.heyread.app.data.model.Story,
  record: cn.heyread.app.data.model.CyRecord,
  noImages: Boolean,
  checked: Boolean? = null,
  toggle: (() -> Unit)? = null,
  open: () -> Unit,
) {
  val colors = MaterialTheme.colorScheme
  OutlinedCard(
    colors = CardDefaults.outlinedCardColors(
      containerColor = if (checked == true) colors.primaryContainer else colors.surface,
    ),
    modifier = Modifier.fillMaxWidth().testTag("cy-record-${record.commentId}")
      .semantics { selected = checked == true }
      .combinedClickable(
        onLongClickLabel = "多选 CY", onLongClick = toggle,
        onClick = { if (checked == null) open() else toggle?.invoke() },
      ),
  ) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = MaterialTheme.shapes.small, color = colors.primaryContainer) {
          Text(if (record.reply) "评论 CY" else "正文 CY",
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelLarge)
        }
        Text(story.date, Modifier.weight(1f).padding(start = 8.dp),
          style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
          if (checked != null) FavoriteCheckbox(checked, onCheckedChange = { toggle?.invoke() },
            enabled = toggle != null, modifier = Modifier.semantics { contentDescription = "选择 CY 记录" })
        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FavoriteFloatingTools(
  count: Int,
  allSelected: Boolean,
  busy: Boolean,
  canMove: Boolean,
  notice: String?,
  onSelectAll: () -> Unit,
  onMove: () -> Unit,
  onRemove: () -> Unit,
  onClose: () -> Unit,
  cy: Boolean = false,
) {
  val colors = MaterialTheme.colorScheme
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    if (notice != null) {
      Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerHigh) {
        Text(notice, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
      }
    }
    Surface(
      modifier = Modifier.testTag("favorite-floating-tools"),
      shape = if (cn.heyread.app.ui.theme.LocalMiuix.current) MaterialTheme.shapes.large else RoundedCornerShape(30.dp),
      color = if (cn.heyread.app.ui.theme.LocalMiuix.current) colors.surfaceContainerLow else colors.surfaceContainerHighest,
      contentColor = colors.onSurface,
      shadowElevation = 6.dp,
    ) {
      FlowRow(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
        Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
          Surface(shape = CircleShape, color = colors.primary, contentColor = colors.onPrimary) {
            Box(Modifier.sizeIn(minWidth = 36.dp, minHeight = 36.dp)
              .semantics { contentDescription = if (cy) "已选 $count 条 CY" else "已选 ${count} 篇" }, contentAlignment = Alignment.Center) {
              if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = colors.onPrimary, strokeWidth = 2.dp)
              else Text(count.toString(), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.titleSmall)
            }
          }
        }
        IconButton(onClick = onSelectAll, enabled = !busy) {
          Icon(Icons.Filled.CheckCircle, if (allSelected) "取消全选" else "全选已加载收藏",
            tint = if (allSelected && !busy) colors.primary else LocalContentColor.current)
        }
        if (!cy) IconButton(onClick = onMove, enabled = !busy && canMove) {
          val ink = LocalContentColor.current
          Canvas(Modifier.size(24.dp).semantics { contentDescription = "移动到收藏夹" }) {
            val u = size.width / 24f
            drawRoundRect(ink, Offset(2*u, 4*u), Size(9*u, 6*u), CornerRadius(2*u))
            drawRoundRect(ink, Offset(2*u, 6*u), Size(20*u, 14*u), CornerRadius(2*u))
          }
        }
        IconButton(onClick = onRemove, enabled = !busy) { Icon(Icons.Filled.Delete, if (cy) "取消 CY" else "取消收藏",
          tint = if (cn.heyread.app.ui.theme.LocalMiuix.current && !busy) colors.error else LocalContentColor.current) }
        IconButton(onClick = onClose, enabled = !busy) { Icon(Icons.Filled.Close, "退出多选") }
      }
    }
  }
}

@Composable
private fun FolderEditor(folder: CloudFolder?, onClose: () -> Unit, submit: (String?) -> Unit) {
  var name by remember(folder) { mutableStateOf(folder?.name.orEmpty()) }
  var deleting by remember(folder) { mutableStateOf(false) }
  cn.heyread.app.ui.components.ReaderDialog(
    onDismissRequest = onClose,
    title = { Text(when { deleting -> "删除收藏夹？"; folder == null -> "新增收藏夹"; else -> "管理收藏夹" }) },
    text = {
      if (deleting) Text("将从小黑盒账号删除「${folder?.name}」。夹内收藏可能受影响，请先移出需要保留的内容。")
      else Column {
        OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("收藏夹名称") })
        if (folder != null) TextButton(onClick = { deleting = true }) {
          Text("删除收藏夹", color = MaterialTheme.colorScheme.error)
        }
      }
    },
    confirmButton = {
      TextButton(
        enabled = deleting || (name.isNotBlank() && name.trim() != folder?.name),
        onClick = { submit(if (deleting) null else name.trim()) },
      ) { Text(when { deleting -> "确认删除"; folder == null -> "新增"; else -> "保存名称" }, color = if (deleting) MaterialTheme.colorScheme.error else LocalContentColor.current) }
    },
    dismissButton = { TextButton(onClick = { if (deleting) deleting = false else onClose() }) { Text("取消") } },
  )
}
