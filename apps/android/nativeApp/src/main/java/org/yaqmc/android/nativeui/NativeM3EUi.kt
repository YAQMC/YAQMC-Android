@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.yaqmc.android.nativeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.material3.ToggleButtonSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize

/** Expressive button size tiers backed by the Material 3 token heights. */
internal enum class NativeButtonSize(val height: Dp) {
    ExtraSmall(ButtonDefaults.ExtraSmallContainerHeight),
    Small(ButtonDefaults.MinHeight),
    Medium(ButtonDefaults.MediumContainerHeight),
    Large(ButtonDefaults.LargeContainerHeight),
    ExtraLarge(ButtonDefaults.ExtraLargeContainerHeight),
}

@Composable
private fun RowScope.NativeButtonContent(
    size: NativeButtonSize,
    icon: (@Composable () -> Unit)?,
    content: @Composable RowScope.() -> Unit,
) {
    ProvideTextStyle(ButtonDefaults.textStyleFor(size.height)) {
        if (icon != null) {
            Box(Modifier.size(ButtonDefaults.iconSizeFor(size.height)), contentAlignment = Alignment.Center) { icon() }
            Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(size.height)))
        }
        content()
    }
}

@Composable
internal fun NativeButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: NativeButtonSize = NativeButtonSize.Small,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues? = null,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(size.height),
        modifier = modifier.heightIn(min = size.height),
        enabled = enabled,
        colors = colors,
        contentPadding = contentPadding ?: ButtonDefaults.contentPaddingFor(size.height, hasStartIcon = icon != null),
    ) {
        NativeButtonContent(size, icon, content)
    }
}

@Composable
internal fun NativeOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: NativeButtonSize = NativeButtonSize.Small,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    contentPadding: PaddingValues? = null,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(size.height),
        modifier = modifier.heightIn(min = size.height),
        enabled = enabled,
        colors = colors,
        contentPadding = contentPadding ?: ButtonDefaults.contentPaddingFor(size.height, hasStartIcon = icon != null),
    ) {
        NativeButtonContent(size, icon, content)
    }
}

@Composable
internal fun NativeTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: NativeButtonSize = NativeButtonSize.Small,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues? = null,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(size.height),
        modifier = modifier.heightIn(min = size.height),
        enabled = enabled,
        colors = colors,
        contentPadding = contentPadding ?: ButtonDefaults.contentPaddingFor(size.height, hasStartIcon = icon != null),
    ) {
        NativeButtonContent(size, icon, content)
    }
}

@Composable
internal fun NativeFilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: NativeButtonSize = NativeButtonSize.Small,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    contentPadding: PaddingValues? = null,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(size.height),
        modifier = modifier.heightIn(min = size.height),
        enabled = enabled,
        colors = colors,
        contentPadding = contentPadding ?: ButtonDefaults.contentPaddingFor(size.height, hasStartIcon = icon != null),
    ) {
        NativeButtonContent(size, icon, content)
    }
}

/** Toggle button that keeps the selected semantics expected by the existing UI tests. */
@Composable
internal fun NativeToggleButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: ToggleButtonSize = ToggleButtonSize.Small,
    shapes: ToggleButtonShapes? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val tagged = modifier.semantics { selected = checked }
    if (shapes != null) {
        ToggleButton(checked = checked, onCheckedChange = onCheckedChange, modifier = tagged, buttonSize = size,
            enabled = enabled, shapes = shapes, content = content)
    } else {
        ToggleButton(checked = checked, onCheckedChange = onCheckedChange, modifier = tagged, buttonSize = size,
            enabled = enabled, content = content)
    }
}

/** Material 3 Expressive icon-button size tiers, backed by the Material container/icon tokens. */
internal enum class NativeIconButtonSize { ExtraSmall, Small, Medium, Large, ExtraLarge }

internal fun NativeIconButtonSize.containerSize(): DpSize = when (this) {
    NativeIconButtonSize.ExtraSmall -> IconButtonDefaults.extraSmallContainerSize()
    NativeIconButtonSize.Small -> IconButtonDefaults.smallContainerSize()
    NativeIconButtonSize.Medium -> IconButtonDefaults.mediumContainerSize()
    NativeIconButtonSize.Large -> IconButtonDefaults.largeContainerSize()
    NativeIconButtonSize.ExtraLarge -> IconButtonDefaults.extraLargeContainerSize()
}

internal fun NativeIconButtonSize.iconSize(): Dp = when (this) {
    NativeIconButtonSize.ExtraSmall -> IconButtonDefaults.extraSmallIconSize
    NativeIconButtonSize.Small -> IconButtonDefaults.smallIconSize
    NativeIconButtonSize.Medium -> IconButtonDefaults.mediumIconSize
    NativeIconButtonSize.Large -> IconButtonDefaults.largeIconSize
    NativeIconButtonSize.ExtraLarge -> IconButtonDefaults.extraLargeIconSize
}

@Composable
internal fun NativeIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: NativeIconButtonSize = NativeIconButtonSize.Small,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit,
) {
    IconButton(onClick = onClick, shapes = IconButtonDefaults.shapes(), modifier = modifier.size(size.containerSize()),
        enabled = enabled, colors = colors, content = content)
}

@Composable
internal fun NativeFilledIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: NativeIconButtonSize = NativeIconButtonSize.Small,
    colors: IconButtonColors = IconButtonDefaults.filledIconButtonColors(),
    content: @Composable () -> Unit,
) {
    FilledIconButton(onClick = onClick, shapes = IconButtonDefaults.shapes(),
        modifier = modifier.size(size.containerSize()), enabled = enabled, colors = colors, content = content)
}
