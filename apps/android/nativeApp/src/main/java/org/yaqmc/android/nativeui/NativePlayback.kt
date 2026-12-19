@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.yaqmc.android.nativeui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.isActive
import org.json.JSONObject
import org.yaqmc.android.R

@Composable
internal fun PlaybackModeControl(player: PlayerState, model: NativeViewModel, modifier: Modifier = Modifier,
    textButton: Boolean = false, tint: Color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)) {
    var expanded by remember { mutableStateOf(false) }
    val mode = player.visualPlaybackMode
    Box {
        if (textButton) NativeTextButton(onClick = { expanded = true }, modifier = modifier.testTag("playback-mode"),
            size = NativeButtonSize.ExtraSmall) { Text(stringResource(playbackModeLabel(mode))) }
        else NativeIconButton(onClick = { expanded = true }, size = NativeIconButtonSize.Small, modifier = modifier.testTag("playback-mode")) {
            Icon(playbackModeIcon(mode, selected = true), stringResource(playbackModeLabel(mode)), Modifier.size(24.dp), tint = tint)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf("sequential", "shuffle", "repeat-one", "repeat-all").forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(playbackModeLabel(option))) },
                    onClick = { expanded = false; model.setPlaybackMode(option) },
                    leadingIcon = { Icon(playbackModeIcon(option, selected = option == mode), null, Modifier.size(22.dp)) },
                    trailingIcon = { if (mode == option) Icon(NativeIcons.Check, null) },
                    modifier = Modifier.testTag("playback-mode-$option"),
                )
            }
        }
    }
}

