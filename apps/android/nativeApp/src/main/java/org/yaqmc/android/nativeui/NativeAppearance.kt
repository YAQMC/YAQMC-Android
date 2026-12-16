@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package org.yaqmc.android.nativeui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import androidx.annotation.RequiresApi
import coil3.request.transformations
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.scheme.DynamicScheme
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.SchemeContent
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.scheme.SchemeFidelity
import com.materialkolor.scheme.SchemeFruitSalad
import com.materialkolor.scheme.SchemeMonochrome
import com.materialkolor.scheme.SchemeNeutral
import com.materialkolor.scheme.SchemeRainbow
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yaqmc.android.R

internal fun nativeColor(hex: String) = Color((0xff000000L or nativeHex(hex).drop(1).toLong(16)).toInt())

private fun Color.toHexString(): String = "#" + listOf(red, green, blue).joinToString("") {
    (it * 255f).roundToInt().coerceIn(0, 255).toString(16).padStart(2, '0').uppercase()
}

private fun nativeArgb(hex: String): Int = (0xFF000000L or nativeHex(hex).drop(1).toLong(16)).toInt()

/**
 * Monet, as KernelSU does it: the platform's dynamic scheme (or the selected key color) provides
 * one seed, and material-color-utilities builds every Material 3 role from it.
 */
@RequiresApi(Build.VERSION_CODES.S)
private fun systemDynamicColorScheme(context: android.content.Context, dark: Boolean): ColorScheme =
    if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

internal fun nativeDynamicKeyColor(context: android.content.Context, dark: Boolean): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    return systemDynamicColorScheme(context, dark).primary.toHexString()
}

private fun dynamicScheme(seed: String, dark: Boolean, style: String, spec: String): DynamicScheme {
    val source = Hct.fromInt(nativeArgb(seed))
    val specVersion = if (spec == "SPEC_2021") ColorSpec.SpecVersion.SPEC_2021 else ColorSpec.SpecVersion.SPEC_2025
    return when (style) {
        "Neutral" -> SchemeNeutral(source, dark, 0.0, specVersion)
        "Vibrant" -> SchemeVibrant(source, dark, 0.0, specVersion)
        "Expressive" -> SchemeExpressive(source, dark, 0.0, specVersion)
        "Rainbow" -> SchemeRainbow(source, dark, 0.0, specVersion)
        "FruitSalad" -> SchemeFruitSalad(source, dark, 0.0, specVersion)
        "Monochrome" -> SchemeMonochrome(source, dark, 0.0, specVersion)
        "Fidelity" -> SchemeFidelity(source, dark, 0.0, specVersion)
        "Content" -> SchemeContent(source, dark, 0.0, specVersion)
        else -> SchemeTonalSpot(source, dark, 0.0, specVersion)
    }
}

internal fun nativeDynamicScheme(settings: NativeAppearancePreferences, dark: Boolean, dynamicKeyColor: String? = null): DynamicScheme =
    dynamicScheme(
        seed = settings.keyColor.ifBlank { dynamicKeyColor?.takeIf(String::isNotBlank) ?: nativeFallbackKeyColor },
        dark = dark, style = settings.colorStyle, spec = settings.colorSpec,
    )

