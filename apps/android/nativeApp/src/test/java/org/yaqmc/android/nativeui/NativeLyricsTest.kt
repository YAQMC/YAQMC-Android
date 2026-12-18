package org.yaqmc.android.nativeui

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NativeLyricsTest {
    @Test fun wordSynchronizationComesFromTheDocumentMode() {
        assertTrue(NativeModels.lyrics(JSONObject("""{"syncMode":"word"}""")).wordSynchronized)
        assertFalse(NativeModels.lyrics(JSONObject("""{"syncMode":"line"}""")).wordSynchronized)
        assertFalse(NativeModels.lyrics(JSONObject("""{"syncMode":"unsynchronized"}""")).wordSynchronized)
    }

    @Test fun userAdjustmentAndFileOffsetAreInverseWhenSeeking() {
        for (documentOffset in listOf(-500L, 0L, 800L)) for (userOffset in listOf(-1000L, 0L, 1000L)) {
            val lyrics = Lyrics("song", documentOffset, listOf(LyricLine(5000, 6000, "line")))
            val seek = lyrics.seekPosition(0, userOffset)!!
            assertEquals(5000, lyrics.time(seek, userOffset))
            assertEquals(0, lyrics.activeIndex(seek, userOffset))
            assertEquals(-1, lyrics.activeIndex(seek - 1, userOffset))
        }
        assertEquals(0L, Lyrics(lines = listOf(LyricLine(50, 100, "short"))).seekPosition(0, 100))
    }

    @Test fun missingEndsUseNextTimedLineWithoutTimingPlainText() {
        val lyrics = Lyrics(lines = listOf(LyricLine(100, null, "a"), LyricLine(null, null, "credits"), LyricLine(500, null, "b")))
        assertEquals(0, lyrics.activeIndex(499))
        assertEquals(2, lyrics.activeIndex(500))
        assertEquals(2, lyrics.activeIndex(100000))
        assertNull(lyrics.seekPosition(1))
    }

    @Test fun explicitlyUnsynchronizedDocumentDoesNotSeekEvenWithStrayTimestamps() {
        val lyrics = NativeModels.lyrics(JSONObject("""{"syncMode":"unsynchronized","lines":[{"text":"plain","startMs":10}]}"""))
        assertEquals(-1, lyrics.activeIndex(20))
        assertNull(lyrics.seekPosition(0))
    }

    @Test fun wordRangesPreserveRepeatedWordsPunctuationAndSurrogatePairs() {
        val line = LyricLine(0, 1000, "go, go 🎵!", words = listOf(LyricWord(0, 200, "go"), LyricWord(200, 500, "go"), LyricWord(500, 1000, "🎵")))
        assertEquals(listOf(0 to 2, 4 to 6, 7 to 9), line.wordSpans().map { it.start to it.end })
        assertEquals(listOf("go", "go", "🎵"), line.wordSpans().map { line.text.substring(it.start, it.end) })
        assertTrue(line.copy(words = listOf(LyricWord(0, 100, "other"))).wordSpans().isEmpty())
    }

    @Test fun wordProgressHandlesBoundariesPausesAndZeroDuration() {
        val word = LyricWord(1000, 2000, "word")
        assertEquals(0f, word.progress(0))
        assertEquals(0.5f, word.progress(1500))
        assertEquals(1f, word.progress(5000))
        assertEquals(0f, LyricWord(1000, 1000, "word").progress(1000))
        assertEquals(1f, LyricWord(1000, 1000, "word").progress(1001))
    }

    @Test fun secondaryAutomaticMatchesOldAndroidBehavior() {
        assertFalse(showLyricSecondary("auto", "HELLO", " hello ", false))
        assertFalse(showLyricSecondary("auto", "hello", "Hello there", true))
        assertTrue(showLyricSecondary("auto", "ni hao", "你好", true))
        assertTrue(showLyricSecondary("auto", "你好", "Hello", false))
        assertTrue(showLyricSecondary("show", "hello", "hello", true))
        assertFalse(showLyricSecondary("hide", "ni hao", "你好", true))
        assertFalse(showLyricSecondary("show", "", "你好", false))
    }

    @Test fun lyricClockProjectsContinuouslyAndIgnoresSampleNoise() {
        val clock = LyricClock()
        clock.reset(1_000, 0)
        assertEquals(1_000L, clock.valueAt(0))
        assertEquals(1_016L, clock.valueAt(16_000_000))
        // A sample 4 ms off stays inside the deadband: the clock keeps running at exactly 1x.
        clock.sync(samplePositionMs = 1_018, sampleAgeMs = 2, nowNanos = 16_000_000)
        assertEquals(1_032L, clock.valueAt(32_000_000))
        assertEquals(1_048L, clock.valueAt(48_000_000))
    }

    @Test fun lyricClockSlewsItsRateWithoutJumpingTheValue() {
        val clock = LyricClock()
        clock.reset(1_000, 0)
        // At 2 ms the clock projects 1002; the sample says 1100: 98 ms ahead -> rate 1 + 98/500,
        // clamped to +12%. The value at the sample instant must not jump.
        assertEquals(1_002L, clock.valueAt(2_000_000))
        clock.sync(samplePositionMs = 1_100, sampleAgeMs = 0, nowNanos = 2_000_000)
        assertEquals(1_002L, clock.valueAt(2_000_000))
        assertEquals(1_114L, clock.valueAt(102_000_000))
        // A lagging sample slows the clock down instead of rewinding it.
        clock.reset(1_000, 0)
        clock.sync(samplePositionMs = 900, sampleAgeMs = 0, nowNanos = 10_000_000)
        assertEquals(1_010L, clock.valueAt(10_000_000))
        // 1.0 + (-110)/500 = 0.78 -> clamped to 0.88, still moving forward.
        assertEquals(1_019L, clock.valueAt(20_000_000))
    }

    @Test fun lyricClockSnapsOnlyOnSeekSizedJumps() {
        val clock = LyricClock()
        clock.reset(1_000, 0)
        clock.sync(samplePositionMs = 5_000, sampleAgeMs = 0, nowNanos = 100_000_000)
        assertEquals(5_000L, clock.valueAt(100_000_000))
        assertEquals(5_016L, clock.valueAt(116_000_000))
        // A backward seek is adopted just as promptly.
        clock.sync(samplePositionMs = 2_000, sampleAgeMs = 0, nowNanos = 200_000_000)
        assertEquals(2_000L, clock.valueAt(200_000_000))
    }

    @Test fun lyricClockUsesSampleAgeToProjectTheAnchorIntoThePresent() {
        val clock = LyricClock()
        clock.reset(1_000, 0)
        // Sample captured 40 ms ago at 1000 means the present is 1040: 40 ms of correction, rate
        // 1 + 40/500 = 1.08, applied from the projected value (no jump at the sync instant).
        clock.sync(samplePositionMs = 1_000, sampleAgeMs = 40, nowNanos = 0)
        assertEquals(1_000L, clock.valueAt(0))
        assertEquals(1_108L, clock.valueAt(100_000_000))
    }

    @Test fun amllConversionKeepsDocumentTimelineAndSecondaryVisibility() {
        val lyrics = Lyrics("song", 300, listOf(
            LyricLine(1000, 2200, "你好，🎵你好", "Hello", "ni hao",
                listOf(LyricWord(1000, 2000, "你好"), LyricWord(2000, 2100, "🎵"), LyricWord(2100, 2200, "你好"))),
            LyricLine(3000, 4000, "Goodnight", "晚安", "goodnight"),
        ))
        val hidden = lyrics.amllLines(NativeLyricPreferences(translation = "hide"))
        assertEquals("", hidden[0].translatedLyric)
        assertEquals("ni hao", hidden[0].romanLyric)
        assertEquals(listOf("你好，", "🎵", "你好"), hidden[0].words.map { it.text })
        assertEquals("你好，🎵你好", hidden[0].words.joinToString("") { it.text })
        assertEquals(1000L, hidden[0].startTimeMs)
        assertEquals(2200L, hidden[0].endTimeMs)
        val shown = lyrics.amllLines(NativeLyricPreferences())
        assertEquals("Hello", shown[0].translatedLyric)
        assertEquals("晚安", shown[1].translatedLyric)
    }

    @Test fun amllConversionCapsMissingEndsAndFallsBackWhenWordTextDisagrees() {
        val lyrics = Lyrics(lines = listOf(
            LyricLine(100, null, "a"),
            LyricLine(null, null, "credits"),
            LyricLine(500, null, "b"),
            LyricLine(600, 1000, "line", words = listOf(LyricWord(600, 700, "other"))),
        ))
        val lines = lyrics.amllLines(NativeLyricPreferences())
        assertEquals(listOf("a", "b", "line"), lines.map { it.text })
        assertEquals(100L, lines[0].startTimeMs)
        assertEquals(500L, lines[0].endTimeMs)
        assertEquals(600L, lines[1].endTimeMs)
        assertEquals(listOf("line"), lines[2].words.map { it.text })
        assertEquals(600L, lines[2].words.single().startTimeMs)
        assertEquals(1000L, lines[2].words.single().endTimeMs)
        val capped = Lyrics(lines = listOf(LyricLine(500, null, "tail"))).amllLines(NativeLyricPreferences())
        assertEquals(60_500L, capped.single().endTimeMs)
    }

    @Test fun malformedSettingsFallBackAndOutOfRangeValuesCannotBreakLayout() {
        assertEquals(NativeLyricPreferences(), NativeLyricPreferences.decode("broken"))
        val normalized = NativeLyricPreferences.decode("""{"fontScale":99,"lineHeight":-2,"fontWeight":42,"timingOffsetMs":-99999,"fadeWidth":9,"translation":"invalid","wordEffect":"invalid"}""")
        assertEquals(1.45f, normalized.fontScale)
        assertEquals(1.05f, normalized.lineHeight)
        assertEquals(700, normalized.fontWeight)
        assertEquals(-2000L, normalized.timingOffsetMs)
        assertEquals(1f, normalized.fadeWidth)
        assertEquals("auto", normalized.translation)
        assertEquals("jump", normalized.wordEffect)
        assertEquals(NativeLyricPreferences(), NativeLyricPreferences(fontScale = Float.NaN, lineHeight = Float.POSITIVE_INFINITY, fadeWidth = Float.NaN).normalized())
    }
}
