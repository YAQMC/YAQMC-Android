package org.yaqmc.android.nativeui

import org.json.JSONArray
import org.json.JSONObject
import org.yaqmc.android.R

internal fun JSONObject.text(key: String, fallback: String = ""): String =
    if (isNull(key)) fallback else optString(key, fallback)

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

internal data class Track(val json: JSONObject) {
    val id: String = json.text("id")
    val providerId: String = json.optJSONObject("provider")?.text("providerId", "qqmusic") ?: "qqmusic"
    val profileId: String = json.optJSONObject("provider")?.text("profileId", "default") ?: "default"
    val title: String = json.text("title")
    val subtitle: String = json.text("subtitle")
    val isOriginal: Boolean = json.optBoolean("isOriginal")
    val artists: String = json.optJSONArray("artists").objects().joinToString(" / ") { it.text("name") }
    val album: String = json.optJSONObject("album")?.text("title").orEmpty()
    val artworkImage = NativeArtwork.parse(json.optJSONObject("artwork"), thumbnail = true)
    val artwork: String get() = artworkImage?.source.orEmpty()
    val duration: Long = json.optLong("durationMs")
    val favorite: Boolean = json.optBoolean("isFavorite")
    val key: String = if (profileId == "default") "$providerId:$id" else "$providerId:$profileId:$id"
    val artistLinks: List<EntityLink> = json.optJSONArray("artists").objects().map { EntityLink("artist", it.text("id"), it.text("name"), providerId, profileId) }
    val albumLink: EntityLink? = json.optJSONObject("album")?.let { EntityLink("album", it.text("id"), it.text("title"), providerId, profileId) }
    val writable: Boolean = json.optJSONObject("provider")?.text("trackId")?.isNotBlank() == true
}

internal data class EntityLink(val kind: String, val id: String, val title: String, val providerId: String = "qqmusic", val profileId: String = "default")

internal sealed interface CatalogTarget {
    data class Entity(val kind: String, val id: String) : CatalogTarget
    data class External(val url: String) : CatalogTarget

    companion object {
        private val entityKinds = setOf("album", "playlist", "artist", "song", "mv")

        fun parse(value: JSONObject?): CatalogTarget? {
            if (value == null) return null
            return when (val kind = value.text("kind")) {
                in entityKinds -> validTargetId(value.text("id"))?.let { Entity(kind, it) }
                "url" -> value.text("url").trim().takeIf(::isAllowedQqMusicHttpsUrl)?.let(::External)
                else -> null
            }
        }
    }
}

private fun validTargetId(raw: String): String? {
    val id = raw.trim()
    return id.takeIf { value ->
        value.isNotEmpty() && value.none { it.isWhitespace() || Character.isISOControl(it) }
    }
}

internal fun isAllowedQqMusicHttpsUrl(value: String): Boolean {
    if (value.isEmpty() || value.any { it.isWhitespace() || Character.isISOControl(it) }) return false
    val uri = try { java.net.URI(value) } catch (_: Exception) { return false }
    if (!uri.isAbsolute || !uri.scheme.equals("https", ignoreCase = true)) return false
    if (uri.userInfo != null || (uri.port != -1 && uri.port != 443)) return false
    return uri.host?.lowercase() == "y.qq.com"
}

