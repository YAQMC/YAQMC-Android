@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
)

package org.yaqmc.android.nativeui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import org.json.JSONObject
import org.yaqmc.android.R

internal data class OfficialStatisticsDetailState(
    val loading: Boolean = false, val data: JSONObject? = null, val error: Boolean = false,
)

internal data class NativeOfficialStatisticsState(
    val loading: Boolean = false, val refreshing: Boolean = false, val data: JSONObject? = null,
    val error: Boolean = false, val details: Map<String, OfficialStatisticsDetailState> = emptyMap(),
)

@Composable
internal fun OfficialStatistics(model: NativeViewModel) {
    val state by model.officialStatistics.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    var detailCard by remember { mutableStateOf<JSONObject?>(null) }
    var trackDialog by remember { mutableStateOf<Pair<String, List<Track>>?>(null) }
    LaunchedEffect(account.authenticated, account.revision) {
        if (account.authenticated) model.loadOfficialStatistics()
    }

    if (!account.authenticated) {
        OfficialEmpty(R.string.native_stats_official_login_title, R.string.native_stats_official_login_body,
            if (account.state == "restoring-session") null else R.string.native_stats_official_login_action,
            onAction = {
                model.navigate(NativeRoute("account", providerId = account.providerId, profileId = account.profileId))
            })
        return
    }
    val loaded = state.data
    if (loaded == null) {
        if (state.error) {
            OfficialEmpty(R.string.native_stats_official_load_failed, null, R.string.native_refresh,
                onAction = { model.loadOfficialStatistics(force = true) })
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(48.dp)) }
        }
        return
    }

    val power = loaded.optJSONObject("power")
    val rows = loaded.optJSONObject("profile")?.optJSONArray("rows").objects()
    val report = loaded.optJSONObject("report")
    val hasReport = report != null && hasListeningReportContent(report)

    LazyColumn(Modifier.fillMaxSize().testTag("official-statistics-list"),
        contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                NativeOutlinedButton(enabled = !state.loading && !state.refreshing, onClick = {
                    model.loadOfficialStatistics(force = true)
                }, modifier = Modifier.testTag("official-statistics-refresh")) {
                    Text(stringResource(if (state.loading || state.refreshing) R.string.native_stats_official_refreshing
                        else R.string.native_refresh))
                }
            }
        }
        if (state.error) item {
            Text(stringResource(R.string.native_stats_official_partial_error), color = MaterialTheme.colorScheme.error)
        }
        if (power != null) {
            item { OfficialPowerSection(power) }
            power.optJSONObject("friendRank")?.let { rank -> item { FriendRankSection(rank) } }
        }
        if (rows.isNotEmpty()) {
            item { StatisticsSectionTitle(R.string.native_stats_official_profile) }
            rows.forEachIndexed { rowIndex, row ->
                item(key = "row-$rowIndex") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (row.text("title").isNotBlank()) Text(row.text("title"), style = MaterialTheme.typography.titleMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(row.optJSONArray("cards").objects(), key = { it.text("id") + it.optLong("cmd") }) { card ->
                                ProfileCard(card) {
                                    detailCard = card
                                    model.loadOfficialStatisticsDetail(card)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (hasReport) {
            officialReportItems(report!!) { title, tracks -> trackDialog = title to tracks }
        }
        if (power == null && rows.isEmpty() && !hasReport) {
            item { Text(stringResource(R.string.native_stats_official_empty), modifier = Modifier.testTag("official-statistics-empty")) }
        }
    }

    detailCard?.let { card ->
        val detail = state.details[card.text("id")]
        OfficialTracksDialog(title = card.text("title"), subtitle = card.text("subtitle"),
            tracks = detail?.data?.optJSONArray("tracks").objects().map(::Track),
            loading = detail?.loading == true, error = detail?.error == true,
            onRetry = { model.loadOfficialStatisticsDetail(card, force = true) },
            onPlay = { track, tracks -> model.play(tracks, start = track) },
            close = { detailCard = null })
    }
    trackDialog?.let { (title, tracks) ->
        OfficialTracksDialog(title = title, subtitle = "", tracks = tracks, loading = false, error = false,
            onRetry = {}, onPlay = { track, all -> model.play(all, start = track) }, close = { trackDialog = null })
    }
}

@Composable
private fun OfficialEmpty(title: Int, body: Int?, action: Int?, onAction: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            if (body != null) Text(stringResource(body), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (action != null) NativeTextButton(onClick = onAction) { Text(stringResource(action)) }
        }
    }
}

@Composable
private fun OfficialPowerSection(power: JSONObject) {
    val level = power.optJSONObject("level") ?: JSONObject()
    val todaySeconds = power.optLong("todayListenTimeSeconds").coerceAtLeast(0)
    val levelValue = level.optLong("value").coerceAtLeast(0)
    val nextValue = level.optLong("nextValue").coerceAtLeast(0)
    val maxLevel = level.optBoolean("reachMaxLevel")
    val hugeVip = power.optBoolean("isHugeVip") || level.optBoolean("isHugeVip")
    val levelName = level.text("name").ifBlank {
        stringResource(R.string.native_stats_official_level_fallback, level.optInt("level"))
    }
    val progress = when {
        maxLevel -> 1f
        nextValue > 0 -> (levelValue.toFloat() / nextValue.toFloat()).coerceIn(0f, 1f)
        else -> 0f
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StatisticsSectionTitle(R.string.native_stats_official_power)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OfficialMetricCard(stringResource(R.string.native_stats_official_today_listen),
                durationText(todaySeconds * 1000), modifier = Modifier.weight(1f))
            OfficialMetricCard(stringResource(R.string.native_stats_official_level),
                levelName + if (hugeVip) " · " + stringResource(R.string.native_stats_official_huge_vip) else "",
                if (maxLevel) stringResource(R.string.native_stats_official_max_level)
                else "$levelValue / $nextValue", modifier = Modifier.weight(1f))
        }
        StatisticsCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.native_stats_official_medal), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(power.optLong("medalNum").toString(), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
            }
            if (progress > 0f) {
                LinearProgressIndicator(progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).height(8.dp).clip(RoundedCornerShape(4.dp)))
            }
            val equities = power.optJSONArray("equities").objects().map { it.text("name") }.filter(String::isNotBlank)
            if (equities.isNotEmpty()) Text(equities.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun OfficialMetricCard(label: String, value: String, meta: String = "", modifier: Modifier = Modifier.width(164.dp)) {
    Surface(modifier = modifier, shape = MaterialTheme.shapes.largeIncreased, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun FriendRankSection(rank: JSONObject) {
    val entries = rank.optJSONArray("entries").objects()
    val myRankNo = rank.optLong("myRankNo")
    var expanded by remember { mutableStateOf(false) }
    val visible = entries.filter { expanded || it.optLong("playTimeSeconds") > 0 || it.optLong("rankNo") == myRankNo }
    val folded = entries.size - visible.size
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StatisticsSectionTitle(R.string.native_stats_official_friend_rank)
        StatisticsCard {
            if (myRankNo > 0) Text(stringResource(R.string.native_stats_official_my_rank, myRankNo,
                durationText(rank.optLong("myPlayTimeSeconds") * 1000)), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (entries.isEmpty()) Text(stringResource(R.string.native_stats_official_rank_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            visible.forEachIndexed { index, friend ->
                if (index > 0 || myRankNo > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(friend.optLong("rankNo").toString(), style = MaterialTheme.typography.labelLarge,
                        color = if (friend.optLong("rankNo") == myRankNo) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(28.dp))
                    Column(Modifier.weight(1f)) {
                        Text(friend.text("nick").ifBlank { friend.text("uin", "?") }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (friend.text("powerName").isNotBlank())
                            Text(friend.text("powerName"), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(durationText(friend.optLong("playTimeSeconds") * 1000), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (folded > 0) NativeTextButton(onClick = { expanded = !expanded }, modifier = Modifier.padding(top = 4.dp)) {
                Text(stringResource(if (expanded) R.string.native_stats_official_collapse
                    else R.string.native_stats_official_expand_zero, folded))
            }
        }
    }
}

@Composable
private fun ProfileCard(card: JSONObject, onOpen: () -> Unit) {
    Surface(onClick = onOpen, enabled = card.optBoolean("expandable"),
        modifier = Modifier.width(164.dp).testTag("official-card-" + card.text("id")),
        shape = MaterialTheme.shapes.largeIncreased, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(card.text("title").ifBlank { card.text("subtitle") }, style = MaterialTheme.typography.titleSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            val subtitle = card.text("subtitle")
            if (subtitle.isNotBlank() && subtitle != card.text("title"))
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                card.optInt("year").takeIf { it > 0 }?.let { stringResource(R.string.native_stats_official_year, it) },
                card.optLong("trackCount").takeIf { it > 0 }?.let { stringResource(R.string.native_stats_official_track_count, it) },
            ).joinToString(" · ")
            if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun OfficialTracksDialog(
    title: String, subtitle: String, tracks: List<Track>?, loading: Boolean, error: Boolean,
    onRetry: () -> Unit, onPlay: (Track, List<Track>) -> Unit, close: () -> Unit,
) {
    NativeAlertDialog(onDismissRequest = close,
        title = { Text(title.ifBlank { stringResource(R.string.native_stats_official_detail_tracks) },
            maxLines = 2, overflow = TextOverflow.Ellipsis) },
        confirmButton = { NativeTextButton(onClick = close) { Text(stringResource(R.string.native_stats_official_close)) } },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    loading && tracks.isNullOrEmpty() -> Box(Modifier.fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(36.dp)) }
                    error && tracks.isNullOrEmpty() -> {
                        Text(stringResource(R.string.native_load_failed), color = MaterialTheme.colorScheme.error)
                        NativeTextButton(onClick = onRetry) { Text(stringResource(R.string.native_refresh)) }
                    }
                    tracks.isNullOrEmpty() -> Text(stringResource(R.string.native_stats_official_empty_tracks),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> tracks.forEach { track ->
                        OfficialTrackRow(track) { onPlay(track, tracks) }
                    }
                }
            }
        },
        dismissButton = null)
}

@Composable
private fun OfficialTrackRow(track: Track, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClick = onClick)
        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(track.artworkImage, Modifier.size(48.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title.ifBlank { stringResource(R.string.native_unknown_song) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(track.artists, track.album).filter(String::isNotBlank).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(formatTime(track.duration), style = MaterialTheme.typography.labelSmall)
    }
}

internal fun hasListeningReportContent(report: JSONObject): Boolean =
    report.optJSONObject("user")?.text("nick").orEmpty().isNotBlank() ||
        report.optLong("consecutiveDays") > 0 ||
        listOf("musicAge", "musicMood", "listenTime", "tasteDiversity", "starCloud", "monthSong", "monthArtist",
            "lyricKeyword", "passport", "hearingHealth", "recentPlay", "listenProfile", "tasteSimilarity", "overview")
            .any { report.optJSONObject(it) != null } ||
        report.optJSONObject("todayMoment")?.optJSONArray("scenes").objects().isNotEmpty()

private fun LazyListScope.officialReportItems(report: JSONObject, onTracks: (String, List<Track>) -> Unit) {
    item { StatisticsSectionTitle(R.string.native_stats_official_report) }
    item { OfficialReportHeader(report) }
    item { OfficialReportMetrics(report) }
    val chart = report.optJSONObject("listenTime")?.optJSONArray("durationChart").objects()
    if (chart.isNotEmpty()) item {
        StatisticsCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.native_stats_official_listen_time), style = MaterialTheme.typography.titleMedium)
                OfficialBarChart(chart.map { it.text("date").take(5) to it.optDouble("value").toFloat() })
            }
        }
    }
    val overview = report.optJSONObject("overview")
    if (overview != null) item { OfficialOverview(overview, onTracks) }
    val starCloud = report.optJSONObject("starCloud")
    if (starCloud != null) item { OfficialStarCloud(starCloud) }
    val scenes = report.optJSONObject("todayMoment")?.optJSONArray("scenes").objects()
    if (scenes.isNotEmpty()) item { OfficialScenes(scenes) }
}

@Composable
private fun OfficialReportHeader(report: JSONObject) {
    val user = report.optJSONObject("user") ?: JSONObject()
    val nick = user.text("nick").ifBlank { "QQ Music" }
    val consecutive = report.optLong("consecutiveDays")
    val total = report.optLong("totalDays")
    StatisticsCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Artwork(user.text("avatar").ifBlank { null }, Modifier.size(52.dp))
            Column(Modifier.weight(1f)) {
                Text(nick, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (user.text("personaName").isNotBlank())
                    Text(user.text("personaName"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (consecutive > 0 || total > 0)
            Text(stringResource(R.string.native_stats_official_days, consecutive, total),
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
        if (report.text("reportDate").isNotBlank())
            Text(stringResource(R.string.native_stats_official_report_date, report.text("reportDate")),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun OfficialReportMetrics(report: JSONObject) {
    val metrics = mutableListOf<Triple<String, String, String>>()
    fun add(label: String, value: String, meta: String = "") {
        if (value.isNotBlank()) metrics += Triple(label, value, meta)
    }
    report.optJSONObject("musicAge")?.let { age ->
        add(stringResource(R.string.native_stats_official_music_age),
            stringResource(R.string.native_stats_official_years, String.format(Locale.ROOT, "%.1f", age.optDouble("age"))),
            signedNumber(age.optDouble("diff")))
    }
    report.optJSONObject("musicMood")?.let { mood ->
        add(stringResource(R.string.native_stats_official_mood), mood.text("mood"), "${mood.optLong("ratio")}%")
    }
    report.optJSONObject("listenTime")?.let { time ->
        add(stringResource(R.string.native_stats_official_listen_time),
            durationText(time.optLong("listenTimeMin") * 60_000), signedNumber(time.optDouble("diffMin")))
    }
    report.optJSONObject("tasteDiversity")?.let { taste ->
        val genre = taste.optJSONObject("genre")?.text("label").orEmpty()
        val language = taste.optJSONObject("language")?.text("label").orEmpty()
        add(stringResource(R.string.native_stats_official_taste), taste.optLong("score").toString(),
            listOf(genre, language).filter(String::isNotBlank).joinToString(" · "))
    }
    report.optJSONObject("starCloud")?.let { cloud ->
        add(stringResource(R.string.native_stats_official_star_cloud),
            cloud.optJSONObject("mainNode")?.text("name").orEmpty(),
            stringResource(R.string.native_stats_official_songs_count, cloud.optLong("musicCnt")) + " · " +
                stringResource(R.string.native_stats_official_new_songs, cloud.optLong("newCnt")))
    }
    report.optJSONObject("monthSong")?.let { song ->
        add(stringResource(R.string.native_stats_official_month_song), song.text("title"),
            song.optLong("playCnt").toString())
    }
    report.optJSONObject("monthArtist")?.let { artist ->
        add(stringResource(R.string.native_stats_official_month_artist), artist.text("title"),
            stringResource(R.string.native_stats_official_minutes, artist.optLong("listenTimeMin")))
    }
    report.optJSONObject("lyricKeyword")?.let { lyric ->
        add(stringResource(R.string.native_stats_official_lyric_keyword), lyric.text("title"),
            lyric.optLong("cnt").toString())
    }
    report.optJSONObject("passport")?.let { passport ->
        add(stringResource(R.string.native_stats_official_passport), passport.text("title"),
            "${passport.optLong("visitedCountryCnt")} / ${passport.optLong("totalCountryCnt")}")
    }
    report.optJSONObject("hearingHealth")?.let { health ->
        add(stringResource(R.string.native_stats_official_hearing_health), health.optLong("healthScore").toString(),
            health.text("healthSeverity"))
    }
    report.optJSONObject("tasteSimilarity")?.let { similarity ->
        add(stringResource(R.string.native_stats_official_taste_similarity), "${similarity.optLong("similarity")}%")
    }
    report.optJSONObject("listenProfile")?.let { profile ->
        add(stringResource(R.string.native_stats_official_listen_profile),
            profile.text("subtitle").ifBlank { profile.text("title") })
    }
    report.optJSONObject("recentPlay")?.let { recent ->
        add(stringResource(R.string.native_stats_official_recent_play),
            recent.text("subtitle").ifBlank { recent.text("title") })
    }
    if (metrics.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        metrics.forEach { (label, value, meta) -> OfficialMetricCard(label, value, meta) }
    }
}

@Composable
private fun OfficialBarChart(points: List<Pair<String, Float>>) {
    val max = points.maxOfOrNull { it.second.coerceAtLeast(0f) }?.coerceAtLeast(1f) ?: 1f
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        points.forEach { (label, value) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(56.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                LinearProgressIndicator(progress = { (value.coerceAtLeast(0f) / max).coerceIn(0f, 1f) },
                    modifier = Modifier.weight(1f))
                Text(String.format(Locale.ROOT, "%.0f", value), style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.width(48.dp))
            }
        }
    }
}

@Composable
private fun OfficialOverview(overview: JSONObject, onTracks: (String, List<Track>) -> Unit) {
    StatisticsCard {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.native_stats_official_overview), style = MaterialTheme.typography.titleMedium)
        val months = overview.optJSONArray("months").objects()
        if (months.isNotEmpty()) OfficialBarChart(months.map { it.text("month") to it.optLong("count").toFloat() })
        overview.optJSONObject("listenTime")?.let { time ->
            Text(listOf(
                stringResource(R.string.native_stats_official_listen_time) + " " + durationText(time.optLong("listenTimeSec") * 1000),
                time.optLong("listenCnt").toString(),
                "${time.optLong("percent")}%",
            ).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        }
        overview.optJSONArray("modules").objects().forEach { module ->
            if (module.text("title").isNotBlank()) {
                Text(module.text("title"), style = MaterialTheme.typography.titleSmall)
                val subtitle = listOf(module.text("subtitle"), module.text("words"))
                    .filter(String::isNotBlank).joinToString(" · ")
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall)
                val chart = module.optJSONArray("chart").objects()
                if (chart.isNotEmpty()) OfficialBarChart(chart.map { it.text("label") to it.optDouble("value").toFloat() })
            }
        }
        listOf("dayTracks" to R.string.native_stats_official_day_tracks,
            "weekTracks" to R.string.native_stats_official_week_tracks,
            "monthTracks" to R.string.native_stats_official_month_tracks,
            "yearTracks" to R.string.native_stats_official_year_tracks).forEach { (key, label) ->
            val tracks = overview.optJSONArray(key).objects().map(::Track)
            if (tracks.isNotEmpty()) {
                val labelText = stringResource(label)
                NativeOutlinedButton(onClick = { onTracks(labelText, tracks) }) {
                    Text(labelText + " (" + tracks.size + ")")
                }
            }
        }
        overview.optJSONObject("card")?.let { card ->
            val tracks = card.optJSONArray("tracks").objects().map(::Track)
            if (tracks.isNotEmpty()) NativeTextButton(onClick = { onTracks(card.text("title"), tracks) }) {
                Text(card.text("title") + " (" + tracks.size + ")")
            }
        }
      }
    }
}

@Composable
private fun OfficialStarCloud(cloud: JSONObject) {
    val main = cloud.optJSONObject("mainNode")
    val nodes = cloud.optJSONArray("nodes").objects().map { it.text("name") }.filter(String::isNotBlank)
    StatisticsCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.native_stats_official_star_cloud), style = MaterialTheme.typography.titleMedium)
            if (cloud.text("title").isNotBlank()) Text(cloud.text("title"), style = MaterialTheme.typography.bodyMedium)
            if (main?.text("name").orEmpty().isNotBlank()) Text(main!!.text("name"), fontWeight = FontWeight.SemiBold)
            if (nodes.isNotEmpty()) Text(nodes.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun OfficialScenes(scenes: List<JSONObject>) {
    StatisticsCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.native_stats_official_today_moment), style = MaterialTheme.typography.titleMedium)
            scenes.forEach { scene ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(scene.text("title"), style = MaterialTheme.typography.titleSmall)
                    val meta = listOf(scene.text("subtitle"), scene.text("timeRange")).filter(String::isNotBlank).joinToString(" · ")
                    if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall)
                    if (scene.text("desc").isNotBlank()) Text(scene.text("desc"), style = MaterialTheme.typography.bodySmall)
                    if (scene.text("tag").isNotBlank()) Text(scene.text("tag"), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun durationText(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val hours = seconds / 3600
    val minutes = (seconds / 60) % 60
    return if (hours > 0) stringResource(R.string.native_stats_duration_hours, hours, minutes)
        else stringResource(R.string.native_stats_duration_minutes, minutes, seconds % 60)
}

private fun signedNumber(value: Double): String {
    if (value == 0.0) return "0"
    val rounded = if (value == value.toLong().toDouble()) value.toLong().toString()
        else String.format(Locale.ROOT, "%.1f", value)
    return if (value > 0) "+$rounded" else rounded
}