@UnstableApi
@Composable
internal fun MiniPlayer(
    model: NativeViewModel,
    share: (Track) -> Unit,
    openPlayer: () -> Unit = model::openPlayer,
    sharedArtwork: (@Composable (Track) -> Modifier)? = null,
    movingCover: coil3.Image? = null,
    contentModifier: Modifier = Modifier,
) {
    val player by model.player.collectAsStateWithLifecycle()
    val current = player.current ?: return
    val scope = rememberCoroutineScope()
    val swipeOffset = remember { Animatable(0f) }
    var swipeDirection by remember { mutableIntStateOf(1) }
    var rowWidth by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var anchorKey by remember { mutableStateOf(current.key) }
    var pendingSwipe by remember { mutableStateOf(false) }
    var swipeJob by remember { mutableStateOf<Job?>(null) }
    // The neighbouring tracks sit on either side of the current one, so a swipe pulls the real
    // next/previous page in with the finger instead of swapping content once the gesture ends.
    val previousTrack = miniPlayerPreviousTrack(player)
    val nextTrack = miniPlayerNextTrack(player)
    val latestPlayer = rememberUpdatedState(player)
    var anchorIndex by remember { mutableIntStateOf(player.currentIndex) }
    LaunchedEffect(current.key) {
        val key = current.key
        if (key == anchorKey) return@LaunchedEffect
        val width = rowWidth.toFloat()
        dragging = false
        val newIndex = player.currentIndex
        val forward = when {
            newIndex == anchorIndex -> swipeDirection
            anchorIndex == player.queue.lastIndex && newIndex == 0 -> 1
            anchorIndex == 0 && newIndex == player.queue.lastIndex -> -1
            newIndex > anchorIndex -> 1
            else -> -1
        }
        anchorIndex = newIndex
        if (width <= 0f) { anchorKey = key; swipeOffset.snapTo(0f); pendingSwipe = false; return@LaunchedEffect }
        if (pendingSwipe) {
            // The swipe animation already parked the incoming track in the centre; only re-anchor.
            swipeJob?.cancel()
            anchorKey = key
            pendingSwipe = false
            swipeOffset.snapTo(swipeOffset.value + swipeDirection * width)
            if (swipeOffset.value != 0f) swipeOffset.animateTo(0f, tween(120, easing = FastOutSlowInEasing))
        } else {
            anchorKey = key
            // Queue jumps and auto-advance slide in from the side the new track sits on.
            swipeOffset.snapTo(forward * width)
            swipeOffset.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
        }
    }
    Surface(Modifier.pluginRegion(model, "player-bar"), color = pluginRegionColor(model, "player-bar", MaterialTheme.colorScheme.surface), tonalElevation = 3.dp) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(contentModifier) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).pointerInput(current.key) {
                    val threshold = 72.dp.toPx()
                    var delta = 0f
                    fun settle() {
                        swipeJob?.cancel()
                        swipeJob = scope.launch {
                            swipeOffset.snapTo(dragX)
                            dragging = false
                            swipeOffset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                        }
                    }
                    detectHorizontalDragGestures(
                        onDragStart = {
                            swipeJob?.cancel()
                            val width = rowWidth.toFloat()
                            val settled = if (pendingSwipe && anchorKey != current.key) swipeOffset.value + swipeDirection * width else swipeOffset.value
                            anchorKey = current.key
                            pendingSwipe = false
                            delta = if (width > 0f) settled.coerceIn(-width, width) else settled
                            dragX = delta
                            dragging = true
                        },
                        onDragCancel = { delta = 0f; settle() },
                        onDragEnd = {
                            val dx = delta
                            delta = 0f
                            val width = rowWidth.toFloat()
                            val direction = when { dx <= -threshold -> 1; dx >= threshold -> -1; else -> 0 }
                            val fromKey = current.key
                            val p = latestPlayer.value
                            val entry = when (direction) { 1 -> miniPlayerNextEntry(p); -1 -> miniPlayerPreviousEntry(p); else -> null }
                            if (entry == null || width <= 0f) settle()
                            else {
                                swipeDirection = direction
                                pendingSwipe = true
                                swipeJob?.cancel()
                                swipeJob = scope.launch {
                                    swipeOffset.snapTo(dragX)
                                    dragging = false
                                    // Slide the neighbour all the way in, then play exactly that queue entry
                                    // so the switch matches the page the finger revealed.
                                    swipeOffset.animateTo(-direction * width, tween(180, easing = FastOutSlowInEasing))
                                    model.playQueueEntry(entry.id)
                                    val changed = withTimeoutOrNull(900) { model.player.first { it.current?.key != fromKey } }
                                    if (changed == null) {
                                        pendingSwipe = false
                                        swipeOffset.animateTo(0f, tween(200, easing = FastOutSlowInEasing))
                                    }
                                }
                            }
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        val p = latestPlayer.value
                        val canNext = miniPlayerCanSwipe(p, 1)
                        val canPrevious = miniPlayerCanSwipe(p, -1)
                        val width = rowWidth.toFloat()
                        delta = (delta + dragAmount).let { if (width > 0f) it.coerceIn(if (canNext) -width else 0f, if (canPrevious) width else 0f) else it }
                        dragX = delta
                    }
                }, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).clipToBounds().onSizeChanged { rowWidth = it.width }) {
                        val width = rowWidth
                        if (width > 0) {
                            val pageWidth = with(LocalDensity.current) { width.toDp() }
                            // requiredWidth centers the three pages inside the viewport, so offset 0 shows
                            // the middle (current) page; the neighbours sit one page to either side.
                            Row(Modifier.requiredWidth(pageWidth * 3).graphicsLayer {
                                translationX = when {
                                    dragging -> dragX
                                    pendingSwipe && anchorKey != current.key -> swipeOffset.value + swipeDirection * width
                                    else -> swipeOffset.value
                                }
                            }, verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(pageWidth).clearAndSetSemantics {}) {
                                    previousTrack?.let { MiniPlayerTrack(it, model, movingCover = null, sharedArtwork = null, openPlayer = openPlayer) }
                                }
                                Box(Modifier.width(pageWidth)) {
                                    MiniPlayerTrack(current, model, player = player, movingCover = movingCover, sharedArtwork = sharedArtwork, openPlayer = openPlayer)
                                }
                                Box(Modifier.width(pageWidth).clearAndSetSemantics {}) {
                                    nextTrack?.let { MiniPlayerTrack(it, model, movingCover = null, sharedArtwork = null, openPlayer = openPlayer) }
                                }
                            }
                        }
                    }
                    Transport(if (player.playing) NativeIcons.Pause else NativeIcons.Play, stringResource(if (player.playing) R.string.native_pause else R.string.native_play)) { model.command("player_toggle") }
                    Transport(NativeIcons.ListMusic, stringResource(R.string.native_queue)) { model.openQueue() }
                    TrackMenu(current, model, share, playbackOptions = true)
                }
                NativePluginActions(model, "playerBar")
                if (player.busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                else LinearWavyProgressIndicator(progress = { (player.position.toFloat() / player.duration.coerceAtLeast(1)).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun MiniPlayerTrack(
    track: Track,
    model: NativeViewModel,
    player: PlayerState? = null,
    movingCover: coil3.Image? = null,
    sharedArtwork: (@Composable (Track) -> Modifier)? = null,
    openPlayer: () -> Unit,
) {
    val active = player != null
    Row(Modifier.fillMaxWidth().then(if (active) Modifier.clickable(onClick = openPlayer).testTag("mini-player-open") else Modifier),
        verticalAlignment = Alignment.CenterVertically) {
        val artworkModifier = if (active) sharedArtwork?.invoke(track) ?: Modifier else Modifier
        Artwork(playerCoverImage(track.artwork), artworkModifier.size(44.dp).then(if (active) Modifier.testTag("mini-player-artwork") else Modifier),
            movingCover = if (active) movingCover else null)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Text(track.title.ifBlank { stringResource(R.string.native_unknown_song) }, style = pluginTextStyle(model, MaterialTheme.typography.bodyLarge), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artists, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (player != null) PlaybackStatus(player, compact = true)
        }
    }
}

internal fun miniPlayerPreviousEntry(player: PlayerState): QueueItem? {
    if (player.queue.size <= 1 || player.order == "shuffle") return null
    return player.entries.getOrNull(player.currentIndex - 1)
        ?: if (player.repeat == "all") player.entries.lastOrNull() else null
}

internal fun miniPlayerNextEntry(player: PlayerState): QueueItem? {
    if (player.queue.size <= 1) return null
    return player.upcoming.firstOrNull()
        ?: if (player.order != "shuffle" && player.repeat == "all") player.entries.firstOrNull() else null
}

internal fun miniPlayerPreviousTrack(player: PlayerState): Track? = miniPlayerPreviousEntry(player)?.track

internal fun miniPlayerNextTrack(player: PlayerState): Track? = miniPlayerNextEntry(player)?.track

internal fun miniPlayerCanSwipe(player: PlayerState, direction: Int): Boolean =
    if (direction > 0) miniPlayerNextEntry(player) != null else miniPlayerPreviousEntry(player) != null

@Composable
internal fun Transport(icon: ImageVector, label: String, action: () -> Unit) {
    NativeIconButton(onClick = action, size = NativeIconButtonSize.Small) { Icon(icon, label) }
}

@Composable
internal fun PlaybackStatus(player: PlayerState, compact: Boolean = false) {
    val status = NativePlayback.status(player)
    status?.let { Text(it.resolve(), Modifier.testTag("playback-status"), color = if (player.phase.endsWith("error")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall, maxLines = if (compact) 2 else 4, overflow = TextOverflow.Ellipsis) }
}

@Composable
internal fun QualityChoices(current: String, selection: SourceSelection?, select: (String) -> Unit) {
    NativePlayback.qualities.forEach { value ->
        val capability = selection?.capabilities?.find { it.quality == value }
        DropdownMenuItem(text = {
            Column {
                Text((if (current == value) "✓ " else "") + stringResource(NativePlayback.qualityLabel(value)))
                if (value == "automatic" && selection?.resolved?.isNotBlank() == true) Text(stringResource(R.string.native_quality_resolved, stringResource(NativePlayback.qualityLabel(selection.resolved))), style = MaterialTheme.typography.bodySmall)
                val restriction = when {
                    capability?.entitlement == "denied" -> R.string.native_quality_membership
                    capability?.resource == "unavailable" -> R.string.native_quality_no_source
                    capability?.client == "unsupported" -> R.string.native_quality_unsupported
                    else -> null
                }
                restriction?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
            }
        }, enabled = capability?.unavailable != true, onClick = { select(value) }, modifier = Modifier.testTag("quality-$value"))
    }
}

@Composable
internal fun QualityPicker(current: String, selection: SourceSelection? = null, enabled: Boolean = true, compact: Boolean = false, select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        val quality = stringResource(NativePlayback.qualityLabel(
            if (compact && !selection?.resolved.isNullOrBlank()) selection!!.resolved else current))
        val label = if (selection?.preview == true) "$quality · ${stringResource(R.string.native_quality_preview)}" else quality
        if (compact) NativeTextButton(enabled = enabled, onClick = { open = true }, modifier = Modifier.testTag("quality-picker"),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Icon(NativeIcons.ChevronDown, null, Modifier.size(16.dp))
        } else NativeOutlinedButton(enabled = enabled, onClick = { open = true }, modifier = Modifier.testTag("quality-picker")) { Text(label) }
        NativeDropdownMenu(open && enabled, { open = false }) { QualityChoices(current, selection) { open = false; select(it) } }
    }
}

@UnstableApi
@Composable
internal fun TrackMenu(track: Track, model: NativeViewModel, share: (Track) -> Unit, queueEntry: QueueItem? = null,
    playbackOptions: Boolean = false, presetLayout: (() -> Unit)? = null, showSleepTimer: Boolean = playbackOptions) {
    var menu by remember(track.key, queueEntry?.id) { mutableStateOf(false) }
    var qualityDialog by remember(track.key) { mutableStateOf(false) }
    var sleepDialog by remember { mutableStateOf(false) }
    val account by model.account.collectAsStateWithLifecycle()
    val favorites by model.favorites.collectAsStateWithLifecycle()
    val pending by model.pendingFavorites.collectAsStateWithLifecycle()
    val player by model.player.collectAsStateWithLifecycle()
    val queueBusy by model.queueBusy.collectAsStateWithLifecycle()
    val qualityBusy by model.qualityBusy.collectAsStateWithLifecycle()
    val favorite = favorites[track.key] ?: track.favorite
    val plugins by model.plugins.state.collectAsStateWithLifecycle()
    val contributions by model.plugins.contributions.collectAsStateWithLifecycle()
    val available = track.providerId == "qqmusic" || plugins.providers.any { it.text("providerId") == track.providerId && it.optBoolean("available") }
    val supportsAccount = plugins.providers.firstOrNull { it.text("providerId") == track.providerId }?.optJSONObject("capabilities")?.optBoolean("account", true) != false
    val isCurrent = queueEntry != null && queueEntry.id == player.currentEntry?.id
    Box {
        NativeIconButton(onClick = { menu = true }, size = NativeIconButtonSize.Small,
            modifier = if (queueEntry != null) Modifier.testTag("queue-menu-${queueEntry.id}") else Modifier) {
            Icon(NativeIcons.EllipsisVertical, stringResource(R.string.native_more_track, track.title.ifBlank { stringResource(R.string.native_unknown_song) }))
        }
        val entries = mutableListOf<TrackMenuEntry>()
        fun add(label: String, enabled: Boolean = true, tag: String = "", icon: androidx.compose.ui.graphics.vector.ImageVector? = null, click: () -> Unit) {
            entries += TrackMenuEntry(label, enabled, tag, icon) { menu = false; click() }
        }
        if (presetLayout != null) {
            add(stringResource(R.string.native_lyric_settings), icon = NativeIcons.Lyrics) { model.navigate(NativeRoute("lyric-settings")) }
            add(stringResource(R.string.native_player_preset_layout), tag = "player-preset-layout", icon = NativeIcons.PresetLayout) { presetLayout() }
        }
        if (playbackOptions) {
            add(stringResource(R.string.native_select_quality), enabled = available && !qualityBusy, icon = NativeIcons.HighQuality) { qualityDialog = true }
        }
        if (showSleepTimer) add(stringResource(R.string.native_sleep_timer), tag = "player-sleep-timer", icon = NativeIcons.Bedtime) { sleepDialog = true }
        if (queueEntry != null && !isCurrent) {
            add(stringResource(R.string.native_play_immediately), enabled = available, icon = NativeIcons.Play) { model.playQueueEntry(queueEntry.id) }
            add(stringResource(R.string.native_play_next), enabled = available && player.authoritative && !queueBusy, icon = NativeIcons.ArrowRight) { model.playNextQueueEntry(queueEntry.id) }
            for ((direction, label) in listOf(-1 to R.string.native_move_up, 1 to R.string.native_move_down)) {
                val target = player.entries.getOrNull(queueEntry.index + direction)
                add(stringResource(label), enabled = target != null && player.authoritative && !queueBusy,
                    icon = if (direction < 0) NativeIcons.ChevronUp else NativeIcons.ChevronDown) {
                    target?.let { model.moveQueueEntry(queueEntry.id, it.id) }
                }
            }
        }
        if (queueEntry == null && (!playbackOptions || presetLayout != null)) {
            add(stringResource(R.string.native_add_queue), enabled = available, icon = NativeIcons.Plus) { model.command("player_add_to_queue", JSONObject().put("track", track.json)) }
        }
        if (supportsAccount) {
            add(stringResource(if (track.key in pending) R.string.native_working else if (favorite) R.string.native_unfavorite else R.string.native_favorite),
                enabled = track.key !in pending && (!account.authenticated || account.canFavorite(track)),
                icon = if (favorite) NativeIcons.HeartFilled else NativeIcons.Heart) { model.favorite(track) }
            add(stringResource(R.string.native_add_playlist), enabled = !account.authenticated || account.canWrite(track), icon = NativeIcons.CirclePlus) { model.openPicker(track) }
        }
        add(stringResource(R.string.native_song_details), enabled = available, icon = NativeIcons.Info) { model.openTrack(track) }
        if (plugins.providers.any { it.text("providerId") == track.providerId && it.optBoolean("available") && it.optJSONObject("capabilities")?.optBoolean("comments") == true }) {
            add(stringResource(R.string.native_comments), icon = NativeIcons.Send) {
                model.navigate(NativeRoute("comments", track.json.optJSONObject("provider")?.text("trackId")?.takeIf(String::isNotBlank) ?: track.id,
                    query = track.title, providerId = track.providerId, profileId = track.profileId))
            }
        }
        add(stringResource(R.string.native_share), enabled = available, icon = NativeIcons.Share2) { share(track) }
        contributions.optJSONArray("track").objects().forEach { action ->
            add(action.text("label"), icon = NativeIcons.Extension) { model.plugins.action(action.text("pluginId"), JSONObject().put("id", action.text("id")).put("slot", "track")) }
        }
        if (queueEntry != null && !isCurrent) {
            add(stringResource(R.string.native_remove_queue), enabled = player.authoritative && !queueBusy, icon = NativeIcons.Trash2) { model.removeQueueEntry(queueEntry.id) }
        }
        NativeMenuPopup(menu, { menu = false }) {
            NativeMenuGroup(0, 1) {
                entries.forEachIndexed { index, entry ->
                    NativeMenuItem(entry.label, entry.onClick, index, entries.size, enabled = entry.enabled,
                        modifier = if (entry.tag.isBlank()) Modifier else Modifier.testTag(entry.tag),
                        leadingIcon = entry.icon?.let { icon -> { Icon(icon, null, Modifier.size(MenuDefaults.LeadingIconSize)) } })
                }
            }
        }
    }
    if (sleepDialog) SleepTimerDialog(model.core) { sleepDialog = false }
    if (qualityDialog) NativeAlertDialog(onDismissRequest = { qualityDialog = false }, title = { Text(stringResource(R.string.native_select_quality)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { QualityChoices(player.selection.requested, player.selection) { qualityDialog = false; model.changeQuality(it, current = true) } } },
        confirmButton = { NativeTextButton(onClick = { qualityDialog = false }) { Text(stringResource(R.string.native_cancel)) } })
}

@Composable
internal fun SongShareDialog(track: Track, close: () -> Unit, share: (Track, SongShareKind) -> Unit) {
    NativeAlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.native_share_song)) }, text = {
        Column { SongShareKind.entries.forEach { kind ->
            NativeTextButton(onClick = { close(); share(track, kind) }, modifier = Modifier.fillMaxWidth().testTag("share-${kind.name}")) { Text(stringResource(kind.label)) }
        } }
    }, confirmButton = { NativeTextButton(onClick = close) { Text(stringResource(R.string.native_cancel)) } })
}

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
internal fun QueueSheet(model: NativeViewModel, share: (Track) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val player by model.player.collectAsStateWithLifecycle()
    val sheetHeight = (LocalConfiguration.current.screenHeightDp / 2).dp
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 1f)) {
        Column(Modifier.fillMaxWidth().height(sheetHeight).testTag("queue-surface")) {
            Text(stringResource(R.string.native_queue_count, player.queue.size),
                Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                style = MaterialTheme.typography.titleLarge)
            Queue(model, share, Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@UnstableApi
@Composable
internal fun Queue(model: NativeViewModel, share: (Track) -> Unit, modifier: Modifier = Modifier) {
    val player by model.player.collectAsStateWithLifecycle()
    val latest by rememberUpdatedState(player)
    val busy by model.queueBusy.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    var draggedId by remember { mutableStateOf<String?>(null) }
    var dragCenter by remember { mutableFloatStateOf(0f) }
    var targetId by remember { mutableStateOf<String?>(null) }
    fun updateTarget() {
        val visible = list.layoutInfo.visibleItemsInfo
        targetId = visible.firstOrNull { item -> item.key in latest.upcomingIds && dragCenter >= item.offset && dragCenter <= item.offset + item.size }?.key as? String
    }
    fun finishDrag(commit: Boolean) {
        if (commit && draggedId != null && targetId != null) model.moveQueueEntry(draggedId!!, targetId!!)
        draggedId = null
        targetId = null
    }
    LaunchedEffect(draggedId) {
        while (isActive && draggedId != null) {
            val layout = list.layoutInfo
            val edge = 100f
            val scroll = when {
                dragCenter < layout.viewportStartOffset + edge -> -18f
                dragCenter > layout.viewportEndOffset - edge -> 18f
                else -> 0f
            }
            if (scroll != 0f) { list.scrollBy(scroll); updateTarget() }
            delay(16)
        }
    }
    LaunchedEffect(player.entryIds, player.currentIndex, busy) {
        if (draggedId != null && (busy || draggedId !in player.upcomingIds)) finishDrag(false)
    }
    Column(modifier.fillMaxSize()) {
    LazyColumn(Modifier.weight(1f).fillMaxWidth().pluginRegion(model, "queue").testTag("queue-list"), state = list, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        player.currentEntry?.let { entry ->
            item("current") {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)) {
                    QueueRow(entry, model, share, true)
                }
            }
        }
        item("next-heading") {
            Text(stringResource(R.string.native_up_next, player.upcoming.size), Modifier.padding(start = 8.dp, top = 20.dp, bottom = 8.dp),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            if (player.upcoming.isEmpty()) Text(stringResource(R.string.native_queue_empty), Modifier.padding(vertical = 16.dp))
        }
        items(player.upcoming, key = { it.id }) { entry ->
            val dragging = draggedId == entry.id
            Row(Modifier.fillMaxWidth().zIndex(if (dragging) 1f else 0f).graphicsLayer {
                val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == entry.id }
                translationY = if (dragging && item != null) dragCenter - item.offset - item.size / 2f else 0f
                alpha = if (dragging) 0.85f else 1f
            }
                .clip(MaterialTheme.shapes.medium)
                .background(if (targetId == entry.id || dragging) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { QueueRow(entry, model, share, false) }
                val moveLabel = stringResource(R.string.native_move_track, entry.track.title)
                Box(Modifier.size(48.dp).testTag("queue-drag-${entry.id}").semantics { contentDescription = moveLabel }
                    .pointerInput(entry.id, busy, player.authoritative) {
                        if (!busy && player.authoritative) detectDragGestures(onDragStart = {
                            list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == entry.id }?.let { visible ->
                                draggedId = entry.id; dragCenter = visible.offset + visible.size / 2f; targetId = entry.id
                            }
                        }, onDragCancel = { finishDrag(false) }, onDragEnd = { finishDrag(true) }) { change, delta ->
                            change.consume(); dragCenter += delta.y; updateTarget()
                        }
                    }, contentAlignment = Alignment.Center) { Icon(NativeIcons.GripHorizontal, null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)) }
            }
        }
    }
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        PlaybackModeControl(player, model, textButton = true)
        IconButton(onClick = { model.openPlayer() }, modifier = Modifier.testTag("queue-open-player")) {
            Icon(NativeIcons.ListMusic, stringResource(R.string.native_queue_open_player))
        }
    }
    }
}