internal data class CatalogItem(
    val kind: String,
    val json: JSONObject,
    val subtitleText: NativeText? = null,
    val titleText: NativeText? = null,
    val continuation: String? = null,
    val previewOnly: Boolean = false,
    val providerId: String = "",
    val profileId: String = "default",
) {
    val id: String = json.text("id", json.text("encArea"))
    val playbackKey: String = if (providerId.isBlank() || (providerId == "qqmusic" && profileId == "default")) "$kind:$id" else "$providerId:$profileId:$kind:$id"
    val title: String = json.text("title", json.text("name"))
    val artworkImage = NativeArtwork.parse(json.optJSONObject("artwork"), json.text("cover"))
    val subtitle: String = json.optJSONObject("artist")?.text("name")
        ?: json.optJSONObject("owner")?.text("displayName") ?: json.text("creator", json.text("subtitle", json.text("artist")))
    val playable: Boolean get() = kind in setOf("playlist", "album", "account-playlist")
    val target: CatalogTarget? = CatalogTarget.parse(json.optJSONObject("target"))
    val entityTarget: CatalogTarget.Entity? get() = target as? CatalogTarget.Entity
    val externalUrl: String? get() = (target as? CatalogTarget.External)?.url
    val navigationKind: String get() = entityTarget?.kind ?: if (kind == "podcast") "album" else kind
    val navigationId: String get() = entityTarget?.id ?: id
    val navigable: Boolean get() = entityTarget != null || externalUrl != null ||
        kind in setOf("playlist", "album", "artist", "area", "account-playlist", "mv", "podcast")
}

internal data class FeedSection(
    val title: NativeText,
    val cards: List<CatalogItem> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val tab: String = "",
    val continuation: String? = null,
    val layoutKey: String = "",
)

internal data class CatalogTab(val id: String, val title: NativeText)

internal data class CatalogPage(
    val title: NativeText,
    val subtitle: NativeText = NativeText(),
    val artwork: String = "",
    val sections: List<FeedSection> = emptyList(),
    val hasMore: Boolean = false,
    val cursor: String? = null,
    val tabs: List<CatalogTab> = emptyList(),
    val metadata: List<NativeText> = emptyList(),
    val links: List<EntityLink> = emptyList(),
    val raw: JSONObject = JSONObject(),
    val total: Int? = null,
    val stale: Boolean = false,
) {
    val tracks: List<Track> get() = sections.flatMap { it.tracks }
}

/** JSON is decoded only at the existing Core boundary. Track JSON is preserved for playback requests. */
internal object NativeModels {
    fun tracks(array: JSONArray?): List<Track> = array.objects().map(::Track)
    fun cards(array: JSONArray?, kind: String): List<CatalogItem> = array.objects().map { CatalogItem(kind, it) }

    fun home(value: JSONObject): CatalogPage {
        val sections = mutableListOf<FeedSection>()
        val authored = listOf(
            Triple("guessSonglist", R.string.native_card_for_you_title, R.string.native_card_for_you_subtitle),
            Triple("dailySonglist", R.string.native_card_daily_title, R.string.native_card_daily_subtitle),
            Triple("newSongSonglist", R.string.native_card_new_songs_title, R.string.native_card_new_songs_subtitle),
        ).mapNotNull { (key, title, subtitle) ->
            value.optJSONObject(key)?.let { playlist ->
                val cover = if (key == "dailySonglist") playlist.optJSONArray("tracks")?.objects()?.firstOrNull()
                    ?.optJSONObject("artwork") else null
                val json = if (cover != null) JSONObject(playlist.toString()).put("artwork", cover) else playlist
                CatalogItem("playlist", json, titleText = NativeText(title), subtitleText = NativeText(subtitle),
                    continuation = if (key == "guessSonglist") "guess" else null)
            }
        }
        val shortcuts = value.optJSONArray("homeShortcuts").objects().map { playlist ->
            val title = playlist.text("title")
            when {
                title.startsWith("百万收藏") -> CatalogItem("playlist", playlist,
                    titleText = NativeText(R.string.native_card_top_fav_title),
                    subtitleText = NativeText(R.string.native_card_top_fav_subtitle))
                title.startsWith("歌手漫游") -> CatalogItem("playlist", playlist,
                    titleText = NativeText(R.string.native_card_star_mix_title),
                    subtitleText = NativeText(R.string.native_card_star_mix_subtitle))
                else -> CatalogItem("playlist", playlist)
            }.copy(previewOnly = true)
        }
        sections += FeedSection(NativeText(R.string.native_for_you), authored + shortcuts, layoutKey = "for-you")
        val radarHeading = value.text("radarTitle").takeIf { it.isNotBlank() }?.let { NativeText(it) }
            ?: value.text("radarBasedOnSong").takeIf { it.isNotBlank() }?.let { NativeText(R.string.native_radar_based_on, it) }
            ?: NativeText(R.string.native_radar)
        sections += FeedSection(radarHeading, tracks = tracks(value.optJSONArray("radarSongs")), continuation = "radar", layoutKey = "radar")
        sections += FeedSection(NativeText(R.string.native_recommended_playlists), cards(value.optJSONArray("recommendedSonglists"), "playlist"), layoutKey = "recommended-playlists")
        return CatalogPage(titleFor("home"), NativeText(R.string.native_home_subtitle), sections = sections.filter { it.cards.isNotEmpty() || it.tracks.isNotEmpty() })
    }

