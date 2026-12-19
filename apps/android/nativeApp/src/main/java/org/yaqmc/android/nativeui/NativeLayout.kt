package org.yaqmc.android.nativeui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val NativeNavigationRailWidth = 80.dp
internal val NativeBrowseContentMaxWidth = 960.dp
internal val NativeUtilityContentMaxWidth = 840.dp
internal val NativePlayerPortraitContentMaxWidth = 680.dp
internal val NativePlayerLandscapeContentMaxWidth = 1100.dp

internal fun nativePageContentMaxWidth(kind: String): Dp = when {
    kind in nativeUtilityDestinations || kind == "library" || kind == "account" -> NativeUtilityContentMaxWidth
    else -> NativeBrowseContentMaxWidth
}
