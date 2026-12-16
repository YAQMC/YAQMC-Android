@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.yaqmc.android.nativeui

import android.text.TextUtils
import android.util.Base64
import android.view.View
import android.webkit.WebView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.Locale
import kotlinx.coroutines.flow.drop
import org.json.JSONArray
import org.json.JSONObject
import org.yaqmc.android.R

internal class NativePluginSettingsSchema(schema: JSONObject, language: String) {
    val fields = schema.optJSONArray("fields").objects().filter { it.text("id").isNotBlank() }.distinctBy { it.text("id") }
    val groups = schema.optJSONArray("groups").objects().filter { it.text("id").isNotBlank() }.distinctBy { it.text("id") }
    val byId = fields.associateBy { it.text("id") }
    private val dictionaries = schema.optJSONObject("i18n")
    private val locale = Locale.forLanguageTag(language)
    private val locales = listOf(language, listOf(locale.language, locale.country).filter(String::isNotBlank).joinToString("-"), locale.language).distinct()

    fun text(source: String) = locales.firstNotNullOfOrNull {
        dictionaries?.optJSONObject(it)?.opt(source)?.let { value -> (value as? String)?.takeIf(String::isNotBlank) }
    } ?: source

    fun label(field: JSONObject) = text(field.text("label", field.text("id")))

    fun options(field: JSONObject): List<Pair<String, String>> {
        val options = field.optJSONArray("options") ?: return emptyList()
        return (0 until options.length()).mapNotNull { index ->
            when (val option = options.opt(index)) {
                is String -> option to text(option)
                is JSONObject -> (option.opt("value") as? String)?.let { it to text(option.text("label", it)) }
                else -> null
            }
        }.distinctBy { it.first }
    }

    fun inheritance(field: JSONObject): List<JSONObject> = field.optJSONArray("inherits").settingStrings().mapNotNull(byId::get)

    fun effective(field: JSONObject, stored: (String) -> Any?): Pair<Any?, JSONObject?> {
        val candidates = listOf(field) + inheritance(field)
        for (candidate in candidates) stored(candidate.text("id"))?.let { return it to candidate }
        for (candidate in candidates) candidate.opt("default")?.takeUnless { it === JSONObject.NULL }?.let { return it to candidate }
        return null to null
    }
}

private fun JSONArray?.settingStrings() = if (this == null) emptyList() else (0 until length()).mapNotNull { opt(it) as? String }
private fun JSONObject.isSecretSetting() = optBoolean("secret") || text("type") == "password"

@Composable
internal fun PluginSettingsDialog(record: JSONObject, state: NativePluginState, close: () -> Unit, save: (JSONObject) -> Unit) {
    val pluginId = record.text("id")
    val language = LocalConfiguration.current.locales[0].toLanguageTag()
    val schema = remember(record, language) { NativePluginSettingsSchema(record.optJSONObject("settingsSchema") ?: JSONObject(), language) }
    val settings = state.settings?.takeIf { state.settingsPluginId == pluginId }
    val changes = remember(pluginId, settings) { mutableStateMapOf<String, Any>() }
    val groupStates = remember(pluginId) { mutableStateMapOf<String, Boolean>() }
    fun stored(id: String) = (changes[id] ?: settings?.opt(id))?.takeUnless { it === JSONObject.NULL }
    val styles = state.resources.optJSONArray("styles").objects().filter { it.text("pluginId") == pluginId }.joinToString("\n") { it.text("css") }
    val groups = schema.groups.associateBy { it.text("id") }
    val grouped = schema.fields.groupBy { it.text("group").takeIf(groups::containsKey).orEmpty() }
    val enabled = settings != null && !state.busy

    NativeAlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.native_plugin_settings)) }, text = {
        LazyColumn(Modifier.heightIn(max = 440.dp).testTag("plugin-settings-list"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.busy) item { LinearWavyProgressIndicator(Modifier.fillMaxWidth()) }
            state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            if (settings != null) for (groupId in listOf("") + groups.keys) {
                val fields = grouped[groupId].orEmpty()
                if (fields.isEmpty()) continue
                val group = groups[groupId]
                val collapsed = groupStates[groupId] ?: (group?.optBoolean("collapsed") == true)
                if (group != null) item {
                    NativeTextButton(onClick = { groupStates[groupId] = !collapsed }) { Text(schema.label(group), style = MaterialTheme.typography.titleSmall) }
                    group.text("description").takeIf(String::isNotBlank)?.let { Text(schema.text(it), style = MaterialTheme.typography.bodySmall) }
                }
                if (!collapsed) items(fields, key = { it.text("id") }) { field ->
                    val id = field.text("id")
                    val (value, source) = schema.effective(field, ::stored)
                    val inherits = schema.inheritance(field).isNotEmpty()
                    val inherited = inherits && stored(id) == null
                    val ownValue = if (field.isSecretSetting()) changes[id] else value
                    PluginSettingControl(field, schema, ownValue, enabled, inherited) { changes[id] = it }
                    field.text("description").takeIf(String::isNotBlank)?.let { Text(schema.text(it), style = MaterialTheme.typography.bodySmall) }
                    if (inherits && !field.isSecretSetting()) {
                        if (inherited) {
                            if (value != null) {
                                val shown = schema.options(source ?: field).firstOrNull { it.first == value }?.second ?: value.toString()
                                Text(stringResource(R.string.native_plugin_setting_inherited, shown), style = MaterialTheme.typography.bodySmall)
                            }
                        } else if (!field.optBoolean("required")) {
                            NativeTextButton(onClick = { changes[id] = JSONObject.NULL }, enabled = enabled) {
                                Text(stringResource(R.string.native_plugin_setting_inherit))
                            }
                        }
                    }
                    if (field.optBoolean("preview") && styles.isNotBlank() && !field.isSecretSetting()) {
                        val variables = schema.fields.filterNot { it.isSecretSetting() }.associate { it.text("id") to stored(it.text("id")) }
                        PluginSettingPreview(pluginId, id, value, styles, variables)
                    }
                }
            }
        }
    }, confirmButton = {
        NativeTextButton(enabled = enabled && changes.isNotEmpty(), modifier = Modifier.testTag("plugin-settings-save"), onClick = {
            val patch = JSONObject()
            changes.forEach { (id, value) ->
                val type = schema.byId[id]?.text("type")
                patch.put(id, if (type in setOf("number", "slider") && value is String) value.toDoubleOrNull() ?: value else value)
            }
            save(patch)
        }) { Text(stringResource(R.string.native_plugin_save)) }
    }, dismissButton = { NativeTextButton(onClick = close) { Text(stringResource(R.string.native_cancel)) } })
}

