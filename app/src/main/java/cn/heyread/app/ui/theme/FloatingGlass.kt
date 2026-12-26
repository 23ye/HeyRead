package cn.heyread.app.ui.theme

import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

internal val LocalGlassEnabled = staticCompositionLocalOf { false }
internal val LocalBarGlass = compositionLocalOf<GlassSource?> { null }

internal class GlassSource(val layer: GraphicsLayer) {
  var origin: LayoutCoordinates? = null
}

@Composable
internal fun rememberGlassSource(visible: Boolean): GlassSource? {
  if (!visible || !LocalGlassEnabled.current || Build.VERSION.SDK_INT < 31 ||
    !LocalView.current.isHardwareAccelerated) return null
  val layer = rememberGraphicsLayer()
  return remember(layer) { GlassSource(layer) }
}

// Record only the sibling content, never the controls that sample it.
internal fun Modifier.glassSource(source: GlassSource?): Modifier {
  if (source == null) return this
  return onPlaced { source.origin = it }.drawWithContent {
    source.layer.record { this@drawWithContent.drawContent() }
    drawLayer(source.layer)
  }
}

@Composable
internal fun Modifier.glassBackground(source: GlassSource?, tint: Color): Modifier {
  if (source == null) return this
  val patch = rememberGraphicsLayer()
  val target = remember { mutableStateOf<LayoutCoordinates?>(null) }
  val density = androidx.compose.ui.platform.LocalDensity.current
  val blur = remember(density) {
    val radius = with(density) { 16.dp.toPx() }
    BlurEffect(radius, radius, TileMode.Clamp)
  }
  return onPlaced { target.value = it }.drawWithContent {
    val from = source.origin
    val to = target.value
    if (from != null && from.isAttached && to != null && to.isAttached && !source.layer.isReleased) {
      val pos = to.localPositionOf(from, Offset.Zero)
      patch.renderEffect = blur
      patch.record {
        translate(pos.x, pos.y) { drawLayer(source.layer) }
      }
      drawLayer(patch)
      drawRect(tint.copy(alpha = .72f))
    } else drawRect(tint)
    drawContent()
  }
}
