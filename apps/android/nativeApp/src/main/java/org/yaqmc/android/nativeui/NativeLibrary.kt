package org.yaqmc.android.nativeui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import org.yaqmc.android.R

@UnstableApi
@Composable
internal fun Library(model: NativeViewModel) {
    val account by model.account.collectAsStateWithLifecycle()
    val plugins by model.plugins.state.collectAsStateWithLifecycle()
    val contributions by model.plugins.contributions.collectAsStateWithLifecycle()
    val route by model.route.collectAsStateWithLifecycle()
    val supportsAccount = plugins.providers.firstOrNull { it.text("providerId") == route.providerId }?.optJSONObject("capabilities")?.optBoolean("account", true) != false
    LazyColumn(Modifier.fillMaxSize().testTag("library-list"), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (supportsAccount && !account.authenticated) item { AccountLibraryNotice(account, model) }
        if (supportsAccount) item {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LibraryCollection(stringResource(R.string.native_favorites), Modifier.weight(1f).fillMaxHeight(), featured = true,
                    open = { model.openLibrary("favorites") }) { Icon(NativeIcons.HeartFilled, null, Modifier.size(30.dp)) }
                LibraryCollection(stringResource(R.string.native_my_playlists), Modifier.weight(1f).fillMaxHeight(), featured = false,
                    open = { model.openLibrary("account-playlists") }) { Icon(NativeIcons.ListMusic, null, Modifier.size(30.dp)) }
            }
        }
        if (plugins.providers.any { !it.optBoolean("isDefault") }) item {
            NativeSettingsGroup {
                plugins.providers.forEachIndexed { index, provider ->
                    if (index > 0) NativeSettingsDivider()
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.fillMaxWidth().testTag("provider-${provider.text("providerId")}").clickable(enabled = provider.optBoolean("available")) { model.selectProvider(provider.text("providerId")) },
                    ) { Text(provider.text("displayName", provider.text("providerId"))) }
                }
            }
        }
        val navigation = contributions.optJSONArray("navigation").objects()
        if (navigation.isNotEmpty()) item("plugin-navigation") {
            NativeSettingsGroup {
                navigation.forEachIndexed { index, entry ->
                    if (index > 0) NativeSettingsDivider()
                    NativeSettingRow(entry.text("label"), stringResource(R.string.native_plugin_by, entry.text("pluginName")), "plugin-navigation-${entry.text("id")}") {
                        model.navigate(NativeRoute("plugin-page", id = entry.text("pageId"), providerId = route.providerId, profileId = route.profileId, pluginId = entry.text("pluginId")))
                    }
                }
            }
        }
        item { NativePluginActions(model, "sidebar") }
    }
}

@Composable
private fun LibraryCollection(title: String, modifier: Modifier, featured: Boolean, open: () -> Unit, icon: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = open, modifier = modifier.heightIn(min = 148.dp), shape = MaterialTheme.shapes.largeIncreased,
        color = if (featured) colors.primaryContainer else colors.secondaryContainer,
        contentColor = if (featured) colors.onPrimaryContainer else colors.onSecondaryContainer) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            icon()
            Spacer(Modifier.height(24.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}
