package org.yaqmc.android.nativeui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NativeIconsTest {
    @Test fun materialSymbolsBuild() {
        val icons = listOf(
            NativeIcons.ArrowLeft, NativeIcons.ArrowRight, NativeIcons.Check, NativeIcons.ChevronDown,
            NativeIcons.ChevronRight, NativeIcons.ChevronUp, NativeIcons.CirclePlus, NativeIcons.CircleUserRound,
            NativeIcons.EllipsisVertical, NativeIcons.GripHorizontal, NativeIcons.Heart, NativeIcons.HeartFilled,
            NativeIcons.House, NativeIcons.HouseFilled, NativeIcons.Info, NativeIcons.List,
            NativeIcons.ListMusic, NativeIcons.LogOut, NativeIcons.Menu, NativeIcons.Music,
            NativeIcons.Pause, NativeIcons.Play, NativeIcons.Plus, NativeIcons.RefreshCw,
            NativeIcons.Repeat, NativeIcons.RepeatFilled, NativeIcons.RepeatOne, NativeIcons.RepeatOneFilled,
            NativeIcons.Search, NativeIcons.SearchFilled, NativeIcons.Send, NativeIcons.Settings,
            NativeIcons.Share2, NativeIcons.Shuffle, NativeIcons.ShuffleFilled, NativeIcons.SkipBack,
            NativeIcons.SkipForward, NativeIcons.Star, NativeIcons.StarFilled, NativeIcons.Trash2,
            NativeIcons.User, NativeIcons.UserFilled, NativeIcons.X, NativeIcons.Lyrics,
            NativeIcons.PresetLayout, NativeIcons.HighQuality, NativeIcons.Bedtime, NativeIcons.Extension)
        icons.forEach { icon ->
            assertEquals(24f, icon.viewportWidth)
            assertEquals(24f, icon.viewportHeight)
            assertTrue(icon.root.size > 0f)
        }
    }
}
