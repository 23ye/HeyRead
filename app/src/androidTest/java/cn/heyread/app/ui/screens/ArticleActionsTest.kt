package cn.heyread.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import cn.heyread.app.ui.components.LocalScrollEdges
import cn.heyread.app.ui.components.ScrollChromeState
import cn.heyread.app.navigation.PaneEdges
import cn.heyread.app.ui.theme.HeyReadTheme
import cn.heyread.app.viewmodel.PostSocialState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ArticleActionsTest {
  @get:Rule val compose = createComposeRule()

  @Test
  fun groupedActionsHandleClicksAndRespectScrollingAndEditing() {
    val state = mutableStateOf(PostSocialState(liked = false, favorited = true, likeCount = 424, commentCount = 21))
    val editing = mutableStateOf(false)
    val floating = mutableStateOf(true)
    val chrome = ScrollChromeState(true, "both", false)
    val clicks = mutableListOf<String>()
    compose.setContent {
      HeyReadTheme("light", motionEnabled = false) {
        CompositionLocalProvider(LocalScrollEdges provides PaneEdges(bottom = 24.dp)) {
          ArticleActionLayout(
            modifier = Modifier.fillMaxSize(),
            available = true,
            floating = floating.value,
            chrome = chrome,
            editing = editing.value,
            social = state.value,
            signedIn = true,
            onLike = { clicks.add("like") },
            onComment = { clicks.add("comment") },
            onFavorite = { clicks.add("favorite") },
          ) { Spacer(Modifier.weight(1f)) }
        }
      }
    }
    val like = compose.onNodeWithTag("article-action-like")
    val comment = compose.onNodeWithTag("article-action-comment")
    val favorite = compose.onNodeWithTag("article-action-favorite")
    like.assertIsDisplayed().assertContentDescriptionEquals("点赞，424").performClick()
    comment.assertContentDescriptionEquals("评论，21").performClick()
    favorite.assertIsSelected().performClick()
    val root = compose.onRoot().getBoundsInRoot()
    val l = like.getBoundsInRoot()
    val c = comment.getBoundsInRoot()
    val f = favorite.getBoundsInRoot()
    check(l.right < c.left && c.right < f.left && root.bottom - f.bottom >= 35.dp)
    check(l.bottom - l.top >= 48.dp && f.right - f.left >= 48.dp)
    compose.runOnIdle {
      assertEquals(listOf("like", "comment", "favorite"), clicks)
      state.value = state.value.copy(liked = true, favoriteBusy = true)
      chrome.onUserScroll(-33f)
    }
    like.assertDoesNotExist()
    compose.runOnIdle { chrome.onUserScroll(13f) }
    like.assertIsSelected()
    favorite.assertIsNotEnabled()
    compose.runOnIdle { editing.value = true }
    comment.assertDoesNotExist()
    compose.runOnIdle {
      editing.value = false
      floating.value = false
    }
    like.assertDoesNotExist()
    compose.onNodeWithText("评论 · 21").assertIsDisplayed()
  }
}
