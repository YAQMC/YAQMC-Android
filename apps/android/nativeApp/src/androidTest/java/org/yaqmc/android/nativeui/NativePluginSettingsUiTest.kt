package org.yaqmc.android.nativeui

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class NativePluginSettingsUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun translatedGroupedOptionsSaveTheUnderlyingValue() {
        val saved = AtomicReference<JSONObject>()
        val record = JSONObject("""{
            "id":"dev.example.motion",
            "settingsSchema":{
                "groups":[{"id":"scene","label":"Scene"}],
                "fields":[
                    {"id":"base","default":"fade","options":["fade"]},
                    {"id":"effect","type":"select","group":"scene","label":"Effect",
                     "inherits":["base"],"preview":true,"options":[{"value":"slide","label":"Slide"}]}
                ],
                "i18n":{"zh-CN":{"Scene":"歌词场景","Effect":"效果","Slide":"滑动"}}
            }
        }""")
        val resources = JSONObject("""{"styles":[{"pluginId":"dev.example.motion","css":"[data-yaqmc-setting-preview-sample]{background:#cc5c34}"}]}""")
        compose.setContent {
            val configuration = Configuration(LocalConfiguration.current).apply { setLocale(Locale.SIMPLIFIED_CHINESE) }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                MaterialTheme {
                    PluginSettingsDialog(record, NativePluginState(resources = resources,
                        settings = JSONObject().put("base", "fade"), settingsPluginId = "dev.example.motion"),
                        close = {}, save = saved::set)
                }
            }
        }
        val list = compose.onNodeWithTag("plugin-settings-list")
        list.performScrollToNode(hasTestTag("plugin-setting-effect-slide"))
        compose.onNodeWithText("歌词场景").assertIsDisplayed()
        compose.onNodeWithText("滑动").performClick()
        compose.onNodeWithTag("plugin-setting-effect-slide").assertIsSelected()
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        File(instrumentation.targetContext.getExternalFilesDir(null), "plugin-settings.png").outputStream().use {
            instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        compose.onNodeWithTag("plugin-settings-save").performClick()
        assertEquals("slide", saved.get().getString("effect"))
    }
}
