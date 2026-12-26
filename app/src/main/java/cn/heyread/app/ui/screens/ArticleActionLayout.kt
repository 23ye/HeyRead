package cn.heyread.app.ui.screens

import cn.heyread.app.ui.theme.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.heyread.app.ui.components.LocalScrollEdges
import cn.heyread.app.ui.components.ScrollChromeState
import cn.heyread.app.ui.components.rememberChromeBarMotion
import cn.heyread.app.ui.motion.pageInputGate
import cn.heyread.app.viewmodel.PostSocialState

internal val ArticleActionsClearance = 72.dp

@Composable
internal fun ArticleActionLayout(
  modifier: Modifier,
  available: Boolean,
  floating: Boolean,
  chrome: ScrollChromeState,
  editing: Boolean,
  social: PostSocialState,
  signedIn: Boolean,
  onLike: () -> Unit,
  onComment: () -> Unit,
  onFavorite: () -> Unit,
  onLongFavorite: () -> Unit = {},
  content: @Composable ColumnScope.() -> Unit,
) {
  val canLike = !signedIn || (social.liked != null && !social.likeBusy)
  val canFavorite = !signedIn || (social.favorited != null && !social.favoriteBusy)
  val bottom = LocalScrollEdges.current.bottom
  val showPills = available && floating && !editing && WindowInsets.ime.getBottom(LocalDensity.current) == 0
  val glass = rememberGlassSource(showPills)
  Box(modifier.clipToBounds()) {
    Column(Modifier.fillMaxSize().glassSource(glass)) {
      content()
      if (available && !floating) {
        if (!cn.heyread.app.ui.theme.LocalMiuix.current) HorizontalDivider()
        Row(
          Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
          horizontalArrangement = Arrangement.SpaceEvenly,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TextButton(onClick = onLike, enabled = canLike, modifier = Modifier.weight(1f)) {
            Text("${if (social.liked == true) "♥" else "♡"} 喜欢${social.likeCount?.let { " · $it" } ?: ""}")
          }
          TextButton(onClick = onComment, modifier = Modifier.weight(1f)) {
            Text("评论${social.commentCount?.let { " · $it" } ?: ""}")
          }
          Box(Modifier.weight(1f).heightIn(min = 48.dp).combinedClickable(
            enabled = canFavorite, role = Role.Button, onLongClickLabel = "选择收藏夹",
            onLongClick = onLongFavorite, onClick = onFavorite,
          ), contentAlignment = Alignment.Center) {
            Text("${if (social.favorited == true) "★" else "☆"} 收藏")
          }
        }
      }
      if (available) social.error?.let {
        Text(
          it,
          color = MaterialTheme.colorScheme.error,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            .padding(bottom = if (floating) bottom + ArticleActionsClearance else 0.dp),
        )
      }
    }
    if (showPills) {
      val motion = key(chrome) { rememberChromeBarMotion(chrome.hideBottom, chrome.motionEnabled) }
      if (motion.occupiesSpace) {
        BoxWithConstraints(
          Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .graphicsLayer { translationY = size.height * motion.fraction }
            .pageInputGate(motion.acceptsInput)
            .padding(bottom = bottom + 12.dp, top = 8.dp),
        ) {
          val outer = if (maxWidth < 280.dp) 8.dp else 16.dp
          val compact = maxWidth < 258.dp
          val slot = ((maxWidth - outer * 2 - 76.dp) / 2).coerceIn(48.dp, 114.dp)
          Row(
            Modifier.fillMaxWidth().padding(horizontal = outer),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            ActionPill(glass, "like", "点赞", social.liked == true, canLike, social.likeCount, compact,
              Modifier.widthIn(max = slot), onLike)
            Spacer(Modifier.weight(1f))
            ActionPill(glass, "comment", "评论", false, !social.commentBusy, social.commentCount, compact,
              Modifier.widthIn(max = slot), onComment)
            Spacer(Modifier.width(8.dp))
            ActionPill(glass, "favorite", "收藏", social.favorited == true, canFavorite, null, true,
              Modifier.width(52.dp), onFavorite, onLongFavorite)
          }
        }
      }
    }
  }
}

@Composable
private fun ActionPill(
  glass: GlassSource?,
  id: String,
  label: String,
  active: Boolean,
  enabled: Boolean,
  count: Int?,
  compact: Boolean,
  modifier: Modifier,
  onClick: () -> Unit,
  onLongClick: (() -> Unit)? = null,
) {
  val colors = MaterialTheme.colorScheme
  val description = label + (count?.let { "，$it" } ?: "")
  val foreground = if (active) colors.onPrimary else colors.onSurface
  Surface(
    modifier = modifier.height(52.dp).combinedClickable(
      enabled = enabled, onClick = onClick, onLongClick = onLongClick,
      onLongClickLabel = if (onLongClick != null) "选择收藏夹" else null,
    ).widthIn(min = 52.dp).testTag("article-action-$id")
      .semantics {
        contentDescription = description
        role = Role.Button
        if (id != "comment") selected = active
      },
    shape = CircleShape,
    color = when {
      active -> colors.primary
      glass != null -> androidx.compose.ui.graphics.Color.Transparent
      else -> colors.surfaceContainerHigh
    },
    contentColor = foreground.copy(alpha = if (enabled) 1f else 0.42f),
    shadowElevation = 2.dp,
  ) {
    val showCount = !compact && count != null
    Row(
      Modifier.fillMaxHeight().glassBackground(if (active) null else glass, colors.surfaceContainerHigh)
        .padding(horizontal = if (showCount) 14.dp else 0.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      if (id == "like") {
        Icon(if (active) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null)
      } else {
        val ink = LocalContentColor.current
        Canvas(Modifier.size(24.dp)) {
          val u = size.width / 24f
          val path = Path().apply {
            if (id == "comment") {
              moveTo(3*u, 4*u); lineTo(21*u, 4*u); lineTo(21*u, 17*u)
              lineTo(10*u, 17*u); lineTo(5*u, 21*u); lineTo(5*u, 17*u); lineTo(3*u, 17*u)
            } else {
              moveTo(5*u, 3*u); lineTo(19*u, 3*u); lineTo(19*u, 21*u)
              lineTo(12*u, 17*u); lineTo(5*u, 21*u)
            }
            close()
          }
          drawPath(path, ink, style = if (active) Fill else Stroke(2*u, join = StrokeJoin.Round))
          if (id == "comment") {
            for (y in listOf(9f, 12f)) {
              drawLine(ink, androidx.compose.ui.geometry.Offset(7*u, y*u),
                androidx.compose.ui.geometry.Offset(17*u, y*u), 1.5f*u)
            }
          }
        }
      }
      if (showCount) {
        Spacer(Modifier.width(6.dp))
        Text(
          count.toString(), maxLines = 1, overflow = TextOverflow.Ellipsis,
          style = MaterialTheme.typography.titleSmall,
          modifier = Modifier.clearAndSetSemantics {},
        )
      }
    }
  }
}
