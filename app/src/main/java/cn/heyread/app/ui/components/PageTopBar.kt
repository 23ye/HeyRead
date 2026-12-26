package cn.heyread.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import cn.heyread.app.ui.motion.LocalMotionEnabled
import cn.heyread.app.ui.motion.MotionTokens
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun PageTopBar(
    title: String,
    isRoot: Boolean,
    onBack: () -> Unit,
    scrolled: Boolean = false,
    actions: @Composable () -> Unit = {},
) {
    val largeText = LocalDensity.current.fontScale >= 1.4f
    val miuix = cn.heyread.app.ui.theme.LocalMiuix.current
    val collapsible = miuix && isRoot && !largeText
    val titleStyle = when {
        collapsible -> MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.SemiBold)
        largeText -> MaterialTheme.typography.titleMedium
        else -> MaterialTheme.typography.titleLarge
    }
    val titleMotion = if (collapsible) {
        val target = if (scrolled) 1f else 0f
        val progress = if (LocalMotionEnabled.current) {
            androidx.compose.animation.core.animateFloatAsState(
                target, androidx.compose.animation.core.tween(MotionTokens.CHILD_FADE, easing = MotionTokens.STANDARD),
                label = "miuix-title-collapse",
            )
        } else null
        val anchor = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else 0f
        Modifier.graphicsLayer {
            val fraction = progress?.value ?: target
            transformOrigin = TransformOrigin(anchor, .5f)
            scaleX = 1f - .31f * fraction
            scaleY = scaleX
            translationY = 4.dp.toPx() * (1f - fraction)
        }
    } else Modifier
    val barHeight = if (largeText) with(LocalDensity.current) {
        titleStyle.lineHeight.toDp() * 2 + 16.dp
    } else if (collapsible) 72.dp else 64.dp
    val divider = MaterialTheme.colorScheme.outlineVariant
    TopAppBar(
        expandedHeight = barHeight,
        modifier = Modifier.height(barHeight).testTag("page-top-bar").drawWithContent {
            drawContent()
            if (scrolled && !miuix) drawLine(divider, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f))
        },
        windowInsets = WindowInsets(0, 0, 0, 0),
        title = {
            Box(
                Modifier.fillMaxHeight().testTag("page-title-slot"),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    title,
                    style = titleStyle,
                    maxLines = if (largeText) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = titleMotion.testTag("page-title"),
                )
            }
        },
        navigationIcon = {
            if (!miuix || !isRoot) Box(Modifier.width(48.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                if (isRoot) {
                    Surface(
                        modifier = Modifier.size(if (largeText) 42.dp else 30.dp).testTag("page-brand"),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("盒", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp).testTag("page-back"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            }
        },
        actions = {
            Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                Row(
                    Modifier.fillMaxHeight(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actions()
                }
            }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
    )
}
