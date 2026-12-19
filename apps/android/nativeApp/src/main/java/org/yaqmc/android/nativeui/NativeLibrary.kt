package org.yaqmc.android.nativeui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
    val route by model.route.collectAsStateWithLifecycle()
    val supportsAccount = route.providerId == "qqmusic"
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
