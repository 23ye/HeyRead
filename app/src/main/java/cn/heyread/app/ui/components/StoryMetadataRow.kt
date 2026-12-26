package cn.heyread.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.heyread.app.data.model.ArticleLabel
import cn.heyread.app.data.model.Source
import cn.heyread.app.data.model.Story
import coil.compose.AsyncImage

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StoryMetadataRow(
  story: Story,
  noImages: Boolean,
  onOpenSection: ((ArticleLabel) -> Unit)?,
  modifier: Modifier = Modifier,
) {
  val author =
    if (story.source == Source.HEYBOX) story.author.ifBlank { "作者未公开" }
    else
      when (story.source) {
        Source.STEAM -> "Steam"
        Source.DEMO -> "演示"
        Source.HEYBOX -> story.author
      }
  FlowRow(
    modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("story-metadata-${story.id}"),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
  ) {
    MetadataAuthor(author, Modifier.align(Alignment.CenterVertically))
    if (story.date.isNotBlank()) {
      Text(
        story.date,
        Modifier.align(Alignment.CenterVertically).semantics {
          contentDescription = "时间：${story.date}"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    story.sections
      .distinctBy { if (it.id.isBlank()) "name:${it.name}" else "id:${it.id}" }
      .forEach { label -> CompactSectionLabel(label, noImages, onOpenSection) }
  }
}

@Composable
private fun MetadataAuthor(author: String, modifier: Modifier = Modifier) {
  Text(
    author,
    modifier.semantics { contentDescription = "作者：$author" },
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    style = MaterialTheme.typography.bodySmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
}

@Composable
private fun CompactSectionLabel(
  label: ArticleLabel,
  noImages: Boolean,
  onOpenSection: ((ArticleLabel) -> Unit)?,
) {
  var imageFailed by remember(label.imageUrl) { mutableStateOf(false) }
  val modifier =
    Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
      .then(
        if (label.id.isNotBlank() && onOpenSection != null)
          Modifier.clickable { onOpenSection(label) }
        else Modifier
      )
      .semantics { contentDescription = "分区：${label.name}" }
  Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Row(
      Modifier.background(
          MaterialTheme.colorScheme.onSurface.copy(alpha = if (cn.heyread.app.ui.theme.LocalMiuix.current) .04f else .055f),
          MaterialTheme.shapes.small,
        )
        .padding(horizontal = 6.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      val iconUrl =
        label.imageUrl?.takeIf { !noImages && !imageFailed && it.startsWith("https://", true) }
      if (iconUrl != null) {
        AsyncImage(
          model = iconUrl,
          contentDescription = null,
          modifier =
            Modifier.padding(horizontal = 2.dp).size(14.dp).clip(MaterialTheme.shapes.small),
          onError = { imageFailed = true },
        )
      } else {
        Icon(
          Icons.Filled.Star,
          contentDescription = null,
          modifier = Modifier.padding(horizontal = 2.dp).size(14.dp),
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Text(
        label.name,
        Modifier.padding(start = 2.dp),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = if (cn.heyread.app.ui.theme.LocalMiuix.current) MaterialTheme.typography.bodySmall else MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