    fun discover(value: JSONObject): CatalogPage {
        fun items(key: String, kind: String) = cards(value.optJSONArray(key), kind).filter { it.id.isNotBlank() }
        val sections = listOf(
            FeedSection(NativeText(R.string.native_featured), items("featured", "featured"), tab = "featured"),
            FeedSection(NativeText(R.string.native_popular_playlists), items("popularSonglists", "playlist"), tab = "featured"),
            FeedSection(NativeText(R.string.native_charts), items("charts", "playlist"), tab = "charts"),
            FeedSection(NativeText(R.string.native_new_songs),
                tracks = tracks(value.optJSONObject("newSongs")?.optJSONArray("tracks")).filter { it.id.isNotBlank() }, tab = "newSongs"),
            FeedSection(NativeText(R.string.native_new_albums), items("newAlbums", "album"), tab = "newAlbums"),
            FeedSection(NativeText(R.string.native_categories), items("categories", "area"), tab = "categories"),
            FeedSection(NativeText(R.string.native_new_mvs), items("newMvs", "mv"), tab = "newMvs"),
            FeedSection(NativeText(R.string.native_podcasts), items("podcasts", "podcast"), tab = "podcasts"),
        ).filter { it.cards.isNotEmpty() || it.tracks.isNotEmpty() }
        return CatalogPage(titleFor("discover"), NativeText(R.string.native_discover_subtitle),
            sections = sections, tabs = sections.map { CatalogTab(it.tab, it.title) }.distinctBy { it.id }, stale = value.optBoolean("stale"))
    }

    /** Music video detail is a single playable video rather than a catalog list. */
    fun mv(value: JSONObject): CatalogPage {
        val title = value.text("title")
        val artist = value.text("artist")
        return CatalogPage(
            title = NativeText(title.ifBlank { artist }),
            subtitle = NativeText(value.text("description")),
            artwork = value.optJSONObject("artwork")?.text("src").orEmpty(),
            raw = value,
        )
    }

