package org.yaqmc.android.nativeui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import android.os.Build
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import org.yaqmc.android.R
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sin

private const val LYRIC_CLOCK_DEADBAND_MS = 6L
private const val LYRIC_CLOCK_SLEW_HORIZON_MS = 500.0
private const val LYRIC_CLOCK_MAX_SLEW = 0.12
private const val LYRIC_CLOCK_HARD_CORRECTION_MS = 250L

/**
 * Continuous playback clock for the lyric animation, modelled on the reference native/Web AMLL
 * players (LyricKt's LyricPlaybackClock and AMLL-DroidMate's rAF clock).
 *
 * Core reports its position only every few hundred milliseconds. Replacing the clock's value on
 * every report copies that sampling jitter into the animation: word motion runs smoothly for a
 * few frames and then stalls or jumps when the next report lands. This clock instead projects a
 * continuous 1x ramp and lets ordinary reports adjust only its *rate* (at most ±12%, rebased at
 * the sample instant so the value itself never jumps). Samples inside the 6 ms deadband are
 * ignored, and only a disagreement beyond 250 ms, a seek, replaces the anchor.
 */
internal class LyricClock {
    private var anchored = false
    private var baseMs = 0.0
    private var baseAtNanos = 0L
    private var rate = 1.0

    fun reset(positionMs: Long, nowNanos: Long) {
        baseMs = positionMs.toDouble()
        baseAtNanos = nowNanos
        rate = 1.0
        anchored = true
    }

    fun valueAt(nowNanos: Long): Long {
        if (!anchored) return 0L
        return (baseMs + (nowNanos - baseAtNanos) / 1_000_000.0 * rate).roundToLong().coerceAtLeast(0L)
    }

    /**
     * Feeds a Core sample captured [sampleAgeMs] before [nowNanos] that reports [samplePositionMs].
     * The projected value is kept untouched; only the rate changes, so the motion has no step.
     */
    fun sync(samplePositionMs: Long, sampleAgeMs: Long, nowNanos: Long) {
        val sampleNowMs = samplePositionMs + sampleAgeMs
        if (!anchored) {
            reset(sampleNowMs, nowNanos)
            return
        }
        val projected = baseMs + (nowNanos - baseAtNanos) / 1_000_000.0 * rate
        val error = sampleNowMs - projected
        if (abs(error) >= LYRIC_CLOCK_HARD_CORRECTION_MS) {
            reset(sampleNowMs, nowNanos)
            return
        }
        val adjusted = if (abs(error) <= LYRIC_CLOCK_DEADBAND_MS) {
            1.0
        } else {
            (1.0 + error / LYRIC_CLOCK_SLEW_HORIZON_MS)
                .coerceIn(1.0 - LYRIC_CLOCK_MAX_SLEW, 1.0 + LYRIC_CLOCK_MAX_SLEW)
        }
        if (adjusted != rate) {
            baseMs = projected
            baseAtNanos = nowNanos
            rate = adjusted
        }
    }
}

@Composable
internal fun rememberLyricClock(player: PlayerState): State<Long> {
    val result = remember { mutableLongStateOf(player.position) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latest = rememberUpdatedState(player)
    // Only restart on track/transport changes. Core samples arrive every few hundred milliseconds;
    // restarting this effect for each of them moved the clock write out of the frame callback,
    // which made the renderer occasionally see a skipped and then a doubled step.
    LaunchedEffect(player.currentEntry?.id, player.current?.key, player.playing, player.phase, lifecycle) {
        val running = player.playing && player.phase == "playing"
        result.longValue = player.position
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!running) {
                // Paused: follow seeks directly, without a frame loop.
                snapshotFlow { latest.value.position }.collect { result.longValue = it }
                return@repeatOnLifecycle
            }
            val startedNanos = System.nanoTime()
            val startedWall = System.currentTimeMillis()
            val clock = LyricClock().apply { reset(player.position, startedNanos) }
            var lastSampledAt = Long.MIN_VALUE
            var lastSamplePosition = Long.MIN_VALUE
            while (isActive) {
                withFrameNanos { frameNanos ->
                    val current = latest.value
                    // Core samples are wall-clock stamped when read; feed each one exactly once and
                    // let the clock decide whether it is noise, drift or a seek. Between samples
                    // the vsync timestamp alone advances the position at a constant rate.
                    if (current.sampledAt != lastSampledAt || current.position != lastSamplePosition) {
                        lastSampledAt = current.sampledAt
                        lastSamplePosition = current.position
                        val frameWall = startedWall + (frameNanos - startedNanos) / 1_000_000L
                        val sampleAgeMs = if (current.sampledAt > 0L) {
                            (frameWall - current.sampledAt).coerceIn(0L, 2_000L)
                        } else {
                            0L
                        }
                        clock.sync(current.position, sampleAgeMs, frameNanos)
                    }
                    val value = clock.valueAt(frameNanos)
                    val duration = current.duration
                    result.longValue = if (duration > 0L) value.coerceAtMost(duration) else value
                }
            }
        }
    }
    return result
}