/** Builds the complete Material 3 role set from the Monet scheme, still honouring the background and opacity options. */
internal fun nativeColorScheme(settings: NativeAppearancePreferences, dark: Boolean, dynamicKeyColor: String? = null): ColorScheme {
    val scheme = nativeDynamicScheme(settings, dark, dynamicKeyColor)
    val alpha = settings.surfaceAlpha
    fun role(value: Int) = Color(value)
    fun surface(value: Int) = Color(value).copy(alpha = alpha)
    val defaults = if (dark) darkColorScheme() else lightColorScheme()
    val base = settings.backgroundColor.takeIf { settings.background == "color" }
    val schemeColors = defaults.copy(
        primary = role(scheme.primary), onPrimary = role(scheme.onPrimary),
        primaryContainer = role(scheme.primaryContainer), onPrimaryContainer = role(scheme.onPrimaryContainer),
        inversePrimary = role(scheme.inversePrimary),
        secondary = role(scheme.secondary), onSecondary = role(scheme.onSecondary),
        secondaryContainer = role(scheme.secondaryContainer), onSecondaryContainer = role(scheme.onSecondaryContainer),
        tertiary = role(scheme.tertiary), onTertiary = role(scheme.onTertiary),
        tertiaryContainer = role(scheme.tertiaryContainer), onTertiaryContainer = role(scheme.onTertiaryContainer),
        background = role(scheme.background), onBackground = role(scheme.onBackground),
        surface = surface(scheme.surface), onSurface = role(scheme.onSurface),
        surfaceVariant = surface(scheme.surfaceVariant), onSurfaceVariant = role(scheme.onSurfaceVariant),
        surfaceTint = role(scheme.surfaceTint),
        inverseSurface = role(scheme.inverseSurface), inverseOnSurface = role(scheme.inverseOnSurface),
        error = role(scheme.error), onError = role(scheme.onError),
        errorContainer = role(scheme.errorContainer), onErrorContainer = role(scheme.onErrorContainer),
        outline = role(scheme.outline), outlineVariant = role(scheme.outlineVariant), scrim = role(scheme.scrim),
        surfaceBright = surface(scheme.surfaceBright), surfaceDim = surface(scheme.surfaceDim),
        surfaceContainer = surface(scheme.surfaceContainer), surfaceContainerHigh = surface(scheme.surfaceContainerHigh),
        surfaceContainerHighest = surface(scheme.surfaceContainerHighest), surfaceContainerLow = surface(scheme.surfaceContainerLow),
        surfaceContainerLowest = surface(scheme.surfaceContainerLowest),
        primaryFixed = role(scheme.primaryFixed), primaryFixedDim = role(scheme.primaryFixedDim),
        onPrimaryFixed = role(scheme.onPrimaryFixed), onPrimaryFixedVariant = role(scheme.onPrimaryFixedVariant),
        secondaryFixed = role(scheme.secondaryFixed), secondaryFixedDim = role(scheme.secondaryFixedDim),
        onSecondaryFixed = role(scheme.onSecondaryFixed), onSecondaryFixedVariant = role(scheme.onSecondaryFixedVariant),
        tertiaryFixed = role(scheme.tertiaryFixed), tertiaryFixedDim = role(scheme.tertiaryFixedDim),
        onTertiaryFixed = role(scheme.onTertiaryFixed), onTertiaryFixedVariant = role(scheme.onTertiaryFixedVariant),
    )
    return if (base == null) schemeColors else schemeColors.copy(background = nativeColor(base), onBackground = nativeColor(nativeForeground(base)))
}

internal fun nativeTonalRamp(settings: NativeAppearancePreferences, dark: Boolean, dynamicKeyColor: String? = null): List<Int> {
    val scheme = nativeDynamicScheme(settings, dark, dynamicKeyColor)
    return (10..90 step 10).map { scheme.primaryPalette.tone(it) }
}

@Composable
private fun rememberNativeDynamicKeyColor(settings: NativeAppearancePreferences, dark: Boolean): String? {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration, settings.keyColor, dark) {
        if (settings.keyColor.isBlank()) nativeDynamicKeyColor(context, dark) else null
    }
}

@Composable
internal fun rememberNativeColorScheme(settings: NativeAppearancePreferences, dark: Boolean): ColorScheme {
    val dynamic = rememberNativeDynamicKeyColor(settings, dark)
    return remember(settings, dark, dynamic) { nativeColorScheme(settings, dark, dynamic) }
}

internal fun nativeTypography(family: String): Typography {
    val font = when (family) { "serif" -> FontFamily.Serif; "monospace" -> FontFamily.Monospace; else -> FontFamily.SansSerif }
    val t = Typography()
    return Typography(displayLarge = t.displayLarge.copy(fontFamily = font), displayMedium = t.displayMedium.copy(fontFamily = font), displaySmall = t.displaySmall.copy(fontFamily = font),
        headlineLarge = t.headlineLarge.copy(fontFamily = font), headlineMedium = t.headlineMedium.copy(fontFamily = font), headlineSmall = t.headlineSmall.copy(fontFamily = font),
        titleLarge = t.titleLarge.copy(fontFamily = font), titleMedium = t.titleMedium.copy(fontFamily = font), titleSmall = t.titleSmall.copy(fontFamily = font),
        bodyLarge = t.bodyLarge.copy(fontFamily = font), bodyMedium = t.bodyMedium.copy(fontFamily = font), bodySmall = t.bodySmall.copy(fontFamily = font),
        labelLarge = t.labelLarge.copy(fontFamily = font), labelMedium = t.labelMedium.copy(fontFamily = font), labelSmall = t.labelSmall.copy(fontFamily = font))
}

