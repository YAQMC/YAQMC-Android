@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.yaqmc.android.nativeui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

internal val LocalNativeContext = staticCompositionLocalOf<Context?> { null }

/** Popup windows install their own Android locals; restore the selected in-app locale inside them. */
@Composable
private fun NativePopupContent(content: @Composable () -> Unit) {
    val context = LocalNativeContext.current ?: LocalContext.current
    CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides context.resources.configuration, content = content)
}

@Composable
private fun NativePopupColumn(content: @Composable ColumnScope.() -> Unit) {
    val context = LocalNativeContext.current ?: LocalContext.current
    CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides context.resources.configuration) {
        val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.66f).dp
        Column(
            modifier = Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()),
            content = content,
        )
    }
}

@Composable
internal fun NativeDropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(expanded, onDismissRequest) { NativePopupContent { content() } }
}

/** M3 Expressive dropdown: a single rounded popup surface that groups the provided menu groups. */
@Composable
internal fun NativeMenuPopup(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenuPopup(expanded, onDismissRequest) { NativePopupColumn(content) }
}

@Composable
internal fun NativeMenuGroup(index: Int, count: Int, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenuGroup(shapes = MenuDefaults.groupShape(index, count), modifier = modifier) {
        Column(content = content)
    }
}

/** Expressive menu row; [index] and [count] pick the leading/middle/trailing item shape. */
@Composable
internal fun NativeMenuItem(
    text: String,
    onClick: () -> Unit,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    DropdownMenuItem(
        onClick = onClick,
        text = { Text(text) },
        shape = menuItemShape(index, count),
        modifier = modifier,
        leadingIcon = leadingIcon,
        trailingContent = trailingContent,
        enabled = enabled,
    )
}

@Composable
private fun menuItemShape(index: Int, count: Int): Shape = when {
    count <= 1 -> MenuDefaults.standaloneItemShape
    index == 0 -> MenuDefaults.leadingItemShape
    index == count - 1 -> MenuDefaults.trailingItemShape
    else -> MenuDefaults.middleItemShape
}

@Composable
internal fun NativeAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    AlertDialog(onDismissRequest = onDismissRequest,
        title = { NativePopupContent(title) }, confirmButton = { NativePopupContent(confirmButton) },
        dismissButton = dismissButton?.let { { NativePopupContent(it) } }, text = text?.let { { NativePopupContent(it) } })
}