@Composable
internal fun LyricList(
    lyrics: Lyrics, clock: State<Long>, settings: NativeLyricPreferences,
    seek: (Long) -> Unit, modifier: Modifier = Modifier, baseSize: Float? = null, fadeEdges: Boolean = false,
    playing: Boolean = true,
) = key(lyrics.songId) {
    if (lyrics.synchronized && lyrics.lines.any { it.start != null }) {
        AmllLyricList(lyrics, clock, playing, settings, seek, modifier, baseSize, fadeEdges)
    } else {
        LegacyLyricList(lyrics, clock, settings, seek, modifier, baseSize, fadeEdges)
    }
}

@Composable
private fun LegacyLyricList(
    lyrics: Lyrics, clock: State<Long>, settings: NativeLyricPreferences,
    seek: (Long) -> Unit, modifier: Modifier = Modifier, baseSize: Float? = null, fadeEdges: Boolean = false,
) {
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var following by remember { mutableStateOf(true) }
    val active by remember(lyrics, settings.timingOffsetMs) { derivedStateOf { lyrics.activeIndex(clock.value, settings.timingOffsetMs) } }
    LaunchedEffect(dragged) {
        if (dragged) following = false
        else if (!following) { snapshotFlow { list.isScrollInProgress }.first { !it }; delay(4000); following = true }
    }
    LaunchedEffect(lyrics) { following = true }
    BoxWithConstraints(modifier.fillMaxHeight().testTag("lyrics-viewport")) {
        val anchor = with(LocalDensity.current) { (maxHeight * 0.35f).roundToPx() }
        // Song-keyed list state starts at zero; keep a single coroutine responsible for scrolling.
        LaunchedEffect(lyrics, active, following, anchor) {
            if (following && active >= 0) {
                if (settings.spring) list.animateScrollToItem(active, -anchor)
                else list.scrollToItem(active, -anchor)
            }
        }
        val size = (baseSize ?: (maxHeight.value * 0.085f).coerceIn(22f, 48f)) * settings.fontScale
        val edgeFade = if (fadeEdges) Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.06f to Color.Black,
                    0.94f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            } else Modifier
        LazyColumn(Modifier.fillMaxSize().then(edgeFade), state = list,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = maxHeight * 0.6f),
            verticalArrangement = Arrangement.spacedBy((size * 0.55f).dp)) {
            if (lyrics.lines.isEmpty()) item { Text(stringResource(R.string.native_no_lyrics), style = MaterialTheme.typography.titleLarge) }
            itemsIndexed(lyrics.lines, key = { index, _ -> index }) { index, line ->
                val selected = index == active
                val passed by remember(lyrics, index, following, settings.timingOffsetMs) { derivedStateOf {
                    following && lyrics.synchronized && line.start != null && lyrics.end(index) <= lyrics.time(clock.value, settings.timingOffsetMs)
                } }
                val focus by animateFloatAsState(if (selected) 1f else 0f,
                    animationSpec = if (settings.spring) spring(stiffness = 220f, dampingRatio = 0.8f) else tween(180), label = "lyric-focus")
                val blur = if (settings.blur && active >= 0 && !selected && following) (abs(index - active).coerceAtMost(3) * 0.7f).dp else 0.dp
                // Pre-Android 12 Compose blur is a no-op. Blur the text ink with an
                // unshifted text shadow while keeping the original text semantics and wrapping.
                val legacyBlur = if (Build.VERSION.SDK_INT < 31) with(LocalDensity.current) {
                    blur.toPx()
                } else 0f
                val legacySoft = legacyBlur > 0f
                val shadow = if (legacySoft) Shadow(
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.60f),
                    offset = Offset.Zero, blurRadius = legacyBlur.coerceAtLeast(1f),
                ) else null
                // Keep list indices stable when hiding sung lines; manual browsing reveals them.
                val hidden = settings.hidePassed && passed
                Column(Modifier.fillMaxWidth().testTag("lyric-line-$index")
                    .graphicsLayer { alpha = if (hidden) 0f else 1f; scaleX = if (settings.scale) 0.94f + focus * 0.06f else 1f; scaleY = scaleX }
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(blur) else Modifier)
                    .clickable(enabled = !hidden && lyrics.seekPosition(index, settings.timingOffsetMs) != null) {
                        lyrics.seekPosition(index, settings.timingOffsetMs)?.let(seek); following = true
                    }.then(if (hidden) Modifier.clearAndSetSemantics {} else Modifier.semantics { this.selected = selected })
                    .padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TimedLyricText(line, selected, lyrics, clock, settings, size, shadow)
                    if (showLyricSecondary(settings.translation, line.translation, line.text, false))
                        Text(line.translation, fontSize = (size * 0.55f).sp, lineHeight = (size * 0.55f * settings.lineHeight).sp,
                            color = if (legacySoft) Color.Transparent else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
                            style = TextStyle(shadow = shadow))
                    if (showLyricSecondary(settings.romanization, line.romanization, line.text, true))
                        Text(line.romanization, fontSize = (size * 0.5f).sp, lineHeight = (size * 0.5f * settings.lineHeight).sp,
                            color = if (legacySoft) Color.Transparent else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.72f),
                            style = TextStyle(shadow = shadow))
                }
            }
        }
        if (!following && lyrics.synchronized) NativeFilledTonalButton(onClick = { following = true },
            modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp).testTag("lyrics-follow")) { Text(stringResource(R.string.native_lyrics_follow)) }
    }
}