@Composable
internal fun NativeBackdrop(settings: NativeAppearancePreferences, artwork: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val assets = remember(context.filesDir) { NativeBackgroundAssets(File(context.filesDir, "native-backgrounds")) }
    val image = when (settings.background) { "image" -> assets.resolve(settings.image); "artwork" -> artwork; else -> null }
    val base = if (settings.background in setOf("color", "image")) nativeColor(settings.backgroundColor) else MaterialTheme.colorScheme.background
    val blurArtwork = settings.background == "artwork"
    // Pre-31 Modifier.blur silently renders sharp pixels. Coil caches one small blurred
    // bitmap per artwork instead of redoing CPU work during lyric-frame recompositions.
    val imageModel = remember(context, image, blurArtwork) {
        if (image != null && blurArtwork && Build.VERSION.SDK_INT < 31) {
            ImageRequest.Builder(context).data(image)
                .transformations(NativeLegacyBackdropBlur()).build()
        } else image
    }
    Box(modifier.background(base)) {
        if (image != null) AsyncImage(imageModel, null,
            Modifier.fillMaxSize().then(if (blurArtwork && Build.VERSION.SDK_INT >= 31) Modifier.blur(30.dp) else Modifier),
            alpha = settings.influence / 100f,
            contentScale = if (settings.fit == "contain" && settings.background == "image") ContentScale.Fit else ContentScale.Crop)
        if (image != null) Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.background.copy(alpha = 0.74f)))
    }
}

