package org.yaqmc.android.media

import android.content.Context
import android.content.SharedPreferences
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.proify.lyricon.lyric.model.LyricWord as LyriconWord
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song as LyriconSong
import io.github.proify.lyricon.provider.LyriconFactory
import io.github.proify.lyricon.provider.LyriconProvider
import io.github.proify.lyricon.provider.ProviderLogo
import io.github.proify.lyricon.provider.service.addConnectionListener
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject
import org.yaqmc.android.BuildConfig
import org.yaqmc.android.R
import org.yaqmc.android.core.CoreManager
import org.yaqmc.android.nativeui.Lyrics
import org.yaqmc.android.nativeui.NativeLyricPreferences
import org.yaqmc.android.nativeui.NativeModels
import org.yaqmc.android.nativeui.objects
import org.yaqmc.android.nativeui.text

/**
 * Lyricon (词幕) 歌词提供端。
 *
 * 开启后把 YAQMC 的当前曲目、歌词与播放位置同步给 Lyricon 中心服务（SystemUI）。
 * 播放位置走 MediaSession `PlaybackState` 驱动：只在切歌、播放/暂停、seek 或歌词设置
 * 变化时发送一次，由中心服务按 elapsedRealtime 推算实时位置，避免高频轮询。
 */
internal class LyriconOutput(
    context: Context,
    private val preferences: SharedPreferences,
) : CoreManager.Callback {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lyricsRequestSerial = AtomicLong()
    private var enabled = false
    private var provider: LyriconProvider? = null
    private var lyricPreferences = readLyricPreferences()
    private var activeTrackKey: String? = null
    private var activeTrack: JSONObject? = null
    private var activeLyrics: Lyrics? = null
    private var lastSnapshot: JSONObject? = null
    private var hasPushedState = false
    private var lastPushedPlaying = false
    private var lastPushedMediaPosition = 0L
    private var lastPushedAtElapsed = 0L

    fun setEnabled(value: Boolean) {
        if (value == enabled) return
        enabled = value
        if (value) {
            CoreManager.addCallback(this)
            registerProvider()
            requestSnapshot()
        } else {
            CoreManager.removeCallback(this)
            releaseProvider()
            resetTrack()
        }
    }

    fun onLyricPreferencesChanged() {
        if (!enabled) return
        lyricPreferences = readLyricPreferences()
        activeLyrics?.let(::publishSong)
        repushState()
    }

    fun release() {
        setEnabled(false)
        mainHandler.removeCallbacksAndMessages(null)
    }

    override fun onCoreResponse(id: Long, json: String) = Unit

    override fun onCoreEvent(sequence: Long, channel: String, json: String) {
        if (!enabled || channel != "player://snapshot") return
        val snapshot = runCatching { JSONObject(json) }.getOrNull() ?: return
        mainHandler.post { if (enabled) handleSnapshot(snapshot) }
    }

    private fun requestSnapshot() {
        runCatching {
            CoreManager.invoke("player_snapshot", "{}", onResponse = { json ->
                val result = runCatching { JSONObject(json).optJSONObject("result") }.getOrNull()
                if (result != null) mainHandler.post { if (enabled) handleSnapshot(result) }
            })
        }
    }

    private fun registerProvider() {
        if (provider != null) return
        val logo = runCatching { ProviderLogo.fromDrawable(appContext, R.drawable.yaqmc_lyricon_logo) }.getOrNull()
        val created = runCatching { LyriconFactory.createProvider(appContext, logo = logo) }.getOrNull()
        if (created == null) {
            log("createProvider failed")
            return
        }
        provider = created
        runCatching { created.register() }
        runCatching {
            created.service.addConnectionListener {
                onConnected { log("connected") }
                onReconnected {
                    log("reconnected")
                    mainHandler.post { if (enabled) repushState() }
                }
                onDisconnected { log("disconnected") }
                onConnectTimeout { log("connect timeout") }
            }
        }
        log("provider registered status=${runCatching { created.service.connectionStatus }.getOrNull()}")
    }

    private fun releaseProvider() {
        val current = provider ?: return
        provider = null
        runCatching { current.player.setPlaybackState(false) }
        runCatching { current.unregister() }
        runCatching { current.destroy() }
    }

    private fun resetTrack() {
        activeTrackKey = null
        activeTrack = null
        activeLyrics = null
        lastSnapshot = null
        hasPushedState = false
        lastPushedPlaying = false
        lastPushedMediaPosition = 0L
        lastPushedAtElapsed = 0L
        lyricsRequestSerial.incrementAndGet()
    }

    private fun handleSnapshot(snapshot: JSONObject) {
        lastSnapshot = snapshot
        val queue = snapshot.optJSONArray("queue")
        val track = queue?.optJSONObject(currentIndex(snapshot, queue))
        if (track == null) {
            if (activeTrackKey != null) {
                activeTrackKey = null
                activeTrack = null
                activeLyrics = null
                lyricsRequestSerial.incrementAndGet()
                runCatching { provider?.player?.setSong(null) }
            }
            updatePlaybackState(snapshot)
            return
        }
        val key = trackKey(track)
        if (key != activeTrackKey) {
            beginTrack(key, track, snapshot)
        } else {
            updatePlaybackState(snapshot)
        }
    }

    private fun currentIndex(snapshot: JSONObject, queue: JSONArray): Int {
        val count = queue.length()
        val entries = snapshot.optJSONArray("queueEntries")
        val currentId = snapshot.text("currentQueueEntryId")
        if (entries != null && currentId.isNotEmpty()) {
            for (index in 0 until minOf(entries.length(), count)) {
                if (entries.optJSONObject(index)?.text("id") == currentId) return index
            }
        }
        val index = if (snapshot.isNull("currentIndex")) -1 else snapshot.optInt("currentIndex", -1)
        return index.takeIf { it in 0 until count } ?: -1
    }

    private fun trackProvider(track: JSONObject): Pair<String, String> {
        val providerJson = track.optJSONObject("provider")
        return (providerJson?.text("providerId", "qqmusic") ?: "qqmusic") to
            (providerJson?.text("profileId", "default") ?: "default")
    }

    private fun trackKey(track: JSONObject): String {
        val (providerId, profileId) = trackProvider(track)
        return "$providerId\u0000$profileId\u0000${track.text("id")}"
    }

    private fun beginTrack(key: String, track: JSONObject, snapshot: JSONObject) {
        activeTrackKey = key
        activeTrack = track
        activeLyrics = null
        val serial = lyricsRequestSerial.incrementAndGet()
        val (providerId, profileId) = trackProvider(track)
        val id = track.text("id")
        val duration = track.optLong("durationMs").coerceAtLeast(0L)
        log("track id=$id title=${track.text("title")}")
        runCatching {
            provider?.player?.setSong(
                LyriconSong(
                    id = id,
                    name = track.text("title"),
                    artist = trackArtists(track),
                    duration = duration,
                    lyrics = emptyList(),
                ),
            )
        }
        updatePlaybackState(snapshot, force = true)
        if (id.isEmpty()) return
        runCatching {
            CoreManager.invoke(
                "provider_lyrics",
                JSONObject().put("providerId", providerId).put("profileId", profileId).put("id", id).toString(),
                onResponse = { response ->
                    val document = runCatching {
                        JSONObject(response).takeIf { it.optBoolean("ok") }?.optJSONObject("result")
                    }.getOrNull()
                    if (document != null) {
                        mainHandler.post {
                            if (enabled && serial == lyricsRequestSerial.get()) applyLyrics(document)
                        }
                    }
                },
            )
        }
    }

    private fun trackArtists(track: JSONObject): String =
        track.optJSONArray("artists")?.objects().orEmpty().joinToString(" / ") { it.text("name") }

    private fun applyLyrics(document: JSONObject) {
        val model = runCatching { NativeModels.lyrics(document) }.getOrNull() ?: return
        activeLyrics = model
        publishSong(model)
    }

    private fun publishSong(model: Lyrics) {
        val player = provider?.player ?: return
        val track = activeTrack ?: return
        val id = track.text("id")
        val title = track.text("title")
        val artists = trackArtists(track)
        val duration = track.optLong("durationMs").coerceAtLeast(0L)
        if (!model.synchronized) {
            runCatching {
                player.setDisplayTranslation(false)
                player.setDisplayRoma(false)
                player.setSong(
                    LyriconSong(id = id, name = title, artist = artists, duration = duration, lyrics = emptyList()),
                )
            }
            log("unsynchronized lyrics id=$id")
            return
        }
        val showTranslation = lyricPreferences.translation != "hide" &&
            model.lines.any { it.text.isNotBlank() && it.translation.isNotBlank() }
        val showRoma = lyricPreferences.romanization != "hide" &&
            model.lines.any { it.text.isNotBlank() && it.romanization.isNotBlank() }
        val lines = buildLines(model, showTranslation, showRoma)
        runCatching {
            player.setDisplayTranslation(showTranslation)
            player.setDisplayRoma(showRoma)
            player.setSong(
                LyriconSong(id = id, name = title, artist = artists, duration = duration, lyrics = lines),
            )
        }
        log("lyrics id=$id lines=${lines.size} translated=$showTranslation roma=$showRoma")
    }

    private fun buildLines(model: Lyrics, translation: Boolean, roma: Boolean): List<RichLyricLine> {
        val offset = model.offset
        val duration = activeTrack?.optLong("durationMs")?.takeIf { it > 0 } ?: 0L
        val result = ArrayList<RichLyricLine>(model.lines.size)
        for ((index, line) in model.lines.withIndex()) {
            val start = line.start ?: continue
            val rawEnd = line.end ?: model.end(index)
            val beginMs = (start + offset).coerceAtLeast(0L)
            val endMs = (if (rawEnd == Long.MAX_VALUE) {
                if (duration > beginMs) duration else beginMs + 8_000L
            } else {
                rawEnd + offset
            }).coerceAtLeast(beginMs + 1L)
            val words = line.words.takeIf { it.isNotEmpty() }?.mapNotNull { word ->
                val wordBegin = (word.start + offset).coerceAtLeast(0L)
                val wordEnd = (word.end + offset).coerceAtLeast(0L)
                if (wordEnd <= wordBegin) null else LyriconWord(begin = wordBegin, end = wordEnd, text = word.text)
            }?.takeIf { it.isNotEmpty() }
            result += RichLyricLine(
                begin = beginMs,
                end = endMs,
                text = line.text,
                words = words,
                translation = line.translation.takeIf { translation && it.isNotBlank() },
                roma = line.romanization.takeIf { roma && it.isNotBlank() },
            )
        }
        return result
    }

    private fun updatePlaybackState(snapshot: JSONObject, force: Boolean = false) {
        val player = provider?.player ?: return
        val phase = snapshot.text("playbackState", "idle")
        val playing = phase == "playing" ||
            (phase in setOf("loading", "buffering") && snapshot.optBoolean("playWhenReady", false))
        if (!force && phase in setOf("loading", "buffering") && !playing) return
        val mediaPosition = currentMediaPosition(snapshot)
        val now = SystemClock.elapsedRealtime()
        if (!force && hasPushedState && playing == lastPushedPlaying) {
            val expected = if (lastPushedPlaying) lastPushedMediaPosition + (now - lastPushedAtElapsed) else lastPushedMediaPosition
            if (abs(mediaPosition - expected) < 500L) return
        }
        val displayPosition = displayPosition(mediaPosition, snapshotDuration(snapshot))
        val stateCode = when {
            playing -> PlaybackState.STATE_PLAYING
            phase in setOf("idle", "stopped", "ended") -> PlaybackState.STATE_STOPPED
            else -> PlaybackState.STATE_PAUSED
        }
        val playbackState = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SEEK_TO,
            )
            .setState(stateCode, displayPosition, 1f, now)
            .build()
        runCatching { player.setPlaybackState(playbackState) }
        hasPushedState = true
        lastPushedPlaying = playing
        lastPushedMediaPosition = mediaPosition
        lastPushedAtElapsed = now
    }

    private fun repushState() {
        val snapshot = lastSnapshot ?: return
        updatePlaybackState(snapshot, force = true)
    }

    private fun currentMediaPosition(snapshot: JSONObject): Long =
        (CoreManager.audioBackend?.currentPositionForUiMs() ?: snapshot.optLong("positionMs")).coerceAtLeast(0L)

    private fun snapshotDuration(snapshot: JSONObject): Long {
        val fromSnapshot = if (snapshot.isNull("playbackDurationMs")) 0L else snapshot.optLong("playbackDurationMs", 0L)
        if (fromSnapshot > 0L) return fromSnapshot
        return activeTrack?.optLong("durationMs")?.coerceAtLeast(0L) ?: 0L
    }

    private fun displayPosition(mediaPosition: Long, duration: Long): Long {
        val adjusted = (mediaPosition + lyricPreferences.timingOffsetMs + DISPLAY_LEAD_MS).coerceAtLeast(0L)
        return if (duration > 0L) adjusted.coerceAtMost(duration) else adjusted
    }

    private fun readLyricPreferences(): NativeLyricPreferences =
        NativeLyricPreferences.decode(runCatching { preferences.getString("lyrics", null) }.getOrNull())

    private fun log(message: String) {
        if (BuildConfig.DEBUG) Log.d("YAQMCLyricon", message)
    }

    private companion object {
        /** 与 NeriPlayer 一致，补偿词幕跨进程刷新延迟。 */
        const val DISPLAY_LEAD_MS = 400L
    }
}
