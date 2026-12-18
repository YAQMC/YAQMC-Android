@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.yaqmc.android.nativeui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.yaqmc.android.R

private enum class DevicePlaybackPhase { Idle, Loading, Ready, Taking, Done, Error }

private fun deviceScope(track: Track) = JSONObject().put("providerId", track.providerId).put("profileId", track.profileId)

private fun formatDevicePlaybackTime(ms: Long): String =
    if (ms <= 0) "" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))

private fun sharingSummary(sharing: JSONObject): Int {
    if (sharing.text("lastErrorCode") == "preview-only") return R.string.native_device_playback_preview_only
    return when (sharing.text("reportStatus")) {
        "reported" -> R.string.native_device_playback_status_reported
        "unconfirmed" -> R.string.native_device_playback_status_unconfirmed
        else -> R.string.native_device_playback_status_not_sent
    }
}

private fun resultSummary(result: JSONObject): Int {
    if (result.text("reportErrorCode") == "preview-only") return R.string.native_device_playback_preview_only
    return when (result.text("reportStatus")) {
        "reported" -> R.string.native_device_playback_reported
        "not-sent" -> R.string.native_device_playback_not_sent
        else -> R.string.native_device_playback_unconfirmed
    }
}

/**
 * Opt-in cross-device resume for one QQ Music account. The preview is read-only; only an explicit
 * confirmation replaces the local queue and sends one listening-state report.
 */
