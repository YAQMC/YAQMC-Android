@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.yaqmc.android.nativeui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import coil3.compose.AsyncImage
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.yaqmc.android.R

internal fun String.decodeCommentText(): String {
    if ('\\' !in this) return this
    val chars = toCharArray()
    val out = StringBuilder(length)
    var index = 0
    while (index < chars.size) {
        val ch = chars[index]
        if (ch != '\\') { out.append(ch); index++; continue }
        when (chars.getOrNull(index + 1)) {
            'n' -> { out.append('\n'); index += 2 }
            'r' -> {
                val paired = chars.getOrNull(index + 2) == '\\' && chars.getOrNull(index + 3) == 'n'
                out.append('\n'); index += if (paired) 4 else 2
            }
            't' -> { out.append('\t'); index += 2 }
            '\\' -> { out.append('\\'); index += 2 }
            else -> { out.append('\\'); index++ }
        }
    }
    return out.toString()
}

private val LOGIN_ERRORS = setOf("authentication-expired", "authorization-rejected")

private fun commentFailure(error: Throwable, fallback: Int): NativeText =
    NativeText(if (error is CoreFailure && error.code in LOGIN_ERRORS) R.string.native_comments_login_required else fallback)

private fun JSONObject.withLike(liked: Boolean): JSONObject {
    val previous = optBoolean("isLiked")
    val count = optLong("likedCount") + when {
        previous == liked -> 0L
        liked -> 1L
        else -> -1L
    }
    return JSONObject(toString()).put("isLiked", liked).put("likedCount", count.coerceAtLeast(0L))
}

private fun commentScope(route: NativeRoute, requestId: String? = null) =
    JSONObject().put("providerId", route.providerId).put("profileId", route.profileId).apply {
        if (requestId != null) put("requestId", requestId)
    }

private suspend fun requestLike(model: NativeViewModel, route: NativeRoute, comment: JSONObject): JSONObject {
    val request = JSONObject().put("songId", route.id).put("commentId", comment.text("id"))
        .put("liked", !comment.optBoolean("isLiked"))
    val result = model.core.objectResult("provider_set_comment_liked", commentScope(route).put("request", request))
    return comment.withLike(result.optBoolean("liked", !comment.optBoolean("isLiked")))
}

private suspend fun requestComments(
    model: NativeViewModel,
    route: NativeRoute,
    sort: String,
    cursor: String?,
    parentId: String?,
    requestId: String,
): JSONObject {
    val request = JSONObject().put("songId", route.id).put("sort", sort).put("limit", 20)
        .put("cursor", cursor ?: JSONObject.NULL).put("parentId", parentId ?: JSONObject.NULL)
    return model.core.objectResult("provider_comments", commentScope(route, requestId).put("request", request))
}

