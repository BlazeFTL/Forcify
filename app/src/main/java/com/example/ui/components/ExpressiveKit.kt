package com.example.ui.components

import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Points of a cookie shape: a circle whose radius ripples with [lobes] bumps. */
private fun cookiePath(cx: Float, cy: Float, radius: Float, lobesA: Int, depthA: Float, lobesB: Int, depthB: Float, mix: Float): Path {
    val path = Path()
    val steps = 160
    for (i in 0..steps) {
        val t = (i.toFloat() / steps) * (2f * PI.toFloat())
        val ripple = depthA * (1f - mix) * cos(lobesA * t) + depthB * mix * cos(lobesB * t)
        val r = radius * (1f + ripple)
        val x = cx + r * cos(t)
        val y = cy + r * sin(t)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

/**
 * Loading indicator in the Material 3 Expressive style: a cookie shape that keeps morphing between
 * a 6 and a 9 lobed outline while it turns. Drawn by hand, so it needs no experimental Material API.
 */
@Composable
fun ExpressiveLoader(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    color: Color = MaterialTheme.colorScheme.primary
) {
    val transition = rememberInfiniteTransition(label = "loader")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 3200, easing = LinearEasing)),
        label = "loaderRotation"
    )
    val mix by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "loaderMorph"
    )
    Canvas(modifier = modifier.size(size)) {
        val radius = this.size.minDimension / 2f / 1.18f
        val path = cookiePath(
            cx = this.size.width / 2f,
            cy = this.size.height / 2f,
            radius = radius,
            lobesA = 6, depthA = 0.09f,
            lobesB = 9, depthB = 0.16f,
            mix = mix
        )
        rotate(degrees = rotation) {
            drawPath(path = path, color = color)
        }
    }
}

/** Wavy progress bar. Pass null for an indeterminate wave. */
@Composable
fun ExpressiveProgress(
    progress: Float?,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.primaryContainer
) {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * PI.toFloat(),
        animationSpec = infiniteRepeatable(tween(durationMillis = 1400, easing = LinearEasing)),
        label = "wavePhase"
    )
    val shown = progress?.coerceIn(0f, 1f)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(16.dp)
    ) {
        val width = this.size.width
        val midY = this.size.height / 2f
        val strokeWidth = 4.dp.toPx()
        val amplitude = this.size.height * 0.26f
        val wavelength = 28.dp.toPx()
        val endX = if (shown == null) width else width * shown

        if (endX > 0f) {
            val wave = Path()
            var x = 0f
            wave.moveTo(0f, midY + amplitude * sin(-phase))
            while (x < endX) {
                x = (x + 3f).coerceAtMost(endX)
                val y = midY + amplitude * sin(2f * PI.toFloat() * x / wavelength - phase)
                wave.lineTo(x, y)
            }
            drawPath(
                path = wave,
                color = color,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
        if (shown != null && endX < width) {
            drawLine(
                color = trackColor,
                start = Offset(endX + strokeWidth, midY),
                end = Offset(width, midY),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
        }
    }
}

/** The "zZ" sleep mark Greenify uses for hibernation. */
@Composable
fun ZzGlyph(color: Color, modifier: Modifier = Modifier, size: TextUnit = 20.sp) {
    Text(
        text = "zZ",
        modifier = modifier,
        color = color,
        fontSize = size,
        fontWeight = FontWeight.ExtraBold,
        fontStyle = FontStyle.Italic
    )
}

/**
 * Corner radii for items of a connected list: big on the outside, small between neighbours.
 * [expanded] rounds every corner, used for selected rows.
 */
@Composable
fun rememberGroupedShape(
    index: Int,
    count: Int,
    expanded: Boolean = false,
    outer: Dp = 26.dp,
    inner: Dp = 6.dp
): RoundedCornerShape {
    val spec = spring<Dp>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
    val top by animateDpAsState(if (index == 0 || expanded) outer else inner, spec, label = "cornerTop")
    val bottom by animateDpAsState(if (index == count - 1 || expanded) outer else inner, spec, label = "cornerBottom")
    return RoundedCornerShape(
        topStart = top.coerceAtLeast(0.dp),
        topEnd = top.coerceAtLeast(0.dp),
        bottomStart = bottom.coerceAtLeast(0.dp),
        bottomEnd = bottom.coerceAtLeast(0.dp)
    )
}

/** Static version for places where animation is not needed. */
fun groupedShape(index: Int, count: Int, outer: Dp = 26.dp, inner: Dp = 6.dp): RoundedCornerShape {
    val top = if (index == 0) outer else inner
    val bottom = if (index == count - 1) outer else inner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

enum class BadgeShape { COOKIE, SUNNY, CLOVER, BURST }

/** A circle with a rippling edge. Gives the expressive "cookie" and "flower" outlines. */
private class ScallopShape(private val lobes: Int, private val depth: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = minOf(cx, cy) / (1f + depth)
        val path = Path()
        val steps = 180
        for (i in 0..steps) {
            val t = (i.toFloat() / steps) * (2f * PI.toFloat())
            val r = radius * (1f + depth * cos(lobes * t))
            val x = cx + r * cos(t)
            val y = cy + r * sin(t)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

private val CookieShape: Shape = ScallopShape(lobes = 9, depth = 0.06f)
private val SunnyShape: Shape = ScallopShape(lobes = 8, depth = 0.10f)
private val CloverShape: Shape = ScallopShape(lobes = 4, depth = 0.14f)
private val BurstShape: Shape = ScallopShape(lobes = 12, depth = 0.07f)

fun badgeShape(kind: BadgeShape): Shape = when (kind) {
    BadgeShape.COOKIE -> CookieShape
    BadgeShape.SUNNY -> SunnyShape
    BadgeShape.CLOVER -> CloverShape
    BadgeShape.BURST -> BurstShape
}

/** Icon inside an expressive polygon. */
@Composable
fun ShapeBadge(
    icon: ImageVector,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    kind: BadgeShape = BadgeShape.COOKIE
) {
    val shape = badgeShape(kind)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(container),
        contentAlignment = Alignment.Center
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = content, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun TonalPill(
    text: String,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(container)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, tint = content, modifier = Modifier.size(13.dp))
            Spacer(modifier = Modifier.width(4.dp))
        }
        Text(
            text = text,
            color = content,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Round check indicator that pops when selected. Replaces tick boxes. */
@Composable
fun SelectionDot(selected: Boolean, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    val fill by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        label = "dotFill"
    )
    val stroke by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        label = "dotStroke"
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(fill)
            .border(2.dp, stroke, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = selected,
            enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(),
            exit = scaleOut() + fadeOut()
        ) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(size * 0.66f)
            )
        }
    }
}

/** Small capital-free section title, with an optional note on the right. */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    trailingColor: Color = MaterialTheme.colorScheme.primary
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (trailing != null) {
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                color = trailingColor,
                maxLines = 1
            )
        }
    }
}

