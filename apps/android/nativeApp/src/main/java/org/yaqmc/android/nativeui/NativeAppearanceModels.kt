package org.yaqmc.android.nativeui

import java.util.Locale
import org.json.JSONObject
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Monet key color swatches mirroring KernelSU's keyColorOptions. An empty key color means
 * "follow the wallpaper": the platform's dynamic color scheme supplies the seed.
 */
internal val nativeKeyColors = listOf(
    "#F44336", "#E91E63", "#9C27B0", "#673AB7", "#3F51B5", "#2196F3", "#00BCD4", "#009688",
    "#4FAF50", "#FFEB3B", "#FFC107", "#FF9800", "#795548", "#607D8F", "#FF9CA8",
)

/** Material color scheme styles provided by material-color-utilities, as KernelSU exposes them. */
internal val nativeColorStyles = listOf(
    "TonalSpot", "Neutral", "Vibrant", "Expressive", "Rainbow", "FruitSalad", "Monochrome", "Fidelity", "Content",
)
internal val nativeColorSpecs = listOf("SPEC_2021", "SPEC_2025")

internal fun nativeColorStyleLabel(style: String): String = when (style) {
    "TonalSpot" -> "Tonal Spot"
    "FruitSalad" -> "Fruit Salad"
    else -> style
}
internal const val nativeDefaultColorStyle = "TonalSpot"
internal const val nativeDefaultColorSpec = "SPEC_2025"
internal const val nativeFallbackKeyColor = "#A8C95E"

internal fun validNativeHex(value: String) = Regex("#?(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})").matches(value.trim())
internal fun nativeHex(value: String, fallback: String = "#A8C95E"): String {
    if (!validNativeHex(value)) return fallback
    val hex = value.trim().removePrefix("#")
    return "#" + (if (hex.length == 3) hex.flatMap { listOf(it, it) }.joinToString("") else hex).uppercase(Locale.ROOT)
}

private fun rgb(value: String): List<Int> = nativeHex(value).drop(1).chunked(2).map { it.toInt(16) }
internal fun nativeContrast(first: String, second: String): Double {
    fun luminance(hex: String): Double = rgb(hex).map { channel ->
        val s = channel / 255.0
        if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }.let { it[0] * 0.2126 + it[1] * 0.7152 + it[2] * 0.0722 }
    val a = luminance(first); val b = luminance(second)
    return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
}
internal fun nativeForeground(background: String): String {
    val softBlack = nativeContrast(background, "#11130F")
    val white = nativeContrast(background, "#FFFFFF")
    return if (softBlack >= white && softBlack >= 4.5) "#11130F" else if (white >= 4.5) "#FFFFFF" else "#000000"
}

internal data class NativeAppearancePreferences(
    /** Empty follows the wallpaper; otherwise a #RRGGBB Monet key color used as the scheme seed. */
    val keyColor: String = "",
    val colorStyle: String = nativeDefaultColorStyle,
    val colorSpec: String = nativeDefaultColorSpec,
    val fontScale: Int = 100, val fontFamily: String = "application",
    val background: String = "default", val backgroundColor: String = "#20231C", val image: String = "",
    val fit: String = "cover", val influence: Int = 38, val opacity: Int = 96, val material: String = "opaque",
) {
    fun normalized() = copy(
        keyColor = if (keyColor.isBlank() || !validNativeHex(keyColor)) "" else nativeHex(keyColor),
        colorStyle = colorStyle.takeIf { it in nativeColorStyles } ?: nativeDefaultColorStyle,
        colorSpec = colorSpec.takeIf { it in nativeColorSpecs } ?: nativeDefaultColorSpec,
        fontScale = fontScale.coerceIn(80, 130), fontFamily = fontFamily.takeIf { it in setOf("application", "system", "serif", "monospace") } ?: "application",
        background = background.takeIf { it in setOf("default", "artwork", "color", "image") } ?: "default",
        backgroundColor = nativeHex(backgroundColor, "#20231C"), image = image.takeIf { NativeBackgroundAssets.validReference(it) } ?: "",
        fit = fit.takeIf { it in setOf("cover", "contain") } ?: "cover", influence = influence.coerceIn(0, 100),
        opacity = opacity.coerceIn(85, 100), material = material.takeIf { it in setOf("opaque", "translucent") } ?: "opaque",
    )
    val surfaceAlpha: Float get() = (opacity / 100f - if (material == "translucent") 0.07f else 0f).coerceIn(0.78f, 1f)
    fun json(): String = JSONObject().put("version", 2).put("keyColor", keyColor).put("colorStyle", colorStyle).put("colorSpec", colorSpec)
        .put("fontScale", fontScale).put("fontFamily", fontFamily).put("background", background).put("backgroundColor", backgroundColor)
        .put("image", image).put("fit", fit).put("influence", influence).put("opacity", opacity).put("material", material).toString()

    companion object {
        fun decode(source: String?): NativeAppearancePreferences = runCatching {
            val v = JSONObject(source ?: "{}")
            // Older builds stored fixed palettes; keep their primary as a Monet key color, while the
            // default/monet palettes simply migrate to the wallpaper-following Monet default.
            val legacyPalette = v.text("palette", "")
            val keyColor = if (v.has("keyColor")) v.text("keyColor")
                else if (legacyPalette !in setOf("", "default", "monet")) v.text("primary") else ""
            NativeAppearancePreferences(keyColor, v.text("colorStyle", nativeDefaultColorStyle), v.text("colorSpec", nativeDefaultColorSpec),
                v.optInt("fontScale", 100), v.text("fontFamily", "application"), v.text("background", "default"), v.text("backgroundColor", "#20231C"),
                v.text("image"), v.text("fit", "cover"), v.optInt("influence", 38), v.optInt("opacity", 96), v.text("material", "opaque")).normalized()
        }.getOrDefault(NativeAppearancePreferences())
    }
}
