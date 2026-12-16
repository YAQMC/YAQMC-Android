@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package org.yaqmc.android.nativeui

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.yaqmc.android.R

private val SpotlightTextShadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1f), 10f)

/** 首排 spotlight 海报卡: 取色模糊背景 + 底部方形封面 + 顶部标题 + 底部滚动首曲预告. */
@Composable
internal fun SpotlightCard(card: CatalogItem, model: NativeViewModel, modifier: Modifier,
    homeArtworkViewport: HomeArtworkViewport?, enabled: Boolean) {
    val preparingCard by model.preparingCard.collectAsStateWithLifecycle()
    val failedCard by model.failedCard.collectAsStateWithLifecycle()
    val preparing = preparingCard == card.playbackKey
    val failure = failedCard?.takeIf { it.first == card.playbackKey }?.second
    val canOpen = enabled && card.navigable && !preparing
    val title = card.titleText?.resolve() ?: card.title
    val subtitle = card.subtitleText?.resolve() ?: card.subtitle
    val caption = remember(card.json) {
        card.json.optJSONArray("tracks")?.objects()?.firstOrNull()?.let { raw ->
            val track = Track(raw)
            if (track.artists.isNotBlank()) "${track.title} - ${track.artists}" else track.title
        }.orEmpty()
    }
    fun open() { if (card.continuation != null) model.playCard(card) else model.open(card) }

    Box(modifier.aspectRatio(0.75f).clip(MaterialTheme.shapes.largeIncreased).background(MaterialTheme.colorScheme.scrim)) {
        Artwork(card.artworkImage, Modifier.matchParentSize()
            .graphicsLayer { scaleX = 1.4f; scaleY = 1.4f }
            .blur(26.dp), homeArtworkViewport)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to MaterialTheme.colorScheme.scrim.copy(alpha = 0.3f), 0.45f to Color.Transparent)))
        Artwork(card.artworkImage, Modifier.align(Alignment.BottomCenter).fillMaxWidth().aspectRatio(1f)
            .fadeTopIntoBlur(), homeArtworkViewport)
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.46f)
            .background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f)))))
        Box(Modifier.matchParentSize().clickable(enabled = canOpen) { open() })
        Column(Modifier.align(Alignment.TopStart).padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, shadow = SpotlightTextShadow))
            if (subtitle.isNotBlank()) Text(subtitle, color = Color.White.copy(alpha = 0.85f), maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall.copy(shadow = SpotlightTextShadow))
        }
        if (caption.isNotBlank()) Text(caption, Modifier.align(Alignment.BottomStart)
            .padding(start = 14.dp, end = 62.dp, bottom = 14.dp).basicMarquee(iterations = Int.MAX_VALUE),
            color = Color.White, maxLines = 1, softWrap = false,
            style = MaterialTheme.typography.labelSmall.copy(shadow = SpotlightTextShadow))
        failure?.let { error -> Text(error.resolve(), Modifier.align(Alignment.BottomStart).fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer).padding(start = 12.dp, end = 56.dp, top = 8.dp, bottom = 8.dp)
            .testTag("card-error-${card.playbackKey}"), color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.labelSmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        NativeFilledIconButton(onClick = { model.playCard(card) }, enabled = enabled && !preparing,
            size = NativeIconButtonSize.Small,
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).testTag("card-play-${card.playbackKey}"),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
            if (preparing) CircularWavyProgressIndicator(Modifier.size(20.dp).testTag("card-preparing-${card.playbackKey}"),
                color = MaterialTheme.colorScheme.onPrimaryContainer, stroke = with(LocalDensity.current) { androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()) })
            else if (failure != null) Icon(Icons.Default.Refresh, stringResource(R.string.native_retry))
            else Icon(Icons.Default.PlayArrow, stringResource(R.string.native_play_card, title))
        }
    }
}

private fun Modifier.fadeTopIntoBlur(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(brush = Brush.verticalGradient(0f to Color.Transparent, 0.34f to Color.Black, 1f to Color.Black),
            blendMode = BlendMode.DstIn)
    }

/** 首页推荐区段: 仿桌面端 QQ 音乐的三行一列横向滑动布局. */
@Composable
internal fun RadarRecommendationGrid(tracks: List<Track>, model: NativeViewModel, share: (Track) -> Unit,
    homeArtworkViewport: HomeArtworkViewport?, enabled: Boolean, continuation: String?) {
    if (tracks.isEmpty()) return
    val player by model.player.collectAsStateWithLifecycle()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columnWidth = (maxWidth - 36.dp).coerceAtLeast(220.dp)
        val listState = rememberLazyListState()
        LazyRow(Modifier.fillMaxWidth().testTag("radar-pager"), state = listState,
            flingBehavior = rememberSnapFlingBehavior(lazyListState = listState, snapPosition = SnapPosition.Start),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(tracks.chunked(3)) { index, column ->
                Column(Modifier.width(columnWidth).testTag("radar-column-$index"),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    column.forEach { track ->
                        RadarTrackRow(track, model, share, homeArtworkViewport, enabled,
                            active = player.current?.key == track.key,
                            play = { model.playTrack(tracks, track, continuation) })
                    }
                }
            }
        }
    }
}

@Composable
private fun RadarTrackRow(track: Track, model: NativeViewModel, share: (Track) -> Unit,
    homeArtworkViewport: HomeArtworkViewport?, enabled: Boolean, active: Boolean, play: () -> Unit) {
    val favorites by model.favorites.collectAsStateWithLifecycle()
    val pending by model.pendingFavorites.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    val favorite = favorites[track.key] ?: track.favorite
    val background = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(background)
        .clickable(enabled = enabled, onClick = play).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Artwork(track.artworkImage, Modifier.size(52.dp), homeArtworkViewport)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title.ifBlank { stringResource(R.string.native_unknown_song) }, maxLines = 1,
                overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            NativePluginSongBadges(model, track)
            Text(track.artists, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        NativeIconButton(enabled = enabled && track.key !in pending && (!account.authenticated || account.canFavorite(track)),
            onClick = { model.favorite(track) }, size = NativeIconButtonSize.Small,
            modifier = Modifier.testTag("radar-favorite-${track.key}")) {
            when {
                track.key in pending -> CircularWavyProgressIndicator(Modifier.size(18.dp),
                    stroke = with(LocalDensity.current) { androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()) })
                favorite -> Icon(Icons.Default.Favorite, stringResource(R.string.native_unfavorite),
                    tint = MaterialTheme.colorScheme.error)
                else -> Icon(Icons.Default.FavoriteBorder, stringResource(R.string.native_favorite))
            }
        }
        if (enabled) TrackMenu(track, model, share)
    }
}
