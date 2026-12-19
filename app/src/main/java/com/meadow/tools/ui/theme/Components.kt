/** Shared Material 3 Expressive UI building blocks used across the app. */

package com.meadow.tools.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import android.graphics.Picture
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.meadow.tools.data.ProviderLogoLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SegmentedListDefaults {
    val Gap: Dp = 2.dp
    val OuterCorner: Dp = 20.dp
    val InnerCorner: Dp = 4.dp
}

fun segmentedItemShape(index: Int, count: Int): Shape = when {
    count <= 1 -> RoundedCornerShape(SegmentedListDefaults.OuterCorner)
    index == 0 -> RoundedCornerShape(
        topStart = SegmentedListDefaults.OuterCorner,
        topEnd = SegmentedListDefaults.OuterCorner,
        bottomStart = SegmentedListDefaults.InnerCorner,
        bottomEnd = SegmentedListDefaults.InnerCorner
    )
    index == count - 1 -> RoundedCornerShape(
        topStart = SegmentedListDefaults.InnerCorner,
        topEnd = SegmentedListDefaults.InnerCorner,
        bottomStart = SegmentedListDefaults.OuterCorner,
        bottomEnd = SegmentedListDefaults.OuterCorner
    )
    else -> RoundedCornerShape(SegmentedListDefaults.InnerCorner)
}





data class ContractingCornerShape(
    val topStartRadius: Dp,
    val topEndRadius: Dp,
    val bottomStartRadius: Dp,
    val bottomEndRadius: Dp,
    val cornerScale: Float
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val scale = cornerScale.coerceIn(0f, 1f)
        fun radius(dp: Dp): CornerRadius {
            val px = with(density) { dp.toPx() } * scale
            return CornerRadius(px, px)
        }

        val (ts, te) = if (layoutDirection == LayoutDirection.Ltr) {
            topStartRadius to topEndRadius
        } else {
            topEndRadius to topStartRadius
        }
        val (bs, be) = if (layoutDirection == LayoutDirection.Ltr) {
            bottomStartRadius to bottomEndRadius
        } else {
            bottomEndRadius to bottomStartRadius
        }
        val rect = RoundRect(
            rect = Rect(Offset.Zero, size),
            topLeft = radius(ts),
            topRight = radius(te),
            bottomRight = radius(be),
            bottomLeft = radius(bs)
        )
        return Outline.Rounded(rect)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressivePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    colors: ButtonColors = ButtonDefaults.buttonColors()
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        colors = colors,
        modifier = modifier.heightIn(min = 56.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BackTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {}
) {
    // Material3 的 TopAppBar 默认会用 animateColorAsState 过渡容器色。
    // 主题切换时页面其它区域是瞬时变色，顶栏会因此慢半拍；以容器色为 key 重建顶栏，
    // 让内部动画从新颜色开始，深浅色切换保持同步。
    val colors = TopAppBarDefaults.topAppBarColors()
    key(colors.containerColor) {
        TopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                FilledTonalIconButton(
                    onClick = onBack,
                    shapes = IconButtonDefaults.shapes()
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                }
            },
            actions = { actions() },
            colors = colors,
            windowInsets = WindowInsets(0, 0, 0, 0),
            modifier = modifier
        )
    }
}