@Composable
internal fun NativeAppearanceSettings(
    settings: NativeAppearancePreferences, dark: Boolean, change: (NativeAppearancePreferences) -> Unit, reset: () -> Unit, notify: (Int) -> Unit,
    theme: String, changeTheme: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var resetConfirm by remember { mutableStateOf(false) }
    var themeDialog by remember { mutableStateOf(false) }
    var styleDialog by remember { mutableStateOf(false) }
    var specDialog by remember { mutableStateOf(false) }
    val current by rememberUpdatedState(settings)
    val assets = remember(context.filesDir) { NativeBackgroundAssets(File(context.filesDir, "native-backgrounds")) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            try {
                val reference = withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openInputStream(uri)).use(assets::import) }
                change(current.copy(image = reference, background = "image"))
            } catch (error: kotlinx.coroutines.CancellationException) { throw error }
            catch (_: Exception) { notify(R.string.native_background_import_failed) }
            finally { importing = false }
        }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("appearance-settings"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            NativeSettingsGroup {
                NativeSettingRow(stringResource(R.string.native_theme), nativeThemeLabel(theme), "settings-theme") { themeDialog = true }
                NativeSettingsDivider()
                NativeSettingsBlock {
                    PreferenceSlider(stringResource(R.string.native_interface_scale), settings.fontScale.toFloat(), 80f..130f, "${settings.fontScale}%", steps = 49) { change(settings.copy(fontScale = it.toInt())) }
                }
                NativeSettingsDivider()
                NativeSettingsBlock {
                    PreferenceChoices(stringResource(R.string.native_interface_font), settings.fontFamily, listOf(
                        "application" to stringResource(R.string.native_font_application), "system" to stringResource(R.string.native_system),
                        "serif" to stringResource(R.string.native_font_serif), "monospace" to stringResource(R.string.native_font_monospace))) { change(settings.copy(fontFamily = it)) }
                }
            }
        }
        item {
            NativeSettingsGroup {
                NativeSettingsBlock {
                    Text(stringResource(R.string.native_key_color), style = MaterialTheme.typography.titleMedium)
                    NativeKeyColorSwatches(settings.keyColor) { change(settings.copy(keyColor = it)) }
                    if (settings.keyColor.isBlank() && Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
                        Text(stringResource(R.string.native_key_color_wallpaper_unsupported),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                NativeSettingsDivider()
                NativeSettingRow(stringResource(R.string.native_color_style), settings.colorStyle, "appearance-color-style") { styleDialog = true }
                NativeSettingsDivider()
                NativeSettingRow(stringResource(R.string.native_color_spec), settings.colorSpec.removePrefix("SPEC_"), "appearance-color-spec") { specDialog = true }
            }
        }
        item { AppearancePreview(settings, dark) }
        item {
            NativeSettingsGroup {
                NativeSettingsBlock {
                    PreferenceChoices(stringResource(R.string.native_background), settings.background, listOf(
                        "default" to stringResource(R.string.native_background_default), "artwork" to stringResource(R.string.native_background_artwork),
                        "color" to stringResource(R.string.native_background_color), "image" to stringResource(R.string.native_background_image))) { change(settings.copy(background = it)) }
                }
                if (settings.background == "color" || settings.background == "image") {
                    NativeSettingsDivider()
                    NativeSettingsBlock {
                        NativeColorControl(stringResource(R.string.native_background_color), settings.backgroundColor, dark, { settings.copy(backgroundColor = it) }) { change(settings.copy(backgroundColor = it)) }
                    }
                }
                if (settings.background == "image") {
                    NativeSettingsDivider()
                    NativeSettingsBlock {
                        NativeOutlinedButton(enabled = !importing, onClick = { picker.launch("image/*") }) { Text(stringResource(if (settings.image.isBlank()) R.string.native_choose_image else R.string.native_replace_image)) }
                        if (importing) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                        else if (settings.image.isNotBlank() && assets.resolve(settings.image) == null)
                            Text(stringResource(R.string.native_background_missing), style = MaterialTheme.typography.bodySmall)
                    }
                    NativeSettingsDivider()
                    NativeSettingsBlock {
                        PreferenceChoices(stringResource(R.string.native_background_fit), settings.fit, listOf("cover" to stringResource(R.string.native_fit_cover), "contain" to stringResource(R.string.native_fit_contain))) { change(settings.copy(fit = it)) }
                    }
                }
                if (settings.background in setOf("image", "artwork")) {
                    NativeSettingsDivider()
                    NativeSettingsBlock {
                        PreferenceSlider(stringResource(R.string.native_background_influence), settings.influence.toFloat(), 0f..100f, "${settings.influence}%") { change(settings.copy(influence = it.toInt())) }
                    }
                }
                NativeSettingsDivider()
                NativeSettingsBlock {
                    PreferenceSlider(stringResource(R.string.native_surface_opacity), settings.opacity.toFloat(), 85f..100f, "${settings.opacity}%") { change(settings.copy(opacity = it.toInt())) }
                }
                NativeSettingsDivider()
                NativeSettingsBlock {
                    PreferenceChoices(stringResource(R.string.native_material), settings.material, listOf("opaque" to stringResource(R.string.native_material_opaque), "translucent" to stringResource(R.string.native_material_translucent))) { change(settings.copy(material = it)) }
                }
            }
        }
        item { NativeOutlinedButton(enabled = !importing, onClick = { resetConfirm = true }) { Text(stringResource(R.string.native_appearance_reset)) } }
    }
    if (resetConfirm) Confirm(stringResource(R.string.native_appearance_reset), { resetConfirm = false }, reset)
    if (themeDialog) NativeChoiceDialog(stringResource(R.string.native_theme), theme,
        listOf("system" to stringResource(R.string.native_system), "light" to stringResource(R.string.native_light), "dark" to stringResource(R.string.native_dark)),
        "theme", { themeDialog = false }, changeTheme)
    if (styleDialog) NativeChoiceDialog(stringResource(R.string.native_color_style), settings.colorStyle,
        nativeColorStyles.map { it to it }, "color-style", { styleDialog = false }) { change(settings.copy(colorStyle = it)) }
    if (specDialog) NativeChoiceDialog(stringResource(R.string.native_color_spec), settings.colorSpec,
        nativeColorSpecs.map { it to it.removePrefix("SPEC_") }, "color-spec", { specDialog = false }) { change(settings.copy(colorSpec = it)) }
}

@Composable
private fun NativeKeyColorSwatches(selected: String, change: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        KeyColorSwatch(selected = selected.isBlank(), description = stringResource(R.string.native_key_color_wallpaper),
            tag = "key-color-wallpaper", onClick = { change("") }) {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(colors.primary, colors.secondary, colors.tertiary))))
            if (selected.isBlank()) Icon(Icons.Default.Check, null, Modifier.size(20.dp), tint = colors.surface)
        }
        nativeKeyColors.forEach { hex ->
            val isSelected = selected.equals(hex, ignoreCase = true)
            KeyColorSwatch(selected = isSelected, description = hex, tag = "key-color-${hex.drop(1)}", onClick = { change(hex) }) {
                Box(Modifier.fillMaxSize().background(nativeColor(hex)))
                if (isSelected) Icon(Icons.Default.Check, null, Modifier.size(20.dp), tint = nativeColor(nativeForeground(hex)))
            }
        }
    }
}

