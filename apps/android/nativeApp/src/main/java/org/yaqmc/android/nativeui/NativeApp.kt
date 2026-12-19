@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.yaqmc.android.nativeui

import android.app.Activity
import android.util.Base64
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.view.WindowCompat
import androidx.media3.common.util.UnstableApi
import coil3.Image as CoilImage
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.asPainter
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.yaqmc.android.AndroidStartupDiagnostics
import org.yaqmc.android.R

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
internal fun NativeApp(model: NativeViewModel, login: (String) -> Unit, share: (Track, SongShareKind) -> Unit, reportDrawn: () -> Unit,
    startupDiagnostics: AndroidStartupDiagnostics? = null,
) {
    val preferences by model.preferences.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val localized = remember(context, configuration, preferences.language) { context.withNativeLanguage(preferences) }
    val density = LocalDensity.current
    // A configuration Context no longer points back to the Activity. Retain its picker registry.
    val activityResults = checkNotNull(LocalActivityResultRegistryOwner.current)
    CompositionLocalProvider(LocalNativeContext provides localized, LocalContext provides localized, LocalConfiguration provides localized.resources.configuration,
        LocalActivityResultRegistryOwner provides activityResults,
        LocalDensity provides Density(density.density, density.fontScale * preferences.appearance.fontScale / 100f)) {
        NativeShell(model, login, share, reportDrawn, startupDiagnostics)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalSharedTransitionApi::class)
@UnstableApi
@Composable
private fun NativeShell(model: NativeViewModel, login: (String) -> Unit, share: (Track, SongShareKind) -> Unit, reportDrawn: () -> Unit,
    startupDiagnostics: AndroidStartupDiagnostics?,
) {
    val context = LocalContext.current
    val preferences by model.preferences.collectAsStateWithLifecycle()
    val route by model.route.collectAsStateWithLifecycle()
    // The queue is a modal sheet over the page it was opened from.
    val queueHost = remember { mutableStateOf(NativeRoute()) }
    SideEffect { if (route.kind != "queue") queueHost.value = route }
    val pageRoute = if (route.kind == "queue") queueHost.value else route
    val selectedRoot by model.rootDestination.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val artwork by remember(model) { model.player.map { it.current?.artwork }.distinctUntilChanged() }.collectAsStateWithLifecycle(initialValue = null)
    var shareTrack by remember { mutableStateOf<Track?>(null) }
    val playerPager = rememberPagerState { 2 }
    val pageStates = rememberSaveableStateHolder()
    val savedPages = remember { linkedSetOf<String>() }
    var playerPresetLayout by rememberSaveable { mutableStateOf(false) }
    var playerOrigin by remember { mutableStateOf<NativeRoute?>(null) }
    val openShare: (Track) -> Unit = { shareTrack = it }
    val systemDark = isSystemInDarkTheme()
    val dark = preferences.isDark(systemDark)
    val view = LocalView.current
    val routeTransition = updateTransition(pageRoute, label = "listening-panels")
    val fromDepth = routeTransition.currentState.panelDepth
    val toDepth = pageRoute.panelDepth
    val coverSource = artwork
    val hasSharedArtwork = !artwork.isNullOrBlank() && !playerPresetLayout && !playerPager.isScrollInProgress
    val linkedArtwork = hasSharedArtwork && isMiniPlayerTransition(routeTransition.currentState, pageRoute, playerOrigin)
    val movingCover = remember(context, coverSource, linkedArtwork) {
        coverSource?.takeIf { linkedArtwork }?.let {
            SingletonImageLoader.get(context).memoryCache?.get(MemoryCache.Key(it))?.image
        }
    }
    val shareArtworkOnRoute = hasSharedArtwork && (fromDepth == toDepth || movingCover != null)
    LaunchedEffect(routeTransition.currentState, pageRoute) {
        if (routeTransition.currentState == pageRoute && pageRoute == playerOrigin) playerOrigin = null
    }
    val sharedPlayerBackdrop = fromDepth > 0 && toDepth > 0
    val playerBackdrop = remember {
        movableContentOf<NativeAppearancePreferences, String?, Modifier> { settings, image, modifier ->
            PlayerBackdrop(settings, image, modifier)
        }
    }
    val homeArtworkViewport = remember(pageRoute, view, startupDiagnostics) {
        startupDiagnostics?.takeIf { pageRoute.kind == "home" && !it.homeArtworkDrawn }?.let { diagnostics ->
            HomeArtworkViewport(diagnostics) {
                model.route.value == pageRoute && routeTransition.currentState == pageRoute && !routeTransition.isRunning &&
                    view.isShown && view.windowVisibility == View.VISIBLE
            }
        }
    }
    val window = (view.context as? Activity)?.window
    SideEffect {
        if (window != null) WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    val pluginContributions by model.plugins.contributions.collectAsStateWithLifecycle()
    val colors = remember(preferences.appearance, dark, pluginContributions) { pluginColorScheme(nativeColorScheme(preferences.appearance, dark), pluginContributions) }
    LaunchedEffect(preferences, dark) { model.plugins.displayPreferences(preferences, dark) }
    val typography = remember(preferences.appearance.fontFamily) { nativeTypography(preferences.appearance.fontFamily) }
    val roots = nativeRootDestinations.map { it to titleFor(it).resolve() }
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    BackHandler(route.kind != "home") { if (!model.back()) model.navigate(NativeRoute(), root = true) }
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        typography = typography,
        shapes = pluginShapes(MaterialTheme.shapes, pluginContributions),
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.onBackground) {
        val snack = remember { SnackbarHostState() }
        val messageText = message?.resolve()
        LaunchedEffect(messageText) { messageText?.let { snack.showSnackbar(it); model.dismissMessage() } }
        val pluginNotice = pluginContributions.optJSONObject("notice")
        LaunchedEffect(pluginNotice?.optLong("id")) { pluginNotice?.text("message")?.takeIf(String::isNotBlank)?.let { snack.showSnackbar(it) } }
        Box(Modifier.fillMaxSize()) {
        // Player and queue share a stationary artwork layer instead of blurring two covers during the transition.
        if (sharedPlayerBackdrop) playerBackdrop(preferences.appearance, artwork, Modifier.matchParentSize())
        else NativeBackdrop(preferences.appearance, artwork, Modifier.matchParentSize())
        SharedTransitionLayout(Modifier.fillMaxSize()) {
        val sharedScope = this
        routeTransition.AnimatedContent(modifier = Modifier.fillMaxSize(),
            contentKey = { it.panelDepth },
            transitionSpec = {
                val from = initialState.panelDepth
                val to = targetState.panelDepth
                (when {
                    movingCover != null && isMiniPlayerTransition(initialState, targetState, playerOrigin) -> {
                        val enter = fadeIn(tween(160, delayMillis = 70, easing = PageEnterEasing))
                        val exit = fadeOut(tween(70)) + ExitTransition.KeepUntilTransitionsFinished
                        enter togetherWith exit
                    }
                    to > from -> slideInVertically(tween(320)) { it } togetherWith
                        ExitTransition.KeepUntilTransitionsFinished
                    to < from -> EnterTransition.None togetherWith slideOutVertically(tween(240)) { it }
                    else -> EnterTransition.None togetherWith ExitTransition.None
                }).apply { targetContentZIndex = to.toFloat() }
            }) { destination ->
        val visibility = this
        val sharedArtwork: (@Composable (Track) -> Modifier)? = if (shareArtworkOnRoute) { track ->
            with(sharedScope) {
                Modifier.sharedElement(
                    sharedContentState = rememberSharedContentState("player-cover:${track.key}"),
                    animatedVisibilityScope = visibility,
                    boundsTransform = { _, _ -> tween(280) },
                )
            }
        } else null
        val playingPage = destination.kind == "player"
        val listeningPage = playingPage || destination.kind == "queue"
        val browsingPage = destination.kind !in nativeUtilityDestinations && !listeningPage
        val railVisible = wide && browsingPage
        val contentMaxWidth = nativePageContentMaxWidth(destination.kind)
        val pageKey = if (destination.kind == "search") "${destination.providerId}:${destination.profileId}:search:${destination.searchKind}" else "${destination.providerId}:${destination.profileId}:${destination.pluginId}:${destination.kind}:${destination.id}:${destination.tab}"
        LaunchedEffect(pageKey) {
            savedPages.remove(pageKey)
            savedPages += pageKey
            while (savedPages.size > 24) pageStates.removeState(savedPages.first().also { savedPages.remove(it) })
        }
        val surfaceTag = if (destination.kind == "player") Modifier.testTag("player-surface") else Modifier
        Box(Modifier.fillMaxSize().then(surfaceTag)) {
        if (!sharedPlayerBackdrop && listeningPage && destination.panelDepth == maxOf(fromDepth, toDepth)) {
            playerBackdrop(preferences.appearance, artwork, Modifier.matchParentSize())
        }
        val topBarState = key(pageKey) { rememberTopAppBarState() }
        val topBarScroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topBarState)
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snack) },
            topBar = {
                if (!playingPage) {
                    val topBarBackground = if (listeningPage) Color.Transparent else colors.background
                    val barColors = TopAppBarDefaults.topAppBarColors(containerColor = topBarBackground)
                    val navigationIcon: @Composable () -> Unit = {
                        if (destination.kind !in roots.map { it.first }) IconButton(onClick = { if (!model.back()) model.navigate(NativeRoute(), true) }) {
                            Icon(NativeIcons.ArrowLeft, stringResource(R.string.native_back))
                        }
                    }
                    val barActions: @Composable RowScope.() -> Unit = {
                        if (destination.kind == "account") IconButton(onClick = { model.navigate(NativeRoute("settings")) }, modifier = Modifier.testTag("open-settings")) {
                            Icon(NativeIcons.Settings, stringResource(R.string.native_settings))
                        }
                    }
                    Box(Modifier.fillMaxWidth().background(topBarBackground)
                        .padding(start = if (railVisible) NativeNavigationRailWidth else 0.dp),
                        contentAlignment = Alignment.TopCenter) {
                        Box(Modifier.widthIn(max = contentMaxWidth).fillMaxWidth()) {
                            when {
                                destination.kind == "search" -> TopAppBar(colors = barColors, title = { SearchField(model, destination) }, navigationIcon = navigationIcon, actions = barActions)
                                destination.kind in nativeBrowsingRoots -> TopAppBar(colors = barColors, title = { SearchEntry(model) }, navigationIcon = navigationIcon, actions = barActions)
                                else -> MediumFlexibleTopAppBar(
                                    title = { PageTitle(model, destination) },
                                    navigationIcon = navigationIcon,
                                    actions = barActions,
                                    colors = barColors,
                                    scrollBehavior = topBarScroll,
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                if (browsingPage) {
                    Column {
                        val playerBarContentModifier = Modifier
                            .padding(start = if (railVisible) NativeNavigationRailWidth else 0.dp)
                            .widthIn(max = contentMaxWidth)
                            .fillMaxWidth()
                        MiniPlayer(model, openShare, openPlayer = {
                            playerOrigin = destination
                            model.openPlayer()
                        }, sharedArtwork = sharedArtwork, movingCover = movingCover,
                            contentModifier = playerBarContentModifier)
                        if (!wide) ShortNavigationBar(modifier = Modifier.pluginRegion(model, "sidebar"), containerColor = pluginRegionColor(model, "sidebar", colors.surface)) { roots.forEach { (kind, label) ->
                            ShortNavigationBarItem(selected = selectedRoot == kind, onClick = { model.selectRoot(kind) },
                                icon = { NavIcon(kind, label, selectedRoot == kind) }, label = { Text(label) }, modifier = Modifier.testTag("nav-$kind"))
                        } }
                    }
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).then(if (!playingPage && destination.kind != "search" && destination.kind !in nativeBrowsingRoots) Modifier.nestedScroll(topBarScroll.nestedScrollConnection) else Modifier)) {
                if (railVisible) NavigationRail(Modifier.fillMaxHeight().pluginRegion(model, "sidebar"), containerColor = pluginRegionColor(model, "sidebar", colors.surface)) { roots.forEach { (kind, label) ->
                    NavigationRailItem(selected = selectedRoot == kind, onClick = { model.selectRoot(kind) },
                        icon = { NavIcon(kind, label, selectedRoot == kind) }, label = { Text(label) }, modifier = Modifier.weight(1f, fill = false).testTag("nav-$kind"))
                } }
                val entrance = if (listeningPage) Modifier else Modifier.clipToBounds().then(pageEntrance(destination))
                Box(Modifier.weight(1f).fillMaxHeight().then(entrance), contentAlignment = Alignment.TopCenter) {
                    val pageModifier = if (listeningPage) Modifier.fillMaxSize()
                        else Modifier.widthIn(max = contentMaxWidth).fillMaxWidth().fillMaxHeight()
                    Box(pageModifier) {
                        pageStates.SaveableStateProvider(pageKey) {
                            when (destination.kind) {
                                "library" -> Library(model)
                                "account" -> Account(model, login)
                                "settings" -> Settings(model)
                                "plugins" -> NativePluginManager(model)
                                "comments" -> NativeComments(model, destination)
                                "plugin-store" -> NativePluginStore(model)
                                "plugin-page" -> NativePluginPage(model, destination)
                                "storage-settings" -> StorageSettings(model)
                                "statistics" -> NativeStatistics(model)
                                "diagnostics" -> NativeDiagnostics(model)
                                "issue-report" -> NativeIssueReport(model)
                                "about" -> NativeAbout(model)
                                "lyric-settings" -> NativeLyricSettings(preferences.lyrics, model::setLyrics) { model.navigate(NativeRoute("lyric-presets")) }
                                "lyric-presets" -> NativePluginPresetSettings(model)
                                "appearance-settings" -> NativeAppearanceSettings(preferences.appearance, dark, model::setAppearance,
                                    { model.setAppearance(NativeAppearancePreferences()); model.setTheme("system") }, model::notify,
                                    preferences.theme, model::setTheme)
                                "player" -> NowPlaying(model, openShare, playerPager, playerPresetLayout, { playerPresetLayout = it }, sharedArtwork, movingCover)
                                "mv" -> MvPage(model)
                                else -> Catalog(model, destination, openShare, reportDrawn,
                                    homeArtworkViewport = homeArtworkViewport?.takeIf { destination == pageRoute })
                            }
                        }
                    }
                }
            }
        }
        }
        }
        }
        }
        if (route.kind == "queue") QueueSheet(model, openShare, onDismiss = { if (!model.back()) model.navigate(NativeRoute(), true) })
        AddToPlaylistDialog(model)
        shareTrack?.let { SongShareDialog(it, { shareTrack = null }, share) }
        }
    }
}

// The upstream YAQMC page and narrow-screen queue use this entrance curve.
private val PageEnterEasing = CubicBezierEasing(0.22f, 0.75f, 0.24f, 1f)

private val NativeRoute.panelDepth: Int
    get() = if (kind == "player") 1 else 0

private fun isMiniPlayerTransition(from: NativeRoute, to: NativeRoute, origin: NativeRoute?): Boolean =
    origin != null && (from == origin && to.kind == "player" || from.kind == "player" && to == origin)

@Composable
internal fun playerCoverImage(source: String): ImageRequest? {
    if (source.isBlank()) return null
    val context = LocalContext.current
    return remember(context, source) {
        ImageRequest.Builder(context).data(source)
            .memoryCacheKey(source)
            .placeholderMemoryCacheKey(source)
            .build()
    }
}

@Composable
private fun pageEntrance(route: NativeRoute): Modifier {
    // Search queries, provider tabs and data refreshes are updates within the same page.
    val page = listOf(route.kind, route.id, route.providerId, route.profileId, route.pluginId)
    var shownPage by remember { mutableStateOf(page) }
    val progress = remember { Animatable(1f) }
    val durationScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
    LaunchedEffect(page) {
        if (shownPage != page) {
            val animate = durationScale?.scaleFactor != 0f
            progress.snapTo(if (animate) 0f else 1f)
            shownPage = page
            if (animate) progress.animateTo(1f, tween(180, easing = PageEnterEasing))
        }
    }
    // Read animation state in the layer to keep the current page's layout and scroll state intact.
    return Modifier.graphicsLayer {
        val fraction = when {
            durationScale?.scaleFactor == 0f -> 1f
            shownPage == page -> progress.value
            else -> 0f
        }
        alpha = 0.72f + 0.28f * fraction
        translationY = 4.dp.toPx() * (1f - fraction)
    }
}

@UnstableApi
@Composable
private fun PageTitle(model: NativeViewModel, route: NativeRoute) {
    val page by model.page.collectAsStateWithLifecycle()
    val queueCount by remember(model) { model.player.map { it.queue.size }.distinctUntilChanged() }.collectAsStateWithLifecycle(initialValue = 0)
    val title = when {
        route.kind == "queue" -> stringResource(R.string.native_queue_count, queueCount)
        route.kind !in nativeRootDestinations && route.kind !in nativeUtilityDestinations && page.loaded -> page.page.title.resolve()
        else -> titleFor(route.kind).resolve()
    }
    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("page-title"))
}