/**
 * Search field in the app style: white rounded card, cookie search badge, round clear button.
 * The card tints and gets a blue ring while typing. [inputModifier] goes on the text input itself.
 */
@Composable
fun ExpressiveSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    inputModifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ownRequester = remember { FocusRequester() }
    val shape = RoundedCornerShape(28.dp)
    val container by animateColorAsState(
        if (focused) scheme.primaryContainer.copy(alpha = 0.4f) else scheme.surfaceContainerLowest,
        label = "searchContainer"
    )
    val ring by animateColorAsState(
        if (focused) scheme.primary else scheme.outlineVariant.copy(alpha = 0.6f),
        label = "searchRing"
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(container)
            .border(width = if (focused) 2.dp else 1.dp, color = ring, shape = shape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                try {
                    ownRequester.requestFocus()
                } catch (e: Exception) {
                    // Field not attached yet
                }
            }
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ShapeBadge(
            icon = Icons.Rounded.Search,
            container = if (focused) scheme.primary else scheme.primaryContainer,
            content = if (focused) scheme.onPrimary else scheme.onPrimaryContainer,
            size = 40.dp,
            kind = BadgeShape.COOKIE
        )
        Spacer(modifier = Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 40.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = inputModifier
                    .focusRequester(ownRequester)
                    .fillMaxWidth(),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                interactionSource = interaction
            )
        }
        AnimatedVisibility(visible = value.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(scheme.surfaceContainerHigh)
                    .clickable { onValueChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Clear",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** Round tonal icon button. Replaces the plain outlined icon buttons in headers. */
@Composable
fun ExpressiveIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(container)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = content,
            modifier = Modifier.size(22.dp)
        )
    }
}

/** Switch with a check mark in the thumb. */
@Composable
fun ExpressiveSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        thumbContent = if (checked) {
            {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize)
                )
            }
        } else null
    )
}

/**
 * Popup menu in the app style: one clean white card with a soft shadow and hairline edge.
 * Fill it with [ExpressiveMenuGroup] blocks, separated by [ExpressiveMenuDivider].
 */
@Composable
fun ExpressiveMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    minWidth: Dp = 260.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(28.dp)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier
            .widthIn(min = minWidth, max = 320.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), shape),
        offset = DpOffset((-8).dp, 4.dp),
        shape = shape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 0.dp,
        shadowElevation = 12.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
            content = content
        )
    }
}

/** A block of menu rows. Put separate blocks for separate kinds of action, with [ExpressiveMenuDivider] between. */
@Composable
fun ExpressiveMenuGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        content = content
    )
}