private data class WordRun(val span: LyricWordSpan, val rects: List<Rect>, val width: Float, val rtl: Boolean) {
    val path = Path().apply { rects.forEach(::addRect) }
}

/** Text stays a single layout: wrapping, spaces, CJK and accessibility match the unpainted text. */
@Composable
private fun TimedLyricText(line: LyricLine, selected: Boolean, lyrics: Lyrics, clock: State<Long>,
    settings: NativeLyricPreferences, size: Float, legacyShadow: Shadow? = null) {
    var layout by remember(line.text) { mutableStateOf<TextLayoutResult?>(null) }
    val spans = remember(line, lyrics.wordSynchronized) { if (lyrics.wordSynchronized) line.wordSpans() else emptyList() }
    val runs = remember(layout, spans) { layout?.let { measured -> spans.map { span ->
        val rects = (span.start until span.end).groupBy { measured.getLineForOffset(it) }.values.map { offsets ->
            offsets.map { measured.getBoundingBox(it) }.reduce { a, b ->
                Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
            }
        }
        WordRun(span, rects, rects.sumOf { it.width.toDouble() }.toFloat(), measured.getBidiRunDirection(span.start) == ResolvedTextDirection.Rtl)
    } }.orEmpty() }
    val foreground = MaterialTheme.colorScheme.primary
    val base = MaterialTheme.colorScheme.onBackground.copy(alpha = if (selected) 0.65f else 0.55f)
    val jumpHeight = with(LocalDensity.current) { 4.dp.toPx() }
    Box {
        Text(line.text, Modifier.fillMaxWidth(), fontSize = size.sp, lineHeight = (size * settings.lineHeight).sp,
            fontWeight = FontWeight(settings.fontWeight), color = if (legacyShadow != null) Color.Transparent else if (selected && runs.isNotEmpty()) Color.Transparent else if (selected) foreground else base,
            style = TextStyle(shadow = legacyShadow),
            onTextLayout = { layout = it })
        if (selected && runs.isNotEmpty()) Canvas(Modifier.matchParentSize()) {
            val measured = layout ?: return@Canvas
            val time = lyrics.time(clock.value, settings.timingOffsetMs)
            val jumping = if (settings.wordEffect == "jump") runs.filter { time > it.span.word.start && time < it.span.word.end } else emptyList()
            val cutouts = Path().apply { jumping.forEach { run -> run.rects.forEach(::addRect) } }
            clipPath(cutouts, ClipOp.Difference) { drawText(measured, color = base) }
            for (run in runs) {
                val progress = run.span.word.progress(time)
                if (progress <= 0f) continue
                val lift = if (run in jumping) sin(progress * Math.PI).toFloat() * jumpHeight else 0f
                translate(top = -lift) {
                    if (lift > 0f) clipPath(run.path) { drawText(measured, color = base) }
                    var consumed = 0f
                    for (rect in run.rects) {
                        val fade = (run.width * settings.fadeWidth * 0.25f).coerceAtLeast(1f)
                        val front = progress * (run.width + fade) - consumed
                        val edge = if (run.rtl) rect.right - front else rect.left + front
                        val brush = Brush.linearGradient(
                            colors = listOf(foreground, foreground.copy(alpha = 0f)),
                            start = Offset(edge + if (run.rtl) fade else -fade, 0f), end = Offset(edge, 0f),
                        )
                        // The accessible Text uses transparent ink. Override its inherited alpha.
                        clipPath(Path().apply { addRect(rect) }) { drawText(measured, brush = brush, alpha = 1f) }
                        consumed += rect.width
                    }
                }
            }
        }
    }
}