@UnstableApi
@Composable
internal fun DevicePlaybackControl(track: Track, model: NativeViewModel) {
    val account by model.account.collectAsStateWithLifecycle()
    if (track.providerId != "qqmusic") return
    val authenticated = account.authenticated && account.providerId == track.providerId && account.profileId == track.profileId
    val scope = remember(track.providerId, track.profileId) { deviceScope(track) }
    val coroutine = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf(DevicePlaybackPhase.Idle) }
    var preview by remember { mutableStateOf<JSONObject?>(null) }
    var result by remember { mutableStateOf<JSONObject?>(null) }
    var expired by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorCode by remember { mutableStateOf<String?>(null) }
    var sharing by remember { mutableStateOf<JSONObject?>(null) }
    var sharingPending by remember { mutableStateOf(false) }
    var sharingError by remember { mutableStateOf(false) }

    suspend fun load() {
        if (busy) return
        busy = true
        phase = DevicePlaybackPhase.Loading
        result = null
        preview = null
        expired = false
        errorCode = null
        try {
            val value = model.core.invoke("provider_device_playback_preview", JSONObject(scope.toString()))
            preview = value as? JSONObject
            phase = DevicePlaybackPhase.Ready
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            errorCode = (failure as? CoreFailure)?.code ?: "unknown"
            phase = DevicePlaybackPhase.Error
        } finally {
            busy = false
        }
    }

    suspend fun takeOver() {
        val token = preview?.text("token").orEmpty()
        if (busy || expired || token.isBlank()) return
        busy = true
        phase = DevicePlaybackPhase.Taking
        preview = null
        try {
            result = model.core.objectResult(
                "provider_device_playback_takeover",
                JSONObject(scope.toString()).put("token", token),
            )
            phase = DevicePlaybackPhase.Done
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            errorCode = (failure as? CoreFailure)?.code ?: "unknown"
            phase = DevicePlaybackPhase.Error
        } finally {
            busy = false
        }
    }

    suspend fun readSharing() {
        if (sharingPending) return
        try {
            sharing = model.core.objectResult("provider_device_playback_sharing", JSONObject(scope.toString()))
            sharingError = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            sharingError = true
        }
    }

    suspend fun configureSharing(enabled: Boolean) {
        if (sharingPending || sharing == null) return
        sharingPending = true
        try {
            sharing = model.core.objectResult(
                "provider_device_playback_sharing",
                JSONObject(scope.toString()).put("enabled", enabled),
            )
            sharingError = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            sharingError = true
        } finally {
            sharingPending = false
        }
    }

    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        while (isActive) {
            readSharing()
            delay(3_000)
        }
    }
    LaunchedEffect(preview) {
        val current = preview ?: return@LaunchedEffect
        delay(current.optLong("expiresInMs", 30_000).coerceAtLeast(0))
        expired = true
    }

    NativeIconButton(
        onClick = {
            open = true
            if (phase == DevicePlaybackPhase.Idle) coroutine.launch { load() }
        },
        enabled = authenticated,
        modifier = Modifier.testTag("player-device-playback"),
    ) {
        Icon(
            NativeIcons.Devices,
            stringResource(if (authenticated) R.string.native_device_playback else R.string.native_device_playback_login),
            Modifier.size(NativeIconButtonSize.Small.iconSize()),
        )
    }

    if (!open) return
    NativeAlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.native_device_playback)) },
        confirmButton = {
            NativeTextButton(onClick = { open = false }) { Text(stringResource(R.string.native_device_playback_close)) }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.native_device_playback_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val sharingEnabled = sharing?.optBoolean("enabled") == true
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(
                            value = sharingEnabled,
                            enabled = sharing != null && !sharingPending,
                            role = Role.Switch,
                            onValueChange = { coroutine.launch { configureSharing(it) } },
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.native_device_playback_sharing), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.native_device_playback_sharing_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = sharingEnabled, onCheckedChange = null, enabled = sharing != null && !sharingPending)
                }
                sharing?.let { value ->
                    val platform = if (value.text("platform") == "android") "Android" else "Desktop"
                    Text(
                        stringResource(R.string.native_device_playback_platform, platform),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (value.optBoolean("enabled")) {
                        Text(stringResource(sharingSummary(value)), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (sharingError) {
                    Text(
                        stringResource(R.string.native_device_playback_sharing_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                when (phase) {
                    DevicePlaybackPhase.Loading -> {
                        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.native_device_playback_loading), style = MaterialTheme.typography.bodySmall)
                    }
                    DevicePlaybackPhase.Taking -> {
                        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.native_device_playback_taking), style = MaterialTheme.typography.bodySmall)
                    }
                    DevicePlaybackPhase.Error -> Text(
                        stringResource(R.string.native_device_playback_error) +
                            (errorCode?.let { " ($it)" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    DevicePlaybackPhase.Ready -> {
                        val value = preview
                        if (value == null) {
                            Text(stringResource(R.string.native_device_playback_empty), style = MaterialTheme.typography.bodySmall)
                        } else {
                            val tracks = value.optJSONArray("tracks").objects().map(::Track)
                            val current = tracks.firstOrNull { it.id == value.text("currentSongId") }
                            Text(
                                current?.title?.ifBlank { null } ?: stringResource(R.string.native_unknown_song),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (!current?.artists.isNullOrBlank()) {
                                Text(current.artists, style = MaterialTheme.typography.bodyMedium)
                            }
                            value.optJSONObject("sourceDevice")?.text("name")?.takeIf { it.isNotBlank() }?.let { source ->
                                Text(
                                    stringResource(R.string.native_device_playback_source, source),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                stringResource(R.string.native_device_playback_updated, formatDevicePlaybackTime(value.optLong("updatedAtMs"))),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val queue = stringResource(R.string.native_device_playback_queue, tracks.size) +
                                if (value.optBoolean("queueTruncated")) " · " + stringResource(R.string.native_device_playback_truncated) else ""
                            Text(queue, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                stringResource(if (expired) R.string.native_device_playback_expired else R.string.native_device_playback_confirm),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            NativeButton(
                                onClick = { coroutine.launch { takeOver() } },
                                enabled = !expired && !busy && current != null,
                                modifier = Modifier.testTag("device-playback-takeover"),
                            ) { Text(stringResource(R.string.native_device_playback_takeover)) }
                        }
                    }
                    else -> Unit
                }
                result?.let { value ->
                    if (value.optBoolean("localStarted")) {
                        Text(
                            stringResource(
                                if (value.text("reportErrorCode") == "preview-only") R.string.native_device_playback_preview_only
                                else R.string.native_device_playback_local_started,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        Text(stringResource(R.string.native_device_playback_local_not_started), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(stringResource(resultSummary(value)), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.native_device_playback_remote_unconfirmed), style = MaterialTheme.typography.bodySmall)
                }
                NativeTextButton(
                    onClick = { coroutine.launch { load() } },
                    enabled = !busy,
                    modifier = Modifier.testTag("device-playback-refresh"),
                ) { Text(stringResource(R.string.native_device_playback_refresh)) }
            }
        },
    )
}
