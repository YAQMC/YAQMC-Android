package org.yaqmc.android.nativeui

import org.junit.Assert.assertEquals
import org.junit.Test

class NativeCommentsTest {
    @Test fun commentTextDecodesLiteralNewlines() {
        assertEquals("第一行\n第二行", "第一行\\n第二行".decodeCommentText())
        assertEquals("a\nb\t", "a\\r\\nb\\t".decodeCommentText())
        assertEquals("C:\\path", "C:\\path".decodeCommentText())
        assertEquals("plain", "plain".decodeCommentText())
    }
}