@Composable
fun SegmentedSettingsItem(
    title: String,
    modifier: Modifier = Modifier,
    index: Int = 0,
    count: Int = 1,
    icon: ImageVector? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    summary: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val cornerSpec = remember(index, count) {
        when {
            count <= 1 -> listOf(
                SegmentedListDefaults.OuterCorner, SegmentedListDefaults.OuterCorner,
                SegmentedListDefaults.OuterCorner, SegmentedListDefaults.OuterCorner
            )
            index == 0 -> listOf(
                SegmentedListDefaults.OuterCorner, SegmentedListDefaults.OuterCorner,
                SegmentedListDefaults.InnerCorner, SegmentedListDefaults.InnerCorner
            )
            index == count - 1 -> listOf(
                SegmentedListDefaults.InnerCorner, SegmentedListDefaults.InnerCorner,
                SegmentedListDefaults.OuterCorner, SegmentedListDefaults.OuterCorner
            )
            else -> listOf(
                SegmentedListDefaults.InnerCorner, SegmentedListDefaults.InnerCorner,
                SegmentedListDefaults.InnerCorner, SegmentedListDefaults.InnerCorner
            )
        }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressedCorner = 14.dp
    val animSpec = spring<Dp>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 350f)
    val ts by animateDpAsState(if (pressed) pressedCorner else cornerSpec[0], animSpec, label = "ts")
    val te by animateDpAsState(if (pressed) pressedCorner else cornerSpec[1], animSpec, label = "te")
    val be by animateDpAsState(if (pressed) pressedCorner else cornerSpec[2], animSpec, label = "be")
    val bs by animateDpAsState(if (pressed) pressedCorner else cornerSpec[3], animSpec, label = "bs")
    val shape = ContractingCornerShape(
        topStartRadius = ts,
        topEndRadius = te,
        bottomEndRadius = be,
        bottomStartRadius = bs,
        cornerScale = 1f
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier
                .clip(shape)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(
                            enabled = enabled,
                            interactionSource = interactionSource,
                            indication = LocalIndication.current,
                            onClick = onClick
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingContent != null || icon != null) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (enabled) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        leadingContent != null -> leadingContent()
                        icon != null -> Icon(
                            icon,
                            contentDescription = null,
                            tint = if (enabled) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.38f),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                )
                if (!summary.isNullOrBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing.invoke()
            }
        }
    }
}

data class ChoiceOption<T>(val value: T, val label: String, val weight: Float = 1f)






@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun <T> SingleChoiceRow(
    options: List<ChoiceOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (options.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        options.forEachIndexed { index, option ->
            ToggleButton(
                checked = option.value == selected,
                onCheckedChange = { checked -> if (checked) onSelect(option.value) },
                enabled = enabled,
                shapes = when {
                    options.size == 1 -> ToggleButtonDefaults.shapes()
                    index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    index == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.toggleButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier
                    .weight(option.weight.coerceAtLeast(0.01f))
                    .heightIn(min = 40.dp)
                    .semantics { role = Role.RadioButton }
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SmallExpressiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapes(),
        modifier = modifier
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

private class SvgPicturePainter(private val picture: Picture) : Painter() {
    override val intrinsicSize: Size get() = Size.Unspecified

    override fun DrawScope.onDraw() {
        if (picture.width <= 0 || picture.height <= 0) return
        val scaleX = size.width / picture.width
        val scaleY = size.height / picture.height
        drawIntoCanvas { canvas ->
            canvas.save()
            canvas.nativeCanvas.scale(scaleX, scaleY)
            canvas.nativeCanvas.drawPicture(picture)
            canvas.restore()
        }
    }
}

private val providerLogoPainters = java.util.concurrent.ConcurrentHashMap<String, Painter>()

@Composable
fun ProviderLogo(providerId: String, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    
    
    val cachedPainter = providerLogoPainters[providerId]
    var painter by remember(providerId) { mutableStateOf(cachedPainter) }
    var loading by remember(providerId) { mutableStateOf(cachedPainter == null) }
    LaunchedEffect(providerId) {
        if (painter == null) {
            loading = true
            val picture = ProviderLogoLoader.getPicture(context.applicationContext, providerId)
            painter = picture?.let { pic ->
                SvgPicturePainter(pic).also { providerLogoPainters[providerId] = it }
            }
            loading = false
        }
    }
    val bgShape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .clip(bgShape)
            .background(Color.White.copy(alpha = 0.9f), bgShape),
        contentAlignment = Alignment.Center
    ) {
        when {
            loading -> CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
            painter != null -> Image(
                painter = painter!!,
                contentDescription = null,
                modifier = Modifier.matchParentSize()
            )
            else -> Text(
                text = providerId.take(1).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF424242),
                fontWeight = FontWeight.Bold
            )
        }
    }
}