@UnstableApi
@Composable
private fun SearchEntry(model: NativeViewModel) {
    Row(
        Modifier.fillMaxWidth().padding(end = 8.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { model.search("") }
            .testTag("search-entry")
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(NativeIcons.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.native_search_music), style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NavIcon(kind: String, label: String, selected: Boolean) = Icon(when (kind) {
    "home" -> if (selected) NativeIcons.HouseFilled else NativeIcons.House
    "search" -> if (selected) NativeIcons.SearchFilled else NativeIcons.Search
    "library" -> if (selected) NativeIcons.HeartFilled else NativeIcons.Heart
    "account" -> if (selected) NativeIcons.UserFilled else NativeIcons.User
    else -> if (selected) NativeIcons.StarFilled else NativeIcons.Star
}, label)

@Composable
internal fun Artwork(source: Any?, modifier: Modifier = Modifier, homeArtworkViewport: HomeArtworkViewport? = null, movingCover: CoilImage? = null) {
    Box(modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        Icon(NativeIcons.Music, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        val timing = if (homeArtworkViewport != null && source != null) remember(homeArtworkViewport, source) {
            homeArtworkViewport.takeUnless { it.complete }?.let(::HomeArtworkDraw)
        } else null
        if (movingCover != null) {
            val context = LocalContext.current
            val painter = remember(context, movingCover) { movingCover.asPainter(context) }
            Image(painter, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } else if (timing == null) {
            AsyncImage(model = source, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        } else key(timing) {
            // Coil's load callbacks and Compose's actual draw share this one image node.
            AsyncImage(model = source, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().onGloballyPositioned(timing::positioned)
                    .drawWithContent { drawContent(); timing.drawn() },
                onLoading = { timing.loading() }, onSuccess = { timing.success(it.result.dataSource) }, onError = { timing.failed() })
        }
    }
}

@Composable
internal fun OriginalVersionBadge(modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f), contentColor = MaterialTheme.colorScheme.tertiary) {
        Text(stringResource(R.string.native_track_original), Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall)
    }
}

@UnstableApi
@Composable
internal fun TrackRow(track: Track, model: NativeViewModel, share: (Track) -> Unit, homeArtworkViewport: HomeArtworkViewport? = null, enabled: Boolean = true, play: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(enabled = enabled, onClick = play).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(track.artworkImage, Modifier.size(48.dp), homeArtworkViewport)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(track.title.ifBlank { stringResource(R.string.native_unknown_song) }, Modifier.weight(1f, fill = false),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (track.isOriginal) OriginalVersionBadge()
            }
            NativePluginSongBadges(model, track)
            Text(listOf(track.artists, track.album).filter(String::isNotBlank).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (track.subtitle.isNotBlank()) Text(track.subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(formatTime(track.duration), style = MaterialTheme.typography.labelSmall)
        if (enabled) TrackMenu(track, model, share)
    }
}

@UnstableApi
@Composable
private fun Account(model: NativeViewModel, login: (String) -> Unit) {
    val account by model.account.collectAsStateWithLifecycle()
    val busy by model.accountBusy.collectAsStateWithLifecycle()
    val methods by model.loginMethods.collectAsStateWithLifecycle()
    val route by model.route.collectAsStateWithLifecycle()
    val plugins by model.plugins.state.collectAsStateWithLifecycle()
    val supportsAccount = plugins.providers.firstOrNull { it.text("providerId") == route.providerId }
        ?.optJSONObject("capabilities")?.optBoolean("account", true) != false
    LaunchedEffect(route.providerId, route.profileId) { model.refreshAccount(); model.loadLoginMethods() }
    var confirmSignOut by remember { mutableStateOf(false) }
    var profileMenu by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().testTag("account-list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Box {
                Surface(onClick = { profileMenu = true }, modifier = Modifier.fillMaxWidth().testTag("account-profile"),
                    shape = MaterialTheme.shapes.largeIncreased,
                    color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (account.avatar.isBlank()) Icon(NativeIcons.CircleUserRound, null, Modifier.size(64.dp))
                        else AsyncImage(account.avatar, null, Modifier.size(64.dp).clip(MaterialShapes.Circle.toShape()), contentScale = ContentScale.Crop)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(account.nickname.ifBlank { stringResource(R.string.native_guest) }, style = MaterialTheme.typography.titleLarge)
                            Text(accountLabel(account.state, account.upstreamCode), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                val profileActions = mutableListOf<Triple<String, ImageVector?, () -> Unit>>()
                profileActions += Triple(stringResource(R.string.native_refresh_account), NativeIcons.RefreshCw) { model.refreshAccountSession() }
                if (account.loginPending) profileActions += Triple(stringResource(R.string.native_cancel_login), NativeIcons.X) { model.cancelLogin() }
                if (account.authenticated) profileActions += Triple(stringResource(R.string.native_sign_out), NativeIcons.LogOut) { confirmSignOut = true }
                NativeMenuPopup(profileMenu, { profileMenu = false }) {
                    NativeMenuGroup(0, 1) {
                        profileActions.forEachIndexed { index, (label, icon, action) ->
                            NativeMenuItem(label, { profileMenu = false; action() }, index, profileActions.size,
                                leadingIcon = icon?.let { vector -> { Icon(vector, null, Modifier.size(MenuDefaults.LeadingIconSize)) } })
                        }
                    }
                }
            }
        }
        if (account.state != "authenticated") item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (route.providerId == "qqmusic") {
                    NativeButton(enabled = !busy && !account.loginPending, onClick = { login("qq") }) { Text(stringResource(R.string.native_qq_login)) }
                    NativeOutlinedButton(enabled = !busy && !account.loginPending, onClick = { login("wechat") }) { Text(stringResource(R.string.native_wechat_login)) }
                } else methods.forEach { method -> NativeButton(enabled = !busy && !account.loginPending, onClick = { login(method.text("id")) }) { Text(method.text("label")) } }
            }
        }
        if (account.identity.isNotBlank() || account.entitlement != null) item { AccountMembership(account) }
        if (supportsAccount) item {
            NativeSettingsGroup {
                NativeSettingRow(stringResource(R.string.native_recent), tag = "account-recent") { model.openLibrary("recent") }
                NativeSettingsDivider()
                NativeSettingRow(stringResource(R.string.native_statistics), tag = "account-statistics") { model.navigate(NativeRoute("statistics")) }
            }
        }
        if (busy) item { LinearWavyProgressIndicator(Modifier.fillMaxWidth()) }
        if (account.qr.isNotBlank()) item {
            val qr = remember(account.qr) { runCatching { Base64.decode(account.qr.substringAfter(','), Base64.DEFAULT) }.getOrNull() }
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.largeIncreased,
                color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AsyncImage(qr, stringResource(R.string.native_login_qr),
                        Modifier.size(220.dp).clip(MaterialTheme.shapes.large).background(Color.White).padding(8.dp))
                    Text(stringResource(R.string.native_scan_hint), style = MaterialTheme.typography.bodyMedium)
                    account.expiresAt?.let { Text(stringResource(R.string.native_qr_expires,
                        java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, LocalConfiguration.current.locales[0]).format(java.util.Date(it))),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NativeTextButton(enabled = !busy, onClick = { login("qq") }) { Text(stringResource(R.string.native_open_official)) }
                        NativeTextButton(enabled = !busy, onClick = { model.refreshQr() }) { Text(stringResource(R.string.native_refresh_qr)) }
                    }
                }
            }
        }
    }
    if (confirmSignOut) Confirm(stringResource(R.string.native_confirm_sign_out), { confirmSignOut = false }) { model.signOut() }
}

@Composable
internal fun Confirm(title: String, close: () -> Unit, confirm: () -> Unit) {
    NativeAlertDialog(onDismissRequest = close, title = { Text(title) }, confirmButton = { NativeTextButton(onClick = { close(); confirm() }) { Text(stringResource(R.string.native_confirm)) } }, dismissButton = { NativeTextButton(onClick = close) { Text(stringResource(R.string.native_cancel)) } })
}

@Composable
internal fun accountLabel(state: String, upstreamCode: Int? = null) = when (state) {
    "authenticated" -> stringResource(R.string.native_authenticated); "restoring-session" -> stringResource(R.string.native_restoring); "starting-login" -> stringResource(R.string.native_starting_login)
    "waiting-for-scan" -> stringResource(R.string.native_waiting_scan); "waiting-for-confirmation" -> stringResource(R.string.native_waiting_confirmation); "guest" -> stringResource(R.string.native_guest_mode)
    "session-expired", "reauthentication-required" -> stringResource(R.string.native_session_expired)
    "expired" -> stringResource(R.string.native_login_expired); "cancelled" -> stringResource(R.string.native_login_cancelled)
    "rejected" -> stringResource(R.string.native_login_rejected); "protocol-error" -> stringResource(if (upstreamCode == 20279) R.string.native_login_device_limit else R.string.native_login_protocol)
    "network-error" -> stringResource(R.string.native_login_network); "secure-store-unavailable" -> stringResource(R.string.native_secure_store); else -> stringResource(R.string.native_sign_in_again)
}
