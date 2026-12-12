package org.yaqmc.android.nativeui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.yaqmc.android.R

private data class SleepTimer(val remainingMs: Long, val finishTrack: Boolean)

@Composable
internal fun SleepTimerDialog(core: NativeCoreApi, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var timer by remember { mutableStateOf<SleepTimer?>(null) }
    var minutes by remember { mutableStateOf("30") }
    var finishTrack by remember { mutableStateOf(true) }
    var loaded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(core, saving, failed) {
        if (saving || failed) return@LaunchedEffect
        try {
            do {
                val result = core.invoke("player_get_sleep_timer") as JSONArray?
                timer = result?.let { SleepTimer(it.getLong(0), it.getBoolean(1)) }
                loaded = true
                if (timer != null) delay(5_000)
            } while (timer != null)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        }
    }

    val active = timer
    val duration = minutes.toIntOrNull()?.takeIf { it in 1..1440 }
    fun submit() {
        if (saving) return
        saving = true
        scope.launch {
            try {
                val params = JSONObject().put("minutes", if (active == null) duration else JSONObject.NULL)
                    .put("finishTrack", active?.finishTrack ?: finishTrack)
                core.invoke("player_set_sleep_timer", params)
                close()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                failed = true
                saving = false
            }
        }
    }
    NativeAlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = { Text(stringResource(R.string.native_sleep_timer)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    failed -> Text(stringResource(R.string.native_sleep_failed), color = MaterialTheme.colorScheme.error)
                    !loaded -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    active != null -> {
                        if (active.remainingMs > 0L) {
                            Text(stringResource(R.string.native_sleep_remaining, (active.remainingMs + 59_999) / 60_000),
                                style = MaterialTheme.typography.headlineSmall)
                        }
                        Text(stringResource(when {
                            active.remainingMs == 0L && active.finishTrack -> R.string.native_sleep_waiting
                            active.finishTrack -> R.string.native_sleep_finish
                            else -> R.string.native_sleep_immediate
                        }))
                    }
                    else -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (value in listOf("15", "30", "60")) {
                                FilterChip(selected = minutes == value, onClick = { minutes = value }, enabled = !saving,
                                    label = { Text(stringResource(R.string.native_sleep_minutes, value)) })
                            }
                        }
                        OutlinedTextField(minutes, { if (it.length <= 4 && it.all(Char::isDigit)) minutes = it },
                            modifier = Modifier.fillMaxWidth().testTag("sleep-minutes"), singleLine = true,
                            label = { Text(stringResource(R.string.native_sleep_duration)) },
                            isError = minutes.isNotEmpty() && duration == null, enabled = !saving,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        PreferenceSwitch(stringResource(R.string.native_sleep_finish), finishTrack,
                            Modifier.testTag("sleep-finish-track"), enabled = !saving) { finishTrack = it }
                    }
                }
            }
        },
        confirmButton = {
            if (failed) {
                TextButton(onClick = { loaded = false; failed = false }) { Text(stringResource(R.string.native_retry)) }
            } else {
                TextButton(onClick = ::submit, enabled = loaded && !saving && (active != null || duration != null),
                    modifier = Modifier.testTag("sleep-submit")) {
                    Text(stringResource(if (active == null) R.string.native_sleep_start else R.string.native_sleep_cancel))
                }
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !saving) { Text(stringResource(R.string.native_back)) } },
    )
}