@Composable
private fun PluginSettingControl(
    field: JSONObject, schema: NativePluginSettingsSchema, value: Any?, enabled: Boolean, inherited: Boolean, edit: (Any) -> Unit,
) {
    val id = field.text("id")
    val type = field.text("type", "text")
    val label = schema.label(field)
    when (type) {
        "boolean" -> Row(Modifier.fillMaxWidth().toggleable(value == true, enabled = enabled, role = Role.Switch, onValueChange = edit),
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f)); Switch(value == true, null, enabled = enabled)
        }
        "select", "multiselect" -> Column {
            Text(label)
            val selections = (value as? JSONArray).settingStrings().toSet()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                schema.options(field).forEach { (key, name) ->
                    NativeToggleButton(
                        checked = !inherited && if (type == "select") value == key else key in selections,
                        onCheckedChange = { edit(if (type == "select") key else JSONArray((if (key in selections) selections - key else selections + key).toList())) },
                        enabled = enabled, modifier = Modifier.testTag("plugin-setting-$id-$key"),
                    ) { Text(name) }
                }
            }
        }
        "slider" -> Column {
            val min = field.optDouble("min", 0.0).toFloat()
            val max = field.optDouble("max", 100.0).toFloat().coerceAtLeast(min)
            val current = ((value as? Number)?.toFloat() ?: min).coerceIn(min, max)
            val state = remember(min, max) { SliderState(value = current, steps = 0, trackRange = min..max) }
            LaunchedEffect(current) { if (!state.isDragging) state.value = current }
            Text(label)
            Slider(state = state, onValueChange = { edit(it.toDouble()) }, enabled = enabled && max > min, modifier = Modifier.fillMaxWidth())
        }
        else -> if (field.isSecretSetting()) {
            val state = rememberTextFieldState(initialText = value?.toString().orEmpty())
            LaunchedEffect(state) {
                snapshotFlow { state.text.toString() }.drop(1).collect { edit(it) }
            }
            OutlinedSecureTextField(state = state, label = { Text(label) }, enabled = enabled,
                modifier = Modifier.fillMaxWidth().testTag("plugin-setting-$id"))
        } else OutlinedTextField(value?.toString().orEmpty(), edit, label = { Text(label) }, enabled = enabled,
            singleLine = true, modifier = Modifier.fillMaxWidth().testTag("plugin-setting-$id"))
    }
}

@Composable
private fun PluginSettingPreview(pluginId: String, id: String, value: Any?, css: String, values: Map<String, Any?>) {
    var replay by remember(id) { mutableIntStateOf(0) }
    val sheet = remember(css) { Base64.encodeToString(css.toByteArray(Charsets.UTF_8), Base64.NO_WRAP) }
    val declarations = remember(pluginId, values) {
        val namespace = pluginId.replace(Regex("[^a-z0-9-]+", RegexOption.IGNORE_CASE), "-")
        values.entries.mapNotNull { (field, entry) ->
            if (!Regex("[A-Za-z0-9_-]{1,40}").matches(field)) return@mapNotNull null
            val safe = when (entry) {
                is Number -> entry.toDouble().takeIf(Double::isFinite)?.toBigDecimal()?.stripTrailingZeros()?.toPlainString()
                is Boolean -> if (entry) "1" else "0"
                is String -> entry.takeIf { Regex("#[0-9A-Fa-f]{6}|[A-Za-z0-9_-]{1,64}").matches(it) }
                else -> null
            }
            safe?.let { "--yaqmc-setting-$namespace--$field:$it;" }
        }.joinToString("")
    }
    val html = """
        <!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
        <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src data: 'unsafe-inline'">
        <style>body{margin:0;display:grid;place-items:center;min-height:100vh}
          [data-yaqmc-setting-preview]{display:grid;place-items:center;width:100%;height:48px}
          [data-yaqmc-setting-preview-sample]{display:block;width:36px;height:24px;border-radius:6px;background:#6b84e4}</style>
        <link rel="stylesheet" href="data:text/css;base64,$sheet">
        <span data-yaqmc-setting-preview="${TextUtils.htmlEncode(id)}" data-value="${TextUtils.htmlEncode(value?.toString().orEmpty())}" style="$declarations" data-replay="$replay">
          <span data-yaqmc-setting-preview-sample></span>
        </span>
    """.trimIndent()
    AndroidView(factory = { context ->
        WebView(context).apply {
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
    }, modifier = Modifier.fillMaxWidth().height(48.dp), onRelease = { it.destroy() }, update = { view ->
        if (view.tag != html) {
            view.tag = html
            view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        }
    })
    NativeTextButton(onClick = { replay++ }) { Text(stringResource(R.string.native_plugin_setting_replay)) }
}
