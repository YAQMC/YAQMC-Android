package org.yaqmc.android.nativeui

import androidx.compose.ui.graphics.Color
import java.io.File
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeAppearanceTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun monetKeyColorStyleAndSpecNormalizeAndSurviveRestart() {
        val defaults = NativeAppearancePreferences()
        assertEquals("", defaults.keyColor)
        assertEquals("TonalSpot", defaults.colorStyle)
        assertEquals("SPEC_2025", defaults.colorSpec)
        val custom = defaults.copy(keyColor = "#abc", colorStyle = "Vibrant", colorSpec = "SPEC_2021", fontFamily = "serif", fontScale = 125).normalized()
        assertEquals("#AABBCC", custom.keyColor)
        assertEquals("Vibrant", custom.colorStyle)
        assertEquals("SPEC_2021", custom.colorSpec)
        assertEquals(custom, NativeAppearancePreferences.decode(custom.json()))
    }

    @Test fun legacyPalettesMigrateToMonetKeyColors() {
        val ocean = """{"version":1,"palette":"ocean","primary":"#4C9FE8","secondary":"#64C8C0","fontScale":120}"""
        val migrated = NativeAppearancePreferences.decode(ocean)
        assertEquals("#4C9FE8", migrated.keyColor)
        assertEquals(120, migrated.fontScale)
        assertEquals("", NativeAppearancePreferences.decode("""{"version":1,"palette":"default","primary":"#A8C95E"}""").keyColor)
    }

    @Test fun malformedAndOldAppearanceValuesUseSafeDefaults() {
        assertEquals(NativeAppearancePreferences(), NativeAppearancePreferences.decode("broken"))
        assertEquals(NativeAppearancePreferences(), NativeAppearancePreferences.decode(null))
        val value = NativeAppearancePreferences(keyColor = "script", colorStyle = "unknown", colorSpec = "SPEC_9999",
            fontScale = 900, fontFamily = "unknown", background = "script", image = "../private.db", fit = "stretch",
            opacity = -9, influence = 400, material = "glass").normalized()
        assertEquals("", value.keyColor)
        assertEquals("TonalSpot", value.colorStyle)
        assertEquals("SPEC_2025", value.colorSpec)
        assertEquals(130, value.fontScale)
        assertEquals("application", value.fontFamily)
        assertEquals("default", value.background)
        assertEquals("", value.image)
        assertEquals("cover", value.fit)
        assertEquals(85, value.opacity)
        assertEquals(100, value.influence)
        assertEquals("opaque", value.material)
    }

    @Test fun dynamicKeyColorSeedsMonetWhenKeyColorFollowsWallpaper() {
        val settings = NativeAppearancePreferences()
        val dynamic = "#4C9FE8"
        for (dark in listOf(false, true)) {
            assertEquals(nativeColorScheme(settings.copy(keyColor = dynamic), dark).primary,
                nativeColorScheme(settings, dark, dynamic).primary)
            assertEquals(nativeColorScheme(settings.copy(keyColor = nativeFallbackKeyColor), dark).primary,
                nativeColorScheme(settings, dark, null).primary)
        }
        // A chosen key color takes priority over the wallpaper seed.
        assertNotEquals(nativeColorScheme(settings.copy(keyColor = "#F44336"), false, dynamic).primary,
            nativeColorScheme(settings, false, dynamic).primary)
    }

    @Test fun monetSchemesKeepRoleContrastAcrossStylesAndSpecs() {
        for (style in nativeColorStyles) for (spec in nativeColorSpecs) for (dark in listOf(false, true)) {
            val scheme = nativeColorScheme(NativeAppearancePreferences(keyColor = "#4C9FE8", colorStyle = style, colorSpec = spec), dark)
            val label = "$style/$spec/$dark"
            assertTrue("$label primary", nativeContrast(scheme.primary.hex(), scheme.surface.hex()) >= 4.5)
            assertTrue("$label onPrimary", nativeContrast(scheme.onPrimary.hex(), scheme.primary.hex()) >= 4.5)
            assertTrue("$label onSurface", nativeContrast(scheme.onSurface.hex(), scheme.surface.hex()) >= 4.5)
            assertTrue("$label onPrimaryContainer", nativeContrast(scheme.onPrimaryContainer.hex(), scheme.primaryContainer.hex()) >= 4.5)
            assertTrue("$label surface containers", scheme.surfaceContainerLowest != scheme.surfaceContainerHighest)
        }
    }

    @Test fun tonalRampMatchesPrimaryPaletteTones() {
        val tones = nativeTonalRamp(NativeAppearancePreferences(keyColor = "#4C9FE8"), false)
        assertEquals(9, tones.size)
        assertEquals((tones[0] and 0xFFFFFF) < (tones.last() and 0xFFFFFF), true)
        assertEquals(nativeDynamicScheme(NativeAppearancePreferences(keyColor = "#4C9FE8"), false).primaryPalette.tone(40).toLong(), tones[3].toLong())
    }

    private fun Color.hex() = "#" + listOf(red, green, blue).joinToString("") {
        (it * 255).roundToInt().coerceIn(0, 255).toString(16).padStart(2, '0').uppercase()
    }

    @Test fun imageReferencesOnlyResolveManagedFilesAndMissingImagesStayMissing() {
        val root = temporary.newFolder("native-backgrounds")
        val store = NativeBackgroundAssets(root)
        val reference = "background-01234567-89ab-cdef-0123-456789abcdef.png"
        assertNull(store.resolve(reference))
        val image = File(root, reference).apply { writeText("owned image") }
        assertEquals(image, store.resolve(reference))
        assertNull(store.resolve("../$reference"))
        assertNull(store.resolve(image.absolutePath))
        assertNull(store.resolve("content://provider/picture"))
        assertNull(store.resolve("file:///private.db"))
    }

    @Test fun opacityAndMaterialStayWithinTheOldAndroidLimits() {
        assertEquals(0.96f, NativeAppearancePreferences().surfaceAlpha)
        assertEquals(0.78f, NativeAppearancePreferences(opacity = 85, material = "translucent").surfaceAlpha, 0.0001f)
        assertEquals(1f, NativeAppearancePreferences(opacity = 100).surfaceAlpha)
    }
}