/** Comment pages use the provider/profile and opaque cursor supplied by Core. */
@UnstableApi
@Composable
internal fun NativeComments(model: NativeViewModel, route: NativeRoute) {
    val scope = rememberCoroutineScope()
    var sort by remember(route) { mutableStateOf("hot") }
    var page by remember(route, sort) { mutableStateOf<JSONObject?>(null) }
    var rows by remember(route, sort) { mutableStateOf(emptyList<JSONObject>()) }
    var cursor by remember(route, sort) { mutableStateOf<String?>(null) }
    var revision by remember(route, sort) { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<NativeText?>(null) }
    var actionError by remember { mutableStateOf<NativeText?>(null) }
    var activeRequest by remember { mutableStateOf("") }
    var draft by rememberSaveable(route) { mutableStateOf("") }
    var replyTarget by remember(route) { mutableStateOf<JSONObject?>(null) }
    var sending by remember { mutableStateOf(false) }
    var composerError by remember { mutableStateOf<NativeText?>(null) }
    var repliesRevision by remember(route) { mutableIntStateOf(0) }
    var expandedIds by remember(route) { mutableStateOf(setOf<String>()) }
    val listState = rememberLazyListState()

    LaunchedEffect(route, sort, revision) {
        val requestId = UUID.randomUUID().toString()
        activeRequest = requestId
        val appending = cursor != null
        if (appending) loadingMore = true else loading = true
        error = null
        try {
            val result = requestComments(model, route, sort, cursor, parentId = null, requestId = requestId)
            rows = (if (!appending) emptyList() else rows).plus(result.optJSONArray("items").objects())
                .distinctBy { it.text("id") }
            page = result
            cursor = result.text("nextCursor").takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                runCatching { model.core.invoke("provider_comments_cancel", commentScope(route, requestId)) }
            }
            throw cancelled
        } catch (_: Throwable) {
            error = NativeText(R.string.native_comments_failed)
        } finally {
            if (activeRequest == requestId) {
                loading = false
                loadingMore = false
            }
        }
    }

    // Top-level comments load continuously while scrolling; reply threads stay explicit.
    val nearEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 3
        }
    }
    LaunchedEffect(nearEnd, cursor, loading, loadingMore, error) {
        if (nearEnd && cursor != null && !loading && !loadingMore && error == null) {
            revision++
        }
    }

    fun reload() {
        rows = emptyList()
        cursor = null
        revision++
    }

    fun toggleLike(comment: JSONObject) {
        actionError = null
        scope.launch {
            try {
                val updated = requestLike(model, route, comment)
                rows = rows.map { if (it.text("id") == updated.text("id")) updated else it }
            } catch (failure: Throwable) {
                actionError = commentFailure(failure, R.string.native_comments_like_failed)
            }
        }
    }

    fun submit() {
        val content = draft.trim()
        if (content.isEmpty() || sending) return
        sending = true
        composerError = null
        scope.launch {
            try {
                val request = JSONObject().put("songId", route.id).put("content", content)
                    .put("replyToCommentId", replyTarget?.text("id") ?: JSONObject.NULL)
                model.core.objectResult("provider_create_comment", commentScope(route).put("request", request))
                draft = ""
                replyTarget = null
                repliesRevision++
                reload()
            } catch (failure: Throwable) {
                composerError = commentFailure(failure, R.string.native_comments_send_failed)
            } finally {
                sending = false
            }
        }
    }

    val writesSupported = page?.optBoolean("writesSupported") == true
    val repliesSupported = page?.optBoolean("repliesSupported") == true
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).testTag("comments-list"), state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            item {
                NativeSectionTitle(route.query)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val sorts = listOf("hot" to R.string.native_comments_hot, "new" to R.string.native_comments_new).filter { (id, _) ->
                        val supported = page?.optJSONArray("supportedSorts")
                        supported == null || (0 until supported.length()).any { supported.optString(it) == id }
                    }.map { (id, label) -> id to stringResource(label) }
                    if (sorts.isNotEmpty()) ButtonGroup(overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) }) {
                        sorts.forEach { (id, label) ->
                            toggleableItem(checked = sort == id, label = label, onCheckedChange = { sort = id }, enabled = !loading)
                        }
                    }
                    page?.optLong("total")?.takeIf { it > 0 }?.let { total ->
                        Text(stringResource(R.string.native_comments_total, total), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            items(rows, key = { it.text("id") }) { comment ->
                val id = comment.text("id")
                CommentCard(
                    comment = comment,
                    writesSupported = writesSupported,
                    topLevel = true,
                    repliesSupported = repliesSupported,
                    expanded = id in expandedIds,
                    onToggleReplies = {
                        expandedIds = if (id in expandedIds) expandedIds - id else expandedIds + id
                    },
                    onLike = { toggleLike(comment) },
                    onReply = { replyTarget = comment },
                    replies = {
                        CommentReplies(model, route, comment, writesSupported, repliesRevision,
                            onReply = { replyTarget = it }, onError = { actionError = it })
                    },
                )
            }
            if (loading || loadingMore) item { LinearWavyProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { item {
                Text(it.resolve(), color = MaterialTheme.colorScheme.error)
                NativeTextButton(onClick = { revision++ }) { Text(stringResource(R.string.native_retry)) }
            } }
            actionError?.let { item {
                Text(it.resolve(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
            } }
            if (!loading && error == null && rows.isEmpty()) item { Text(stringResource(R.string.native_comments_empty)) }
        }
        if (writesSupported) {
            Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    replyTarget?.let { target ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.native_comments_reply_to, target.text("author")),
                                style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            NativeTextButton(onClick = { replyTarget = null }) { Text(stringResource(R.string.native_comments_cancel_reply)) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(draft, { draft = it.take(4000) }, Modifier.weight(1f), enabled = !sending,
                            placeholder = { Text(stringResource(R.string.native_comments_placeholder)) }, maxLines = 4,
                            shape = MaterialTheme.shapes.extraLarge)
                        NativeFilledIconButton(onClick = { submit() }, enabled = draft.isNotBlank() && !sending,
                            modifier = Modifier.testTag("comment-send")) {
                            if (sending) CircularWavyProgressIndicator(Modifier.size(18.dp),
                                stroke = with(LocalDensity.current) { androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()) })
                            else Icon(NativeIcons.Send, stringResource(R.string.native_comments_send))
                        }
                    }
                    composerError?.let { Text(it.resolve(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
    }
}

@Composable
private fun CommentAvatar(url: String, author: String, modifier: Modifier = Modifier) {
    Box(modifier.clip(MaterialShapes.Circle.toShape()).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center) {
        Text(author.trim().take(1).ifBlank { "♪" }, style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer)
        if (url.startsWith("https://")) AsyncImage(model = url, contentDescription = null,
            modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun CommentRow(
    comment: JSONObject,
    writesSupported: Boolean,
    avatarSize: Dp,
    onLike: () -> Unit,
    onReply: () -> Unit,
) {
    val liked = comment.optBoolean("isLiked")
    val timeMs = comment.optLong("timeMs").takeIf { it > 0 }
    val location = comment.text("location").takeIf(String::isNotBlank)
    val author = comment.text("author").ifBlank { stringResource(R.string.native_comments_anonymous) }
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CommentAvatar(comment.text("avatarUrl"), author, Modifier.size(avatarSize))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(author, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (timeMs != null) Text(DateUtils.getRelativeTimeSpanString(timeMs).toString(),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(comment.text("content").decodeCommentText(), style = MaterialTheme.typography.bodyMedium)
            comment.optJSONObject("replyTo")?.let { quote ->
                Text("${quote.text("author")}：${quote.text("content").decodeCommentText()}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (location != null) Text(stringResource(R.string.native_comments_ip, location),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                else Spacer(Modifier.weight(1f))
                if (writesSupported) {
                    NativeTextButton(onClick = onReply, size = NativeButtonSize.ExtraSmall) {
                        Text(stringResource(R.string.native_comments_reply))
                    }
                    NativeTextButton(onClick = onLike, size = NativeButtonSize.ExtraSmall) {
                        Icon(if (liked) NativeIcons.HeartFilled else NativeIcons.Heart, null, Modifier.size(15.dp),
                            tint = if (liked) MaterialTheme.colorScheme.error else LocalContentColor.current)
                        Spacer(Modifier.width(3.dp))
                        Text(comment.optLong("likedCount").toString())
                    }
                } else Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(NativeIcons.Heart, null, Modifier.size(14.dp))
                    Text(comment.optLong("likedCount").toString(), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun CommentCard(
    comment: JSONObject,
    writesSupported: Boolean,
    topLevel: Boolean,
    repliesSupported: Boolean,
    expanded: Boolean,
    onToggleReplies: () -> Unit,
    onLike: () -> Unit,
    onReply: () -> Unit,
    replies: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        CommentRow(comment, writesSupported, if (topLevel) 40.dp else 32.dp, onLike, onReply)
        if (topLevel && repliesSupported && comment.optLong("replyCount") > 0) {
            Row(Modifier.padding(start = 52.dp)) {
                NativeTextButton(onClick = onToggleReplies, size = NativeButtonSize.ExtraSmall) {
                    Text(stringResource(if (expanded) R.string.native_comments_hide_replies else R.string.native_comments_replies,
                        comment.optLong("replyCount")))
                    Spacer(Modifier.width(2.dp))
                    Icon(if (expanded) NativeIcons.ChevronUp else NativeIcons.ChevronDown, null, Modifier.size(16.dp))
                }
            }
        }
        if (expanded) replies()
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    }
}

/** Inline reply thread: first page loads immediately, later pages stay manual. */
@Composable
private fun CommentReplies(
    model: NativeViewModel,
    route: NativeRoute,
    parent: JSONObject,
    writesSupported: Boolean,
    refreshKey: Int,
    onReply: (JSONObject) -> Unit,
    onError: (NativeText) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val parentId = parent.text("id")
    var items by remember(parentId, refreshKey) { mutableStateOf(emptyList<JSONObject>()) }
    var cursor by remember(parentId, refreshKey) { mutableStateOf<String?>(null) }
    var revision by remember(parentId, refreshKey) { mutableIntStateOf(0) }
    var loading by remember(parentId, refreshKey) { mutableStateOf(false) }
    var error by remember(parentId, refreshKey) { mutableStateOf<NativeText?>(null) }
    var activeRequest by remember { mutableStateOf("") }

    LaunchedEffect(parentId, refreshKey, revision) {
        val requestId = UUID.randomUUID().toString()
        activeRequest = requestId
        val appending = cursor != null
        loading = true
        error = null
        try {
            val result = requestComments(model, route, sort = "hot", cursor = cursor, parentId = parentId, requestId = requestId)
            items = (if (appending) items else emptyList()).plus(result.optJSONArray("items").objects())
                .distinctBy { it.text("id") }
            cursor = result.text("nextCursor").takeIf(String::isNotBlank)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                runCatching { model.core.invoke("provider_comments_cancel", commentScope(route, requestId)) }
            }
            throw cancelled
        } catch (_: Throwable) {
            error = NativeText(R.string.native_comments_failed)
        } finally {
            if (activeRequest == requestId) loading = false
        }
    }

    Column(Modifier.padding(start = 16.dp)) {
        items.forEach { reply ->
            val replyId = reply.text("id")
            CommentRow(reply, writesSupported, 32.dp,
                onLike = {
                    scope.launch {
                        try {
                            val updated = requestLike(model, route, reply)
                            items = items.map { if (it.text("id") == replyId) updated else it }
                        } catch (failure: Throwable) {
                            onError(commentFailure(failure, R.string.native_comments_like_failed))
                        }
                    }
                },
                onReply = { onReply(reply) })
        }
        if (loading) LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
        error?.let {
            Text(it.resolve(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
            NativeTextButton(onClick = { revision++ }, size = NativeButtonSize.ExtraSmall) {
                Text(stringResource(R.string.native_retry))
            }
        }
        cursor?.let { next ->
            NativeTextButton(enabled = !loading, size = NativeButtonSize.ExtraSmall,
                onClick = { cursor = next; revision++ }, modifier = Modifier.padding(start = 44.dp)) {
                Text(stringResource(R.string.native_comments_more_replies))
            }
        }
    }
}
