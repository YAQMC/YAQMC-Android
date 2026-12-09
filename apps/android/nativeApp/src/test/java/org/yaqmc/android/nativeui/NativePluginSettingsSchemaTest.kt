package org.yaqmc.android.nativeui

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NativePluginSettingsSchemaTest {
    @Test fun localizesOptionLabelsAndKeepsValuesWhenInheriting() {
        val schema = NativePluginSettingsSchema(JSONObject("""{
            "groups": [{"id":"scene","label":"Scene"}],
            "fields": [
                {"id":"defaultEffect","default":"fade","options":[{"value":"fade","label":"Fade"}]},
                {"id":"sceneEffect","group":"scene","inherits":["defaultEffect"],"options":["slide"]}
            ],
            "i18n": {"zh-CN":{"Scene":"歌词场景","Fade":"淡入"},"zh":{"slide":"滑动"}}
        }"""), "zh-Hans-CN")
        assertEquals("歌词场景", schema.label(schema.groups.single()))
        assertEquals(listOf("fade" to "淡入"), schema.options(schema.byId.getValue("defaultEffect")))
        val field = schema.byId.getValue("sceneEffect")
        assertEquals(listOf("slide" to "滑动"), schema.options(field))
        assertEquals("fade", schema.effective(field) { null }.first)
        val values = mutableMapOf("defaultEffect" to "none", "sceneEffect" to "slide")
        assertEquals("slide", schema.effective(field, values::get).first)
        values.remove("sceneEffect")
        assertEquals("none", schema.effective(field, values::get).first)
    }
}