@UnstableApi
@Composable
private fun QueueRow(entry: QueueItem, model: NativeViewModel, share: (Track) -> Unit, current: Boolean) {
    val track = entry.track
    val available = nativeProviderAvailable(model, track.providerId)
    Row(Modifier.fillMaxWidth().testTag("queue-row-${entry.id}").clickable(enabled = available,
        onClickLabel = if (current) null else stringResource(R.string.native_play_track, track.title)) {
        if (current) model.openPlayer() else model.playQueueEntry(entry.id)
    }.heightIn(min = 72.dp).padding(start = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(track.artwork, Modifier.size(48.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (current) Text(stringResource(R.string.native_now_playing), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            Text(track.title, style = MaterialTheme.typography.bodyLarge, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            if (available) Text(track.artists,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Text(stringResource(R.string.native_unsupported_provider), style = MaterialTheme.typography.bodySmall)
        }
        TrackMenu(track, model, share, queueEntry = entry)
    }
}

@UnstableApi
@Composable
internal fun PresetNowPlaying(model: NativeViewModel, share: (Track) -> Unit) {
    val player by model.player.collectAsStateWithLifecycle()
    val lyrics by model.lyrics.collectAsStateWithLifecycle()
    val qualityBusy by model.qualityBusy.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    val favorites by model.favorites.collectAsStateWithLifecycle()
    val pending by model.pendingFavorites.collectAsStateWithLifecycle()
    val track = player.current
    val preferences by model.preferences.collectAsStateWithLifecycle()
    val pluginState by model.plugins.state.collectAsStateWithLifecycle()
    val pluginScene = pluginState.resources.optJSONArray("scenes").objects().firstOrNull { pluginSceneId(it) == preferences.lyricPresets.selectedId }
    if (pluginScene != null) { NativePluginScene(model, pluginScene, Modifier.fillMaxSize()); return }
    val preset = preferences.lyricPresets.current()
    val available = track?.let { nativeProviderAvailable(model, it.providerId) } ?: false
    val lyricClock = rememberLyricClock(player)
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    if (track == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.native_select_song)) }; return }
    val progressLabel = stringResource(R.string.native_progress)
    val controls: @Composable () -> Unit = {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        val controlsWidth = (maxWidth - 32.dp).coerceAtLeast(0.dp)
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val paneWidth = maxWidth
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
            preset.visibleHeaderLayers().forEach { layer ->
                when (layer) {
                    NativeLyricHeaderLayer.Artwork -> Artwork(track.artwork,
                        Modifier.nativeHeaderOffset(preset, layer, paneWidth).zIndex(preset.headerZ(layer)).testTag("player-artwork")
                            .size(((if (wide) 128f else 150f) * preset.artworkScale).dp)
                            .then(if (preset.layout == "vinyl") Modifier.clip(CircleShape) else Modifier))
                    NativeLyricHeaderLayer.Metadata -> Column(Modifier.nativeHeaderOffset(preset, layer, paneWidth)
                            .widthIn(max = paneWidth * (1f - 2f * kotlin.math.abs(preset.metadataOffsetX)) / maxOf(1f, preset.metadataScale))
                            .graphicsLayer { scaleX = preset.metadataScale; scaleY = preset.metadataScale }
                            .zIndex(preset.headerZ(layer))
                            .testTag("player-metadata"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(track.title.ifBlank { stringResource(R.string.native_unknown_song) },
                            Modifier.clickable(enabled = available) {
                                model.openTrack(track)
                            }, style = MaterialTheme.typography.titleLarge, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        if (available)
                            EntityLinks(track.artistLinks + listOfNotNull(track.albumLink), model, compact = true)
                        else Text(stringResource(R.string.native_unsupported_provider))
                    }
                    NativeLyricHeaderLayer.Lyrics, NativeLyricHeaderLayer.Transport -> Unit
                }
            }
                    Spacer(Modifier.height((160f * maxOf(0f,
                        if (preset.showArtwork) preset.artworkOffsetY else 0f,
                        if (preset.showMetadata) preset.metadataOffsetY else 0f)).dp))
                }
            }
            Column(Modifier.nativeTransportTransform(preset, controlsWidth)
                .zIndex(1f).testTag("player-transport"), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var seeking by remember(player.currentEntry?.id, track.key) { mutableStateOf<Float?>(null) }
            val sliderState = remember(player.duration) {
                SliderState(value = seeking ?: player.position.coerceIn(0, player.duration).toFloat(), steps = 0,
                    trackRange = 0f..player.duration.coerceAtLeast(1).toFloat())
            }
            LaunchedEffect(seeking, player.position, player.duration) {
                if (seeking == null) sliderState.value = player.position.coerceIn(0, player.duration).toFloat()
            }
            Slider(state = sliderState, onValueChange = { seeking = it; sliderState.value = it }, enabled = player.duration > 0,
                onValueChangeFinished = {
                    seeking?.let { model.command("player_seek", JSONObject().put("positionMs", it.toLong())) }; seeking = null
                }, modifier = Modifier.semantics { contentDescription = progressLabel })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(formatTime(seeking?.toLong() ?: player.position)); Text(formatTime(player.duration)) }
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
                Transport(NativeIcons.SkipBack, stringResource(R.string.native_previous)) { model.command("player_previous") }
                NativeFilledTonalButton(onClick = { model.command("player_toggle") }) { Text(stringResource(if (player.playing) R.string.native_pause else R.string.native_play)) }
                Transport(NativeIcons.SkipForward, stringResource(R.string.native_next)) { model.command("player_next") }
                IconButton(onClick = { model.openQueue() }) { Icon(NativeIcons.Menu, stringResource(R.string.native_queue)) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                NativeTextButton(onClick = {
                    val mode = when (player.mode) { "sequential" -> "shuffle"; "shuffle" -> "repeat-one"; else -> "sequential" }
                    model.command("player_set_primary_playback_mode", JSONObject().put("mode", mode))
                }, modifier = Modifier.testTag("playback-mode")) { Text(stringResource(when (player.mode) { "shuffle" -> R.string.native_shuffle; "repeat-one" -> R.string.native_repeat_one; else -> R.string.native_sequential })) }
                QualityPicker(player.selection.requested, player.selection, enabled = available && !qualityBusy) { model.changeQuality(it, current = true) }
                val favorite = favorites[track.key] ?: track.favorite
                NativeIconButton(enabled = track.key !in pending && (!account.authenticated || account.canFavorite(track)),
                    onClick = { model.favorite(track) }, size = NativeIconButtonSize.Small) {
                    if (track.key in pending) CircularWavyProgressIndicator(Modifier.size(20.dp), stroke = with(LocalDensity.current) { Stroke(width = 2.dp.toPx()) })
                    else Icon(if (favorite) NativeIcons.HeartFilled else NativeIcons.Heart, stringResource(if (favorite) R.string.native_unfavorite else R.string.native_favorite))
                }
                TrackMenu(track, model, share, showSleepTimer = true)
                NativeTextButton(onClick = { model.navigate(NativeRoute("lyric-settings")) }) { Text(stringResource(R.string.native_lyric_settings)) }
            }
            if (qualityBusy || player.busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            if (player.quality.isNotBlank()) Text(stringResource(R.string.native_current_quality, stringResource(NativePlayback.qualityLabel(player.quality))), style = MaterialTheme.typography.bodySmall)
            PlaybackStatus(player)
            if (player.phase.endsWith("error") && player.retryable) NativeTextButton(onClick = { model.command("player_play") }) { Text(stringResource(R.string.native_retry)) }
            }
            if (preset.transportOffsetY > 0f) Spacer(Modifier.height((160f * preset.transportOffsetY).dp))
        }
        }
    }
    val lyricSeek: (Long) -> Unit = { model.command("player_seek", JSONObject().put("positionMs", it)) }
    NativeLyricLayout(preset, wide, Modifier.testTag("player-layout-${preset.layout}"), controls) { modifier ->
        LyricList(lyrics, lyricClock, preferences.lyrics, lyricSeek, modifier,
            playing = player.playing && player.phase == "playing")
    }
}

private class TrackMenuEntry(
    val label: String,
    val enabled: Boolean = true,
    val tag: String = "",
    val icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    val onClick: () -> Unit,
)
