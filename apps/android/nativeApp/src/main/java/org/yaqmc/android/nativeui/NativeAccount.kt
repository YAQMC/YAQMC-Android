@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.yaqmc.android.nativeui

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.yaqmc.android.PhoneSecurityVerificationActivity
import org.yaqmc.android.R
import java.text.DateFormat
import java.util.Date

@Composable
internal fun PhoneLoginDialog(model: NativeViewModel, state: PhoneLoginUi) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val securityLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            model.sendPhoneLoginCode()
        } else {
            model.clearPhoneSecurityAutoLaunch()
        }
    }
    fun launchSecurity(rawUrl: String) {
        val url = safePhoneSecurityUrl(rawUrl)
        if (url == null) {
            model.clearPhoneSecurityAutoLaunch()
            model.notify(R.string.native_login_config_invalid)
            return
        }
        model.consumePhoneSecurityAutoLaunch()
        runCatching {
            securityLauncher.launch(Intent(context, PhoneSecurityVerificationActivity::class.java)
                .putExtra(PhoneSecurityVerificationActivity.EXTRA_URL, url))
        }.onFailure {
            model.clearPhoneSecurityAutoLaunch()
            model.notify(R.string.native_login_config_invalid)
        }
    }
    val resendSeconds by produceState(0, state.resendAtMs) {
        val deadline = state.resendAtMs ?: run { value = 0; return@produceState }
        while (true) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            value = if (remaining <= 0) 0 else ((remaining + 999) / 1000).toInt()
            if (remaining <= 0) break
            delay(250)
        }
    }
    val canSend = !state.busy && state.validPhone && resendSeconds == 0
    val canVerify = !state.busy && state.hasAttempt && state.validCode
    LaunchedEffect(state.securityUrl, state.securityAutoLaunch) {
        if (state.securityAutoLaunch && state.securityUrl.isNotBlank()) launchSecurity(state.securityUrl)
    }
    NativeAlertDialog(
        onDismissRequest = { if (!state.busy) model.dismissPhoneLogin() },
        title = { Text(stringResource(R.string.native_phone_login_title)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    OutlinedTextField(
                        value = state.countryCode,
                        onValueChange = model::updatePhoneCountryCode,
                        modifier = Modifier.width(104.dp).testTag("phone-login-country"),
                        enabled = !state.busy && !state.hasAttempt,
                        label = { Text(stringResource(R.string.native_phone_country_code)) },
                        prefix = { Text("+") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                    )
                    OutlinedTextField(
                        value = state.phone,
                        onValueChange = model::updatePhoneNumber,
                        modifier = Modifier.weight(1f).testTag("phone-login-number"),
                        enabled = !state.busy && !state.hasAttempt,
                        label = { Text(stringResource(R.string.native_phone_number)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (canSend) model.sendPhoneLoginCode() }),
                    )
                }
                OutlinedTextField(
                    value = state.code,
                    onValueChange = model::updatePhoneCode,
                    modifier = Modifier.fillMaxWidth().testTag("phone-login-code"),
                    enabled = !state.busy && state.hasAttempt,
                    label = { Text(stringResource(R.string.native_phone_verification_code)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (canVerify) model.verifyPhoneLoginCode() }),
                )
                state.notice?.let {
                    Text(it.resolve(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                state.expiresAtMs?.let {
                    Text(
                        stringResource(R.string.native_phone_expires,
                            DateFormat.getTimeInstance(DateFormat.SHORT, locale).format(Date(it))),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.error?.let {
                    Text(it.resolve(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (state.hasAttempt) {
                        NativeOutlinedButton(enabled = !state.busy, onClick = { model.changePhoneNumber() }) {
                            Text(stringResource(R.string.native_phone_change_number))
                        }
                        NativeOutlinedButton(enabled = canSend, onClick = { model.sendPhoneLoginCode() },
                            modifier = Modifier.testTag("phone-login-resend")) {
                            Text(if (resendSeconds > 0) stringResource(R.string.native_phone_resend_in, resendSeconds)
                                else stringResource(R.string.native_phone_resend))
                        }
                    } else {
                        NativeOutlinedButton(enabled = canSend, onClick = { model.sendPhoneLoginCode() },
                            modifier = Modifier.testTag("phone-login-send")) {
                            Text(if (resendSeconds > 0) stringResource(R.string.native_phone_resend_in, resendSeconds)
                                else stringResource(R.string.native_phone_send_code))
                        }
                    }
                }
                if (state.securityUrl.isNotBlank()) {
                    Text(stringResource(R.string.native_phone_security_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    NativeOutlinedButton(enabled = !state.busy, onClick = { launchSecurity(state.securityUrl) }) {
                        Text(stringResource(R.string.native_phone_open_security))
                    }
                }
                if (state.busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            NativeTextButton(enabled = canVerify, onClick = { model.verifyPhoneLoginCode() },
                modifier = Modifier.testTag("phone-login-submit")) {
                Text(stringResource(R.string.native_phone_submit))
            }
        },
        dismissButton = {
            NativeTextButton(enabled = !state.busy, onClick = { model.dismissPhoneLogin() }) {
                Text(stringResource(R.string.native_cancel))
            }
        },
    )
}

@Composable
internal fun AccountMembership(account: AccountUi) {
    val membership = account.entitlement
    if (account.identity.isBlank() && membership == null) return
    val locale = LocalConfiguration.current.locales[0]
    NativeSettingsGroup(stringResource(R.string.native_membership)) {
        if (account.identity.isNotBlank()) {
            ListItem(
                leadingContent = { Icon(NativeIcons.CircleUserRound, null, tint = MaterialTheme.colorScheme.primary) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            ) { Text(account.identity) }
        }
        if (account.identity.isNotBlank() && membership != null) NativeSettingsDivider()
        membership?.let { membership ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(NativeIcons.StarFilled, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(membershipTier(membership.text("tier"))), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(membershipState(membership.text("membership"))),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    if (!membership.isNull("expiresAtMs")) {
                        val expiry = DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(membership.optLong("expiresAtMs")))
                        Text(stringResource(R.string.native_expires, expiry), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val secondary = membership.optJSONArray("secondaryEntitlements")
                    val labels = if (secondary == null) emptyList() else (0 until secondary.length()).mapNotNull { secondaryEntitlement(secondary.optString(it)) }.map { stringResource(it) }
                    if (labels.isNotEmpty()) Text(stringResource(R.string.native_secondary, labels.joinToString(" · ")),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun AccountLibraryNotice(account: AccountUi, model: NativeViewModel) {
    if (account.authenticated) return
    val route by model.route.collectAsStateWithLifecycle()
    NativeTonalSurface(Modifier.testTag("library-account-notice")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(when (account.state) {
                "guest" -> stringResource(R.string.native_library_login)
                "session-expired", "reauthentication-required" -> stringResource(R.string.native_library_reauth)
                else -> accountLabel(account.state, account.upstreamCode)
            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (account.state == "restoring-session" || account.loginPending) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            NativeTextButton(onClick = { model.navigate(NativeRoute("account", providerId = route.providerId, profileId = route.profileId)) }) { Text(stringResource(R.string.native_account_settings)) }
        }
    }
}

@Composable
internal fun PlaylistActions(model: NativeViewModel, route: NativeRoute, page: CatalogPage) {
    val account by model.account.collectAsStateWithLifecycle()
    val summaries by model.playlistSummaries.collectAsStateWithLifecycle()
    val pending by model.pendingPlaylists.collectAsStateWithLifecycle()
    val errors by model.playlistErrors.collectAsStateWithLifecycle()
    val player by model.player.collectAsStateWithLifecycle()
    val original = page.raw.optJSONObject("summary") ?: if (route.kind == "account-playlist") runCatching { JSONObject(route.playlist) }.getOrNull() else page.raw
    val summary = summaries[route.id] ?: original ?: return
    val busy = route.id in pending
    val write = account.authenticated && account.providerId == route.providerId && account.profileId == route.profileId && account.capabilities.optBoolean("playlistWrite")
    var renaming by rememberSaveable(route.id) { mutableStateOf(false) }
    var draft by rememberSaveable(route.id) { mutableStateOf("") }
    var confirmDelete by rememberSaveable(route.id) { mutableStateOf(false) }
    var confirmRemove by remember(route.id) { mutableStateOf<Track?>(null) }
    LaunchedEffect(summary.text("title"), busy) { if (!busy && renaming && summary.text("title") == draft.trim()) renaming = false }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (route.kind == "playlist" && summaries[route.id] != null && summary.text("ownership").isNotBlank()) Text(stringResource(NativeModels.ownershipLabel(summary.text("ownership"))))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (summary.canEdit("canRename")) NativeOutlinedButton(enabled = write && !busy, onClick = { draft = summary.text("title"); renaming = true }) { Text(stringResource(R.string.native_rename_playlist)) }
            if (summary.canEdit("canAddTracks")) NativeOutlinedButton(enabled = write && !busy && player.current?.writable == true, onClick = { player.current?.let { model.mutatePlaylist("add", summary, track = it) } }) { Text(stringResource(R.string.native_add_current)) }
            if (summary.canEdit("canRemoveTracks")) NativeOutlinedButton(enabled = write && !busy && player.current?.writable == true, onClick = { confirmRemove = player.current }) { Text(stringResource(R.string.native_remove_current)) }
            if (summary.canEdit("canDelete")) NativeOutlinedButton(enabled = write && !busy, onClick = { confirmDelete = true }) { Text(stringResource(R.string.native_delete_playlist)) }
            if (summary.text("ownership") != "owned" && (route.providerId == "qqmusic" || write)) {
                val collected = summary.text("ownership") == "collected"
                NativeOutlinedButton(enabled = !busy && (!account.authenticated || write), onClick = { model.mutatePlaylist("collect", summary, collected = !collected) }) {
                    Text(stringResource(if (collected) R.string.native_uncollect_playlist else R.string.native_collect_playlist))
                }
            }
        }
        if (busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        errors[route.id]?.let { Text(it.resolve(), color = MaterialTheme.colorScheme.error) }
    }
    if (renaming) NativeAlertDialog(onDismissRequest = { if (!busy) renaming = false }, title = { Text(stringResource(R.string.native_rename_playlist)) },
        text = { Column { OutlinedTextField(draft, { draft = it }, singleLine = true, enabled = !busy, isError = !validPlaylistTitle(draft))
            if (!validPlaylistTitle(draft)) Text(stringResource(R.string.native_title_rules), color = MaterialTheme.colorScheme.error)
            errors[route.id]?.let { Text(it.resolve(), color = MaterialTheme.colorScheme.error) } } },
        confirmButton = { NativeTextButton(enabled = !busy && validPlaylistTitle(draft), onClick = { model.mutatePlaylist("rename", summary, title = draft) }) { Text(stringResource(R.string.native_confirm)) } },
        dismissButton = { NativeTextButton(enabled = !busy, onClick = { renaming = false }) { Text(stringResource(R.string.native_cancel)) } })
    if (confirmDelete) Confirm(stringResource(R.string.native_confirm_delete_playlist, summary.text("title")), { confirmDelete = false }) { model.mutatePlaylist("delete", summary) }
    confirmRemove?.let { track -> Confirm(stringResource(R.string.native_confirm_remove_current, track.title), { confirmRemove = null }) { model.mutatePlaylist("remove", summary, track = track) } }
}

@Composable
internal fun AddToPlaylistDialog(model: NativeViewModel) {
    val picker by model.picker.collectAsStateWithLifecycle()
    val pending by model.pendingPlaylists.collectAsStateWithLifecycle()
    val errors by model.playlistErrors.collectAsStateWithLifecycle()
    val state = picker ?: return
    NativeAlertDialog(onDismissRequest = { model.closePicker() }, title = { Text(stringResource(R.string.native_add_playlist)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text(state.track.title) }
                items(state.playlists, key = { it.id }) { playlist ->
                    NativeTextButton(enabled = playlist.id !in pending, onClick = { model.mutatePlaylist("add", playlist.json, track = state.track) }, modifier = Modifier.fillMaxWidth()) {
                        Text(playlist.title, Modifier.weight(1f))
                        if (playlist.id in pending) CircularWavyProgressIndicator(Modifier.size(20.dp), stroke = with(LocalDensity.current) { Stroke(width = 2.dp.toPx()) })
                    }
                    errors[playlist.id]?.let { Text(it.resolve(), color = MaterialTheme.colorScheme.error) }
                }
                if (state.loading) item { LinearWavyProgressIndicator(Modifier.fillMaxWidth()) }
                state.error?.let { error -> item { ErrorRetry(error, { model.loadPicker(reset = !state.loaded) }) } }
                if (state.stale) item { Text(stringResource(R.string.native_stale)); NativeTextButton(onClick = { model.loadPicker(reset = true) }) { Text(stringResource(R.string.native_refresh)) } }
                if (!state.loading && state.error == null && state.playlists.isEmpty() && state.cursor == null) item { Text(stringResource(R.string.native_no_writable_playlists)) }
                if (state.cursor != null && !state.loading && state.error == null) item {
                    LaunchedEffect(state.cursor) { model.loadPicker() }
                    NativeTextButton(onClick = { model.loadPicker() }) { Text(stringResource(R.string.native_load_more)) }
                }
            }
        }, confirmButton = { NativeTextButton(onClick = { model.closePicker() }) { Text(stringResource(R.string.native_cancel)) } })
}
