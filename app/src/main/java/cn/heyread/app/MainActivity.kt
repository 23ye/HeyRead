package cn.heyread.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.navigation.compose.hiltViewModel
import cn.heyread.app.navigation.HeyReadNavigation
import cn.heyread.app.navigation.LinkViewModel
import cn.heyread.app.viewmodel.AppViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
  private var startupPreDrawGate: StartupPreDrawGate? = null

  private val links: LinkViewModel by viewModels()

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    acceptLink(intent)
  }

  private fun acceptLink(intent: Intent) {
    if (intent.action == Intent.ACTION_SEND && intent.type?.substringBefore(';') == "text/plain") {
      if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
      val text = runCatching {
        intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
          ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
      }.getOrNull()
      val url = cn.heyread.app.navigation.firstSharedLink(text)
      if (url != null) links.accept(url)
      else android.widget.Toast.makeText(this, "未找到支持的小黑盒链接，请分享链接或较短的文字", android.widget.Toast.LENGTH_LONG).show()
    } else if (intent.action == Intent.ACTION_VIEW) {
      links.accept(intent.dataString, fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0)
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    if (savedInstanceState == null) acceptLink(intent)
    enableEdgeToEdge()
    val gate = StartupPreDrawGate(window.decorView)
    startupPreDrawGate = gate
    setContent {
      val viewModel: AppViewModel = hiltViewModel()
      val ui by viewModel.state.collectAsStateWithLifecycle()
      StartupAppearanceContent(ui.startupAppearanceReady, gate) {
        HeyReadNavigation(viewModel)
      }
    }
  }

  override fun onDestroy() {
    startupPreDrawGate?.dispose()
    startupPreDrawGate = null
    super.onDestroy()
  }
}