    fun detail(kind: String, value: JSONObject): CatalogPage {
        val summary = value.optJSONObject("summary") ?: value
        val trackPage = value.optJSONObject("tracks")
        val tracks = tracks(trackPage?.optJSONArray("items") ?: value.optJSONArray("tracks") ?: value.optJSONArray("topSongs"))
        val sections = mutableListOf(FeedSection(if (kind == "artist") NativeText(R.string.native_top_songs) else titleFor("song"), tracks = tracks, tab = if (kind == "artist") "top" else ""))
        if (kind == "artist") sections += FeedSection(titleFor("album"), cards(value.optJSONArray("albums"), "album"), tab = "top")
        if (kind == "area") {
            sections += FeedSection(titleFor("playlist"), cards(value.optJSONArray("songlists"), "playlist") + cards(value.optJSONArray("playlists"), "playlist"))
            sections += FeedSection(titleFor("artist"), cards(value.optJSONArray("artists"), "artist"))
        }
        val links = listOfNotNull(value.optJSONObject("artist")?.let { EntityLink("artist", it.text("id"), it.text("name")) })
        val metadata = buildList {
            if (kind in setOf("album", "playlist", "account-playlist")) {
                add(NativeText(R.string.native_track_summary, if (summary.has("trackCount")) summary.optInt("trackCount") else tracks.size, formatTime(tracks.sumOf { it.duration })))
            }
            if (kind == "album") {
                if (value.optInt("releaseYear") > 0) add(NativeText(value.optInt("releaseYear").toString()))
                value.text("genre").takeIf(String::isNotBlank)?.let { add(NativeText(it)) }
            }
            summary.optJSONObject("owner")?.text("displayName")?.takeIf(String::isNotBlank)?.let { add(NativeText(R.string.native_owner, it)) }
            val updated = summary.text("updatedLabel").ifBlank {
                if (summary.isNull("updatedAtMs")) "" else java.text.DateFormat.getDateInstance().format(java.util.Date(summary.optLong("updatedAtMs")))
            }
            if (updated.isNotBlank()) add(NativeText(R.string.native_updated, updated))
            if (kind == "account-playlist") {
                add(NativeText(ownershipLabel(summary.text("ownership"))))
                val capabilities = summary.optJSONObject("capabilities")
                add(NativeText(if (listOf("canAddTracks", "canRemoveTracks", "canRename", "canDelete").any { capabilities?.optBoolean(it) == true }) R.string.native_editable else R.string.native_read_only))
            }
        }
        return CatalogPage(NativeText(summary.text("title", summary.text("name"))), NativeText(summary.text("description")),
            summary.optJSONObject("artwork")?.text("src").orEmpty(), sections,
            hasMore = trackPage?.text("nextCursor")?.isNotEmpty() == true,
            cursor = trackPage?.text("nextCursor")?.takeIf(String::isNotEmpty),
            tabs = if (kind == "artist") listOf(CatalogTab("top", NativeText(R.string.native_top_songs)), CatalogTab("song", NativeText(R.string.native_all_songs)), CatalogTab("album", NativeText(R.string.native_all_albums)), CatalogTab("mv", NativeText(R.string.native_mv))) else emptyList(),
            metadata = metadata, links = links, raw = value,
            total = if (trackPage == null || trackPage.isNull("total")) null else trackPage.optInt("total"), stale = trackPage?.optBoolean("stale") == true)
    }

    fun ownershipLabel(value: String): Int = when (value) {
        "owned" -> R.string.native_owned; "favorite" -> R.string.native_favorite_collection
        "system" -> R.string.native_system_collection; else -> R.string.native_collected
    }

    fun merge(old: CatalogPage, next: CatalogPage): CatalogPage = next.copy(
        sections = (old.sections + next.sections).groupBy { it.tab to it.title }.values.map { group ->
            group.last().copy(cards = group.flatMap { it.cards }.distinctBy { it.kind to it.id }, tracks = group.flatMap { it.tracks }.distinctBy { it.key })
        }, stale = old.stale || next.stale,
    )

    fun lyrics(value: JSONObject) = Lyrics(value.text("songId"), value.optJSONObject("metadata")?.optLong("offsetMs") ?: 0,
        value.optJSONArray("lines").objects().map { line ->
            LyricLine(if (line.isNull("startMs")) null else line.optLong("startMs"),
                if (line.isNull("endMs")) null else line.optLong("endMs"), line.text("text"),
                line.text("translation"), line.text("romanization"), line.optJSONArray("words").objects().map {
                    LyricWord(it.optLong("startMs"), it.optLong("endMs"), it.text("text"))
                })
        }, synchronized = value.text("syncMode") != "unsynchronized", wordSynchronized = value.text("syncMode") == "word")
}

internal fun formatTime(ms: Long): String = "%d:%02d".format((ms.coerceAtLeast(0) / 60000), (ms.coerceAtLeast(0) / 1000) % 60)
