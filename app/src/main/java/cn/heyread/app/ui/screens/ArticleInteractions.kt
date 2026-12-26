package cn.heyread.app.ui.screens

import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import cn.heyread.app.data.account.CloudFolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun Modifier.articleDoubleTapLike(list: LazyListState, enabled: Boolean, story: Any?, revision: Any?, like: () -> Unit): Modifier {
  if (!enabled) return this
  return pointerInput(story, revision, list) {
    var last = 0L
    var point = Offset.Zero
    awaitEachGesture {
      // Children handle links, cards and media first. Never consume text selection or scrolling.
      val down = awaitFirstDown(requireUnconsumed = false)
      if (down.isConsumed || list.isScrollInProgress) {
        last = 0L
        return@awaitEachGesture
      }
      val pos = down.position
      val up = waitForUpOrCancellation()
      val config = viewConfiguration
      if (up == null || list.isScrollInProgress ||
        up.uptimeMillis - down.uptimeMillis >= config.longPressTimeoutMillis ||
        (up.position - pos).getDistance() > config.touchSlop) {
        last = 0L
      } else if (last != 0L && down.uptimeMillis - last in config.doubleTapMinTimeMillis..config.doubleTapTimeoutMillis &&
        (point - pos).getDistance() <= 40.dp.toPx()) {
        last = 0L
        like()
      } else {
        last = up.uptimeMillis
        point = pos
      }
    }
  }
}

@Composable
internal fun FolderPicker(saved: Boolean, load: suspend () -> List<CloudFolder>,
  create: suspend (String) -> CloudFolder, close: () -> Unit, select: (String) -> Unit) {
  var folders by remember { mutableStateOf<List<CloudFolder>?>(null) }
  var name by remember { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  var message by remember { mutableStateOf("") }
  val scope = rememberCoroutineScope()
  val list = rememberLazyListState()
  LaunchedEffect(saved) {
    if (!saved) try {
      folders = load()
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { message = "无法读取小黑盒收藏夹，请检查登录后重新打开" }
  }
  cn.heyread.app.ui.components.ReaderDialog(
    onDismissRequest = { if (!busy) close() },
    title = { Text("收藏到小黑盒") },
    text = {
      Column {
        val rows = folders
        when {
          saved -> Text("文章已收藏，暂不支持移动收藏。")
          rows == null -> if (message.isEmpty()) CircularProgressIndicator() else Text(message)
          else -> {
            OutlinedTextField(name, { name = it }, enabled = !busy, singleLine = true,
              label = { Text("新收藏夹名称") })
            TextButton(enabled = !busy && name.isNotBlank(), onClick = {
              busy = true
              scope.launch {
                try {
                  val folder = create(name.trim())
                  folders = listOf(folder) + rows.filterNot { it.id == folder.id }
                  name = ""
                  message = "已新建，请点选收藏夹保存文章"
                  list.scrollToItem(0)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "新建未确认，请重新打开列表核实" }
                finally { busy = false }
              }
            }) { Text(if (busy) "新建中…" else "新建收藏夹") }
            if (message.isNotEmpty()) Text(message)
            if (rows.isEmpty()) Text("暂无收藏夹")
            LazyColumn(Modifier.heightIn(max = 280.dp), state = list) {
              items(rows) { folder ->
                TextButton({ select(folder.id) }, Modifier.fillMaxWidth(), enabled = !busy) {
                  Text(folder.name)
                }
              }
            }
          }
        }
      }
    },
    confirmButton = { TextButton(close, enabled = !busy) { Text("关闭") } },
  )
}
