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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp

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
    content: @Composable RowScope.() -> Unit,
) {
    ToggleButton(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier.semantics { selected = checked },
        enabled = enabled,
        buttonSize = size,
        content = content,
    )
}