@Composable
private fun KeyColorSwatch(selected: Boolean, description: String, tag: String, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = Color.Transparent,
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.size(48.dp).testTag(tag).semantics { contentDescription = description }) {
        Box(Modifier.padding(3.dp).clip(CircleShape), contentAlignment = Alignment.Center, content = content)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppearancePreview(settings: NativeAppearancePreferences, dark: Boolean) {
    val dynamic = rememberNativeDynamicKeyColor(settings, dark)
    val ramp = remember(settings, dark, dynamic) { nativeTonalRamp(settings, dark, dynamic) }
    MaterialExpressiveTheme(colorScheme = remember(settings, dark, dynamic) { nativeColorScheme(settings, dark, dynamic) }, motionScheme = MotionScheme.expressive(),
        typography = nativeTypography(settings.fontFamily)) {
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.native_preview), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.app_name) + " · 音乐 / Music", style = MaterialTheme.typography.bodyLarge)
                NativeTonalStrip(ramp)
                NativeRoleSwatches()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NativeButton(onClick = {}) { Text(stringResource(R.string.native_play)) }
                    NativeToggleButton(checked = true, onCheckedChange = {}) { Text(stringResource(R.string.native_favorite)) }
                }
            }
        }
    }
}

/** Tonal ramp (tones 10-90) of the Monet primary palette. */
@Composable
private fun NativeTonalStrip(tones: List<Int>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)) {
        tones.forEach { tone -> Box(Modifier.weight(1f).height(22.dp).background(Color(tone))) }
    }
}

@Composable
private fun NativeRoleSwatches(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val roles = listOf(
        colors.primary to colors.onPrimary, colors.primaryContainer to colors.onPrimaryContainer,
        colors.secondary to colors.onSecondary, colors.secondaryContainer to colors.onSecondaryContainer,
        colors.tertiary to colors.onTertiary, colors.tertiaryContainer to colors.onTertiaryContainer,
    )
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        roles.forEach { (container, content) ->
            Box(Modifier.weight(1f).height(40.dp).clip(MaterialTheme.shapes.small).background(container),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(content))
            }
        }
    }
}

@Composable
private fun NativeColorControl(title: String, color: String, dark: Boolean, preview: (String) -> NativeAppearancePreferences, change: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    NativeOutlinedButton(onClick = { editing = true }) {
        Box(Modifier.size(20.dp).clip(MaterialTheme.shapes.extraSmall).background(nativeColor(color))); Spacer(Modifier.width(8.dp)); Text("$title · $color")
    }
    if (editing) {
        var draft by remember(color) { mutableStateOf(color) }
        val valid = validNativeHex(draft)
        NativeAlertDialog(onDismissRequest = { editing = false }, title = { Text(title) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(draft, { draft = it.take(16) }, singleLine = true, label = { Text("#RRGGBB") }, isError = !valid)
                if (valid) AppearancePreview(preview(nativeHex(draft)), dark)
            }
        }, confirmButton = { NativeTextButton(enabled = valid, onClick = { change(nativeHex(draft)); editing = false }) { Text(stringResource(R.string.native_confirm)) } },
            dismissButton = { NativeTextButton(onClick = { editing = false }) { Text(stringResource(R.string.native_cancel)) } })
    }
}

