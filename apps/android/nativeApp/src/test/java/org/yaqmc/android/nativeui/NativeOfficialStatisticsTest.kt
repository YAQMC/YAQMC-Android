package org.yaqmc.android.nativeui

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOfficialStatisticsTest {
    @Test
    fun reportContentRequiresAnyPopulatedSection() {
        assertFalse(hasListeningReportContent(JSONObject("{}")))
        assertFalse(hasListeningReportContent(JSONObject("""{"consecutiveDays":0,"user":{"nick":""}}""")))
        assertTrue(hasListeningReportContent(JSONObject("""{"user":{"nick":"tester"}}""")))
        assertTrue(hasListeningReportContent(JSONObject("""{"consecutiveDays":3}""")))
        assertTrue(hasListeningReportContent(JSONObject("""{"musicAge":{"title":"x","age":1.5,"diff":0.2,"upOrDown":1}}""")))
        assertTrue(hasListeningReportContent(JSONObject("""{"todayMoment":{"scenes":[{"title":"a"}]}}""")))
    }
}