@Composable
fun ExpressiveMenuItem(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    checked: Boolean = false,
    enabled: Boolean = true,
    destructive: Boolean = false
) {
    val alpha = if (enabled) 1f else 0.5f
    val scheme = MaterialTheme.colorScheme
    val badgeContainer = when {
        destructive -> scheme.errorContainer
        checked -> scheme.primary
        else -> scheme.primaryContainer
    }
    val badgeContent = when {
        destructive -> scheme.onErrorContainer
        checked -> scheme.onPrimary
        else -> scheme.onPrimaryContainer
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ShapeBadge(
            icon = icon,
            container = badgeContainer.copy(alpha = alpha),
            content = badgeContent.copy(alpha = alpha),
            size = 40.dp,
            kind = BadgeShape.COOKIE
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = (if (destructive) scheme.error else scheme.onSurface).copy(alpha = alpha)
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant.copy(alpha = alpha)
                )
            }
        }
        if (checked) {
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "On",
                tint = scheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun ExpressiveMenuSwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            ShapeBadge(
                icon = icon,
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer,
                size = 40.dp,
                kind = BadgeShape.COOKIE
            )
            Spacer(modifier = Modifier.width(14.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(12.dp))
        ExpressiveSwitch(checked = checked, onCheckedChange = null)
    }
}

@Composable
fun ExpressiveMenuLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 0.dp)
    )
}

@Composable
fun ExpressiveMenuDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    )
}


/**
 * Modal sheet in a plain dialog window. It has no drag handling, so it only closes through the X button,
 * back, or (when [fullScreen] is false) a tap on the scrim.
 * Full screen: the background fills the whole window and the content sits below the status bar.
 * Not full screen: a bottom sheet under the status bar. Both rise above the keyboard.
 */
@Composable
fun ExpressiveSheet(
    onDismissRequest: () -> Unit,
    containerColor: Color,
    shape: Shape,
    modifier: Modifier = Modifier,
    fullScreen: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val visibleState = remember { MutableTransitionState(false).apply { targetState = true } }
    val currentOnDismiss by rememberUpdatedState(onDismissRequest)
    LaunchedEffect(visibleState.currentState, visibleState.targetState) {
        if (!visibleState.currentState && !visibleState.targetState) currentOnDismiss()
    }
    Dialog(
        onDismissRequest = { visibleState.targetState = false },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        val lightBackground = containerColor.luminance() > 0.5f
        SideEffect {
            if (window != null) {
                window.setDimAmount(0f)
                window.setWindowAnimations(-1)
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightNavigationBars = lightBackground
                if (fullScreen) controller.isAppearanceLightStatusBars = lightBackground
            }
        }
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visibleState = visibleState,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(200))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.4f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (!fullScreen) visibleState.targetState = false
                        }
                )
            }
            AnimatedVisibility(
                visibleState = visibleState,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it },
                exit = slideOutVertically(tween(220, easing = FastOutLinearInEasing)) { it }
            ) {
                if (fullScreen) {
                    Surface(
                        modifier = modifier
                            .fillMaxSize()
                            .imePadding(),
                        shape = RectangleShape,
                        color = containerColor
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding(),
                            content = content
                        )
                    }
                } else {
                    Surface(
                        modifier = modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .imePadding(),
                        shape = shape,
                        color = containerColor
                    ) {
                        Column(content = content)
                    }
                }
            }
        }
    }
}

/** Pill-shaped segmented filter. The selected segment is filled with the primary colour. */
@Composable
fun ExpressiveFilterTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .horizontalScroll(rememberScrollState())
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val container by animateColorAsState(
                if (selected) scheme.primary else Color.Transparent,
                tween(180),
                label = "tabContainer"
            )
            val textColor by animateColorAsState(
                if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                tween(180),
                label = "tabText"
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(container)
                    .clickable { onSelect(index) }
                    .padding(horizontal = if (compact) 10.dp else 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    color = textColor,
                    maxLines = 1
                )
            }
        }
    }
}

enum class PillStyle { PRIMARY, TONAL, NEUTRAL }

/** Rounded action button in the app style. PRIMARY is filled blue, TONAL is soft blue, NEUTRAL is soft grey. */
@Composable
fun ExpressivePill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: PillStyle = PillStyle.TONAL,
    enabled: Boolean = true
) {
    val scheme = MaterialTheme.colorScheme
    val container = when (style) {
        PillStyle.PRIMARY -> scheme.primary
        PillStyle.TONAL -> scheme.primaryContainer
        PillStyle.NEUTRAL -> scheme.surfaceContainerHigh
    }
    val content = when (style) {
        PillStyle.PRIMARY -> scheme.onPrimary
        PillStyle.TONAL -> scheme.onPrimaryContainer
        PillStyle.NEUTRAL -> scheme.onSurfaceVariant
    }
    val textColor = if (enabled) content else scheme.onSurface.copy(alpha = 0.38f)
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(if (enabled) container else scheme.surfaceContainerHigh)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = textColor,
            maxLines = 1
        )
    }
}
