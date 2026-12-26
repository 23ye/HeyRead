package cn.heyread.app.ui.screens

import android.content.ClipboardManager
import cn.heyread.app.navigation.LocalOpenSharedLink
import cn.heyread.app.navigation.MAX_SHARED_TEXT
import cn.heyread.app.navigation.firstSharedLink
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val samples = linkedMapOf(
  "api.xiaoheihe.cn" to "/v3/bbs/app/api/web/share?link_id=123",
  "c.xiaoheihe.cn" to "/bbs/post_share?link_id=123",
  "www.xiaoheihe.cn" to "/bbs/post_share?link_id=123",
  "xiaoheihe.cn" to "/app/bbs/link/123",
)

private fun domainStates(context: Context): Map<String, String> {
  if (Build.VERSION.SDK_INT < 31) return emptyMap()
  val state = runCatching {
    context.getSystemService(DomainVerificationManager::class.java)
      ?.getDomainVerificationUserState(context.packageName)
  }.getOrNull() ?: return emptyMap()
  return samples.keys.associateWith { host ->
    if (!state.isLinkHandlingAllowed) "系统已关闭"
    else when (state.hostToStateMap[host]) {
      DomainVerificationUserState.DOMAIN_STATE_VERIFIED -> "已验证"
      DomainVerificationUserState.DOMAIN_STATE_SELECTED -> "已授权"
      DomainVerificationUserState.DOMAIN_STATE_NONE -> "未授权"
      else -> "无法读取"
    }
  }
}

@Suppress("DEPRECATION")
private fun handler(context: Context, url: String): String {
  val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
  val pm = context.packageManager
  return runCatching {
    val info = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
    when (info?.packageName) {
      null -> "未找到可见应用"
      context.packageName -> "盒阅可直接打开"
      "android" -> "需选择应用"
      else -> "交给 " + info.applicationInfo.loadLabel(pm)
    }
  }.getOrDefault("无法检测")
}

@Composable
internal fun LinkOpeningSettings() {
  val context = LocalContext.current
  val owner = LocalLifecycleOwner.current
  var epoch by remember { mutableIntStateOf(0) }
  var tested by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
  var states by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
  var results by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
  var error by remember { mutableStateOf(false) }
  DisposableEffect(owner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) epoch++
    }
    owner.lifecycle.addObserver(observer)
    onDispose { owner.lifecycle.removeObserver(observer) }
  }
  LaunchedEffect(epoch, tested) {
    states = withContext(Dispatchers.IO) { domainStates(context) }
    if (tested) results = withContext(Dispatchers.IO) {
      samples.mapValues { (host, path) -> handler(context, "https://" + host + path) }
    }
  }
  Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    SharedTextActions()
    Text("小黑盒链接", style = MaterialTheme.typography.titleMedium)
    Text("在系统中允许盒阅打开支持的链接，并选择需要的域名。返回此页后自动刷新。", style = MaterialTheme.typography.bodyMedium)
    Button(onClick = {
      val uri = Uri.fromParts("package", context.packageName, null)
      fun launch(action: String) = runCatching { context.startActivity(Intent(action, uri)) }.isSuccess
      error = !(Build.VERSION.SDK_INT >= 31 && launch(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS)) &&
        !launch(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("links-system")) { Text("前往系统设置") }
    if (error) Text("请从系统设置进入应用 → 盒阅 → 默认打开。", color = MaterialTheme.colorScheme.error)
    Card(Modifier.fillMaxWidth()) {
      samples.keys.forEachIndexed { index, host ->
        if (index > 0 && !cn.heyread.app.ui.theme.LocalMiuix.current) HorizontalDivider()
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(host, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(states[host] ?: "无法读取", color = MaterialTheme.colorScheme.primary)
          }
          results[host]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
      }
    }
    OutlinedButton(onClick = { results = emptyMap(); tested = true; epoch++ },
      modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("links-test")) {
      Text(if (tested) "重新测试" else "链接接管测试")
    }
    Text("测试只查询系统对示例链接的处理方式，不会联网。部分聊天应用可能仍使用内置浏览器。无法读取授权时，请以系统设置为准。",
      style = MaterialTheme.typography.bodySmall)
  }
}

@Composable
internal fun SharedTextActions() {
  val context = LocalContext.current
  val open = LocalOpenSharedLink.current
  var entering by remember { mutableStateOf(false) }
  var draft by remember { mutableStateOf("") }
  var message by remember { mutableStateOf<String?>(null) }
  fun submit(text: CharSequence?) {
    val link = firstSharedLink(text)
    if (link == null) {
      message = when {
        text == null || text.isEmpty() -> if (entering) "请输入链接" else "剪贴板中没有可读取的文字"
        text.length > MAX_SHARED_TEXT -> "文字过长，请只复制链接"
        else -> "未找到支持的小黑盒链接"
      }
      return
    }
    message = null
    entering = false
    draft = ""
    open(link)
  }
  Text("打开链接", style = MaterialTheme.typography.titleMedium)
  Text("支持帖子、用户、话题等链接。分享文案中有多个链接时打开第一条支持的链接。",
    style = MaterialTheme.typography.bodyMedium)
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    FilledTonalButton(onClick = { message = null; entering = true },
      modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("links-enter"),
      contentPadding = PaddingValues(8.dp)) { Text("手动输入") }
    FilledTonalButton(onClick = {
      val text = runCatching {
        context.getSystemService(ClipboardManager::class.java)?.primaryClip
          ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
      }.getOrNull()
      submit(text)
    }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("links-clipboard"),
      contentPadding = PaddingValues(8.dp)) { Text("从剪贴板打开") }
  }
  if (!entering) message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
  if (entering) {
    fun close() { entering = false; draft = ""; message = null }
    cn.heyread.app.ui.components.ReaderDialog(
      onDismissRequest = { close() },
      title = { Text("手动输入链接") },
      text = {
        Column {
          OutlinedTextField(
            value = draft,
            onValueChange = {
              if (it.length <= MAX_SHARED_TEXT) { draft = it; message = null }
              else message = "文字过长，请只复制链接"
            },
            label = { Text("链接或分享文案") },
            minLines = 3, maxLines = 6, isError = message != null,
            modifier = Modifier.fillMaxWidth().testTag("links-input"),
          )
          message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
      },
      confirmButton = { TextButton(onClick = { submit(draft) }, enabled = draft.isNotBlank(),
        modifier = Modifier.testTag("links-submit")) { Text("打开") } },
      dismissButton = { TextButton(onClick = { close() }) { Text("取消") } },
    )
  }
}
