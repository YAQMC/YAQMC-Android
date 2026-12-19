package org.yaqmc.android.nativeui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TemporaryFolder

/** Isolated presentation and app-private files; no provider calls or playback commands. */
@UnstableApi
class NativePersonalizationUiTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    private val files = TemporaryFolder()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(NativeDevicePreferences(ComponentActivity::class.java)).around(files).around(compose)

    private fun activeLyricText(): String = compose.onNodeWithTag("lyrics-surface").fetchSemanticsNode()
        .config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ")

    @Test fun amllLyricsPaintVisibleInkAndBlurChangesInactiveLines() {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 31)
        val blurred = mutableStateOf(false)
        val clock = mutableLongStateOf(500L)
        val document = Lyrics("amll-blur", lines = listOf(
            LyricLine(0, 1000, "First lyric"),
            LyricLine(1000, 2000, "Second lyric"),
            LyricLine(2000, 3000, "Third lyric")))
        compose.setContent { MaterialTheme(colorScheme = lightColorScheme()) {
            LyricList(document, clock, NativeLyricPreferences(blur = blurred.value, spring = false), {},
                Modifier.fillMaxWidth().height(420.dp), playing = false)
        } }
        compose.waitUntil(5000) { activeLyricText() == "First lyric" }
        val surface = compose.onNodeWithTag("lyrics-surface")
        val sharp = surface.captureToImage().toPixelMap()
        compose.runOnIdle { blurred.value = true }
        compose.waitForIdle()
        val soft = surface.captureToImage().toPixelMap()
        var visible = 0
        var changed = 0
        for (y in 0 until soft.height) for (x in 0 until soft.width) {
            if (soft[x, y].alpha > 0.05f) visible++
            if (soft[x, y] != sharp[x, y]) changed++
        }
        assertTrue("Lyrics must paint visible ink", visible > 20)
        assertTrue("Enabling blur must change inactive lyric pixels", changed > 20)
    }

    @Test fun openingLyricsMidTrackShowsCurrentLine() {
        val clock = mutableLongStateOf(50000L)
        val document = Lyrics("initial", lines = List(24) { index ->
            LyricLine(index * 5000L, (index + 1) * 5000L, "Initial line $index")
        })
        compose.setContent { MaterialTheme {
            LyricList(document, clock, NativeLyricPreferences(blur = false, spring = false), {},
                Modifier.fillMaxWidth().height(420.dp), playing = false)
        } }
        compose.waitUntil(5000) { activeLyricText() == "Initial line 10" }
        compose.onNodeWithTag("lyrics-surface").assertIsDisplayed()
    }

    @Test fun timingVisibilityAndSeekingUseOneDocumentAndPreserveWordText() {
        val clock = mutableLongStateOf(1500)
        val document = mutableStateOf(Lyrics("one", 300, listOf(
            LyricLine(1000, 2200, "你好，🎵你好", "Hello", "ni hao", listOf(LyricWord(1000, 2000, "你好"), LyricWord(2000, 2100, "🎵"), LyricWord(2100, 2200, "你好"))),
            LyricLine(3000, 4000, "Goodnight", "晚安", "goodnight"),
        )))
        val settings = NativeLyricPreferences(translation = "hide", timingOffsetMs = 500, blur = false)
        val converted = document.value.amllLines(settings)
        assertEquals("", converted[0].translatedLyric)
        assertEquals("ni hao", converted[0].romanLyric)
        assertEquals("你好，🎵你好", converted[0].text)
        assertEquals(listOf("你好，", "🎵", "你好"), converted[0].words.map { it.text })
        val seeks = mutableListOf<Long>()
        compose.setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Color.Red)) {
            LyricList(document.value, clock, settings, seeks::add,
                Modifier.fillMaxWidth().height(420.dp).padding(top = 24.dp), playing = false)
        } }
        compose.waitUntil(5000) { activeLyricText() == "你好，🎵你好" }
        val pixels = compose.onNodeWithTag("lyrics-surface").captureToImage().toPixelMap()
        var filledPixels = 0
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val pixel = pixels[x, y]
            if (pixel.red > 0.8f && pixel.green < 0.2f && pixel.blue < 0.2f && pixel.alpha > 0.5f) filledPixels++
        }
        assertTrue("Word highlighting must paint visible ink", filledPixels > 5)
        compose.onNodeWithTag("lyrics-surface").performTouchInput { click(Offset(centerX, height * 0.35f)) }
        compose.waitUntil(5000) { seeks == listOf(800L) }
        compose.runOnIdle { clock.longValue = 2800 }
        compose.waitUntil(5000) { activeLyricText() == "Goodnight" }
        compose.runOnIdle { document.value = Lyrics("two", -200, listOf(LyricLine(2000, 5000, "Different song"))) }
        compose.waitUntil(5000) { activeLyricText() == "Different song" }
        compose.onNodeWithTag("lyrics-surface").performTouchInput { click(Offset(centerX, height * 0.35f)) }
        compose.waitUntil(5000) { seeks.last() == 1300L }
        compose.runOnIdle {
            document.value = Lyrics("long", lines = List(24) { index -> LyricLine(index * 5000L, (index + 1) * 5000L, "Timed line $index") })
            clock.longValue = 50000
        }
        compose.waitUntil(5000) { activeLyricText() == "Timed line 10" }
    }

    @Test fun choosingMonetKeyColorAndStylePersistsOnlyAppearance() {
        val store = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("native-ui", 0))
        store.setAppearance(NativeAppearancePreferences())
        store.setLyrics(NativeLyricPreferences(timingOffsetMs = 350))
        val localized = compose.activity.withNativeLanguage(NativePreferences(language = "en-US"))
        compose.setContent {
            CompositionLocalProvider(LocalContext provides localized, LocalNativeContext provides localized, LocalConfiguration provides localized.resources.configuration,
                LocalActivityResultRegistryOwner provides compose.activity) {
            val state by store.state.collectAsState()
            MaterialTheme { NativeAppearanceSettings(state.appearance, false, store::setAppearance, { store.setAppearance(NativeAppearancePreferences()) }, {}, state.theme, store::setTheme) }
            }
        }
        compose.onNodeWithTag("appearance-settings").performScrollToNode(hasTestTag("key-color-2196F3"))
        compose.onNodeWithTag("key-color-2196F3").performClick()
        compose.runOnIdle { assertEquals("#2196F3", store.state.value.appearance.keyColor) }
        compose.onNodeWithTag("appearance-settings").performScrollToNode(hasTestTag("appearance-color-style"))
        compose.onNodeWithTag("appearance-color-style").performClick()
        compose.onNodeWithTag("color-style-Vibrant").performClick()
        compose.runOnIdle {
            val restarted = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("native-ui", 0)).state.value
            assertEquals("#2196F3", restarted.appearance.keyColor)
            assertEquals("Vibrant", restarted.appearance.colorStyle)
            assertEquals(350L, restarted.lyrics.timingOffsetMs)
        }
    }

    @Test fun importedImageIsAnIndependentBoundedCopyAndInvalidReplacementLeavesItUsable() {
        val store = NativeBackgroundAssets(files.newFolder("backgrounds"))
        val bitmap = Bitmap.createBitmap(4096, 128, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        val bytes = ByteArrayOutputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out); out.toByteArray() }
        bitmap.recycle()
        val reference = ByteArrayInputStream(bytes).use(store::import)
        val image = requireNotNull(store.resolve(reference))
        val before = image.readBytes()
        val decoded = BitmapFactory.decodeFile(image.absolutePath)!!
        assertTrue(decoded.width <= 2048)
        assertTrue(decoded.height <= 2048)
        assertEquals(android.graphics.Color.RED, decoded.getPixel(0, 0))
        decoded.recycle()
        try { ByteArrayInputStream("not an image".toByteArray()).use(store::import); fail("Invalid input must fail") }
        catch (_: IllegalArgumentException) { /* The existing copied asset remains usable. */ }
        assertArrayEquals(before, image.readBytes())
        assertEquals(image, NativeBackgroundAssets(image.parentFile!!).resolve(reference))
        assertFalse(image.parentFile!!.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
    }

    @Test fun presetChooserPreviewAndCopyRemainOfflineAndSurviveRestart() {
        val store = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("native-ui", 0))
        store.setLyrics(NativeLyricPreferences(timingOffsetMs = 275, translation = "hide"))
        val localized = compose.activity.withNativeLanguage(NativePreferences(language = "en-US"))
        compose.setContent {
            CompositionLocalProvider(LocalContext provides localized, LocalNativeContext provides localized,
                LocalConfiguration provides localized.resources.configuration) {
                val state by store.state.collectAsState()
                MaterialTheme { NativeLyricPresets(state.lyricPresets, store::setLyricPresets) }
            }
        }
        compose.onNodeWithTag("preset-builtin.immersive").performClick()
        compose.onNodeWithTag("lyric-preset-preview").assertIsDisplayed()
        compose.runOnIdle { assertEquals("immersive", store.state.value.lyricPresets.current().layout) }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-duplicate"))
        compose.onNodeWithTag("preset-duplicate").performClick()
        compose.runOnIdle {
            assertTrue(store.state.value.lyricPresets.selectedId.startsWith("custom."))
            assertEquals("immersive", store.state.value.lyricPresets.current().layout)
        }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-delete"))
        compose.onNodeWithTag("preset-delete").performClick()
        compose.onNodeWithTag("preset-cancel-delete").performClick()
        compose.runOnIdle { assertEquals(1, store.state.value.lyricPresets.custom.size) }
        compose.onNodeWithTag("preset-delete").performClick()
        compose.onNodeWithTag("preset-confirm-delete").performClick()
        compose.runOnIdle {
            val restarted = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("native-ui", 0)).state.value
            assertEquals("builtin.classic", restarted.lyricPresets.selectedId)
            assertTrue(restarted.lyricPresets.custom.isEmpty())
            assertEquals(275L, restarted.lyrics.timingOffsetMs)
            assertEquals("hide", restarted.lyrics.translation)
        }
    }

    @Test fun artworkResizeHandleSupportsDraftUndoCancelAndSavedRestart() {
        val store = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("native-ui", 0))
        store.setLyricPresets(NativeLyricPresetPreferences())
        val localized = compose.activity.withNativeLanguage(NativePreferences(language = "en-US"))
        compose.setContent {
            CompositionLocalProvider(LocalContext provides localized, LocalNativeContext provides localized,
                LocalConfiguration provides localized.resources.configuration) {
                val state by store.state.collectAsState()
                MaterialTheme { NativeLyricPresets(state.lyricPresets, store::setLyricPresets) }
            }
        }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-artwork-resize"))
        compose.onNodeWithTag("preset-artwork-resize").performTouchInput {
            swipe(start = center, end = center.copy(x = center.x + 95f), durationMillis = 350)
        }
        compose.runOnIdle { assertEquals(1f, store.state.value.lyricPresets.current().artworkScale) }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-cancel"))
        compose.onNodeWithTag("preset-cancel").assertIsEnabled().performClick()
        compose.onNodeWithTag("preset-save").assertIsNotEnabled()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-artwork-resize"))
        compose.onNodeWithTag("preset-artwork-resize").performTouchInput {
            swipe(start = center, end = center.copy(x = center.x + 95f), durationMillis = 350)
        }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-undo"))
        compose.onNodeWithTag("preset-undo").assertIsEnabled().performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-save"))
        compose.onNodeWithTag("preset-save").assertIsNotEnabled()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-redo"))
        compose.onNodeWithTag("preset-redo").assertIsEnabled().performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-save"))
        compose.onNodeWithTag("preset-save").assertIsEnabled().performClick()
        compose.runOnIdle {
            val persisted = NativePreferenceStore(InstrumentationRegistry.getInstrumentation()
                .targetContext.getSharedPreferences("native-ui", 0)).state.value.lyricPresets
            assertTrue(persisted.current().artworkScale > 1f)
            assertEquals("classic", persisted.current().layout)
        }
    }

    @Test fun layerVisibilityIsPreviewOnlyUntilSaveAndSurvivesRestart() {
        val store = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("native-ui", 0))
        store.setLyricPresets(NativeLyricPresetPreferences())
        val localized = compose.activity.withNativeLanguage(NativePreferences(language = "en-US"))
        compose.setContent {
            CompositionLocalProvider(LocalContext provides localized, LocalNativeContext provides localized,
                LocalConfiguration provides localized.resources.configuration) {
                val state by store.state.collectAsState()
                MaterialTheme { NativeLyricPresets(state.lyricPresets, store::setLyricPresets) }
            }
        }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-artwork-visible"))
        compose.onNodeWithTag("preset-artwork-visible").assertTextEquals("Show album artwork").assertIsOn()
        compose.onNodeWithText("Show album artwork").performClick()
        compose.onNodeWithTag("preset-artwork-visible").assertIsOff()
        compose.runOnIdle { assertTrue(store.state.value.lyricPresets.current().showArtwork) }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("lyric-preset-preview"))
        compose.onNodeWithTag("preset-artwork-preview").assertDoesNotExist()
        compose.onNodeWithText("Hear Together").assertExists()

        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-undo"))
        compose.onNodeWithTag("preset-undo").performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("lyric-preset-preview"))
        compose.onNodeWithTag("preset-artwork-preview").assertExists()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-redo"))
        compose.onNodeWithTag("preset-redo").performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-save"))
        compose.onNodeWithTag("preset-save").performClick()
        compose.runOnIdle {
            val restarted = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("native-ui", 0)).state.value.lyricPresets
            assertFalse(restarted.current().showArtwork)
            assertTrue(restarted.current().showMetadata)
        }

        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-metadata-visible"))
        compose.onNodeWithTag("preset-metadata-visible").assertTextEquals("Show song information").assertIsOn()
        compose.onNodeWithTag("preset-metadata-visible").performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("lyric-preset-preview"))
        compose.onNodeWithText("Hear Together").assertDoesNotExist()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-cancel"))
        compose.onNodeWithTag("preset-cancel").performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("lyric-preset-preview"))
        compose.onNodeWithText("Hear Together").assertExists()
        compose.runOnIdle { assertTrue(store.state.value.lyricPresets.current().showMetadata) }
    }

    @Test fun headerOrderChangesOnlyOnSaveAndSurvivesPreferenceReload() {
        val store = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("native-ui", 0))
        store.setLyricPresets(NativeLyricPresetPreferences())
        val localized = compose.activity.withNativeLanguage(NativePreferences(language = "en-US"))
        compose.setContent {
            CompositionLocalProvider(LocalContext provides localized, LocalNativeContext provides localized,
                LocalConfiguration provides localized.resources.configuration) {
                val state by store.state.collectAsState()
                MaterialTheme { NativeLyricPresets(state.lyricPresets, store::setLyricPresets) }
            }
        }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-metadata-first"))
        compose.onNodeWithText("Song information above artwork").assertIsOff().performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-cancel"))
        compose.onNodeWithTag("preset-cancel").performClick()
        compose.runOnIdle { assertFalse(store.state.value.lyricPresets.current().metadataFirst) }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-metadata-first"))
        compose.onNodeWithTag("preset-metadata-first").assertIsOff().performClick()
        compose.runOnIdle { assertFalse(store.state.value.lyricPresets.current().metadataFirst) }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("lyric-preset-preview"))
        val info = compose.onNodeWithTag("preset-metadata-preview").fetchSemanticsNode().boundsInRoot
        val cover = compose.onNodeWithTag("preset-artwork-preview").fetchSemanticsNode().boundsInRoot
        assertTrue(info.bottom <= cover.top + 1f)
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-undo"))
        compose.onNodeWithTag("preset-undo").performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-save"))
        compose.onNodeWithTag("preset-save").assertIsNotEnabled()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-redo"))
        compose.onNodeWithTag("preset-redo").performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-save"))
        compose.onNodeWithTag("preset-save").performClick()
        compose.runOnIdle {
            val reloaded = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext
                .getSharedPreferences("native-ui", 0)).state.value.lyricPresets
            assertTrue(reloaded.current().metadataFirst)
        }
    }

    @Test fun draggableWidescreenPreviewIsUndoableAndPersistsOnlyAfterSaving() {
        val store = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("native-ui", 0))
        store.setLyricPresets(NativeLyricPresetPreferences())
        val localized = compose.activity.withNativeLanguage(NativePreferences(language = "en-US"))
        compose.setContent {
            CompositionLocalProvider(LocalContext provides localized, LocalNativeContext provides localized,
                LocalConfiguration provides localized.resources.configuration) {
                val state by store.state.collectAsState()
                MaterialTheme { NativeLyricPresets(state.lyricPresets, store::setLyricPresets) }
            }
        }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-preview-wide"))
        compose.onNodeWithTag("preset-preview-wide").performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-divider-handle"))
        compose.onNodeWithTag("preset-divider-handle").performTouchInput {
            swipe(start = center, end = center.copy(x = center.x - 95f), durationMillis = 350)
        }
        // Dragging changes a local draft, not the preference store or playback state.
        compose.runOnIdle {
            assertEquals(0.55f, store.state.value.lyricPresets.current().lyricsFraction)
        }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-undo"))
        compose.onNodeWithTag("preset-undo").assertIsEnabled().performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-save"))
        compose.onNodeWithTag("preset-save").assertIsNotEnabled()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-redo"))
        compose.onNodeWithTag("preset-redo").assertIsEnabled().performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-save"))
        compose.onNodeWithTag("preset-save").assertIsEnabled().performClick()
        compose.runOnIdle {
            val persisted = NativePreferenceStore(
                InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("native-ui", 0)
            ).state.value.lyricPresets
            assertTrue(persisted.current().lyricsFraction > 0.55f)
            assertEquals("classic", persisted.current().layout)
        }
    }

    @Test fun independentLayerMovesAreDraftOnlyAndPersistAfterUndoRedoAndSave() {
        val store = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("native-ui", 0))
        store.setLyricPresets(NativeLyricPresetPreferences())
        val localized = compose.activity.withNativeLanguage(NativePreferences(language = "en-US"))
        compose.setContent {
            CompositionLocalProvider(LocalContext provides localized, LocalNativeContext provides localized,
                LocalConfiguration provides localized.resources.configuration) {
                val state by store.state.collectAsState()
                MaterialTheme { NativeLyricPresets(state.lyricPresets, store::setLyricPresets) }
            }
        }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-artwork-move"))
        compose.onNodeWithTag("preset-artwork-move").performTouchInput {
            swipe(start = center, end = center.copy(x = center.x + 42f, y = center.y + 22f), durationMillis = 350)
        }
        compose.runOnIdle {
            assertEquals(0f, store.state.value.lyricPresets.current().artworkOffsetX)
            assertEquals(0f, store.state.value.lyricPresets.current().metadataOffsetX)
        }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-cancel"))
        compose.onNodeWithTag("preset-cancel").assertIsEnabled().performClick()
        compose.onNodeWithTag("preset-save").assertIsNotEnabled()

        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-metadata-move"))
        compose.onNodeWithTag("preset-metadata-move").performTouchInput {
            swipe(start = center, end = center.copy(x = center.x - 38f, y = center.y - 24f), durationMillis = 350)
        }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-undo"))
        compose.onNodeWithTag("preset-undo").assertIsEnabled().performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-save"))
        compose.onNodeWithTag("preset-save").assertIsNotEnabled()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-redo"))
        compose.onNodeWithTag("preset-redo").assertIsEnabled().performClick()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-save"))
        compose.onNodeWithTag("preset-save").assertIsEnabled().performClick()
        compose.runOnIdle {
            val persisted = NativePreferenceStore(InstrumentationRegistry.getInstrumentation()
                .targetContext.getSharedPreferences("native-ui", 0)).state.value.lyricPresets.current()
            assertTrue(persisted.metadataOffsetX < 0f)
            assertTrue(persisted.metadataOffsetY < 0f)
            assertEquals(0f, persisted.artworkOffsetX)
            assertEquals(0f, persisted.artworkOffsetY)
        }
    }

    @Test fun lyricGestureAndTransportLockAreIsolatedUntilSavedAndSurviveRestart() {
        val store = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences("native-ui", 0))
        store.setLyricPresets(NativeLyricPresetPreferences())
        val localized = compose.activity.withNativeLanguage(NativePreferences(language = "en-US"))
        compose.setContent {
            CompositionLocalProvider(LocalContext provides localized, LocalNativeContext provides localized,
                LocalConfiguration provides localized.resources.configuration) {
                val state by store.state.collectAsState()
                MaterialTheme { NativeLyricPresets(state.lyricPresets, store::setLyricPresets) }
            }
        }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-lyrics-move"))
        // Clear touch slop and the center snap threshold at every emulator density.
        val dragDistance = with(compose.density) { 32.dp.toPx() }
        compose.onNodeWithTag("preset-lyrics-move").performTouchInput {
            swipe(start = center, end = center.copy(x = center.x + dragDistance, y = center.y - dragDistance),
                durationMillis = 300)
        }
        compose.runOnIdle { assertEquals(0f, store.state.value.lyricPresets.current().lyricsOffsetX) }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-transport-locked"))
        compose.onNodeWithTag("preset-transport-locked").performClick()
        compose.runOnIdle { assertFalse(store.state.value.lyricPresets.current().transportLocked) }
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("lyric-preset-preview"))
        compose.onNodeWithTag("preset-transport-move").assertDoesNotExist()
        compose.onNodeWithTag("lyric-presets").performScrollToNode(hasTestTag("preset-save"))
        compose.onNodeWithTag("preset-save").assertIsEnabled().performClick()
        compose.runOnIdle {
            val saved = NativePreferenceStore(InstrumentationRegistry.getInstrumentation().targetContext
                .getSharedPreferences("native-ui", 0)).state.value.lyricPresets.current()
            assertTrue(saved.lyricsOffsetX > 0f)
            assertTrue(saved.lyricsOffsetY < 0f)
            assertTrue(saved.transportLocked)
            assertEquals(1f, saved.transportScale)
        }
    }
}
