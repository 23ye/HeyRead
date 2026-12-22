package cn.heyread.app.navigation

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.heyread.app.ui.screens.LinkOpeningSettings
import cn.heyread.app.ui.theme.HeyReadTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SharedTextActionsTest {
  @get:Rule val compose = createComposeRule()

  @Test fun clipboardAndManualEntry() {
    val received = mutableListOf<String>()
    lateinit var clipboard: ClipboardManager
    compose.setContent {
      clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)!!
      HeyReadTheme("light", motionEnabled = false) {
        CompositionLocalProvider(LocalOpenSharedLink provides { url -> received.add(url); Unit }) {
          LinkOpeningSettings()
        }
      }
    }
    val url = "heybox://user?user_id=321"
    compose.runOnIdle {
      clipboard.setPrimaryClip(ClipData.newPlainText("test", "标题 $url"))
      assertEquals(0, received.size)
    }
    compose.onNodeWithTag("links-clipboard").performClick()
    compose.runOnIdle {
      assertEquals(listOf(url), received)
      clipboard.setPrimaryClip(ClipData.newPlainText("test", "unsupported"))
    }
    compose.onNodeWithTag("links-clipboard").performClick()
    compose.onNodeWithText("未找到支持的小黑盒链接").assertIsDisplayed()
    compose.onNodeWithTag("links-enter").performClick()
    compose.onNodeWithTag("links-input").performTextInput("invalid")
    compose.onNodeWithTag("links-submit").performClick()
    compose.onNodeWithText("未找到支持的小黑盒链接").assertIsDisplayed()
    val post = "https://www.xiaoheihe.cn/app/bbs/link/123"
    compose.onNodeWithTag("links-input").performTextReplacement("分享 $post")
    compose.onNodeWithTag("links-submit").performClick()
    compose.runOnIdle {
      assertEquals(listOf(url, post), received)
      if (android.os.Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip()
    }
  }
}
