package org.yaqmc.android

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OAuthBrowserSessionTest {
    private fun policy(origin: String = "https://gateway.kugou.com") = JSONObject()
        .put("url", "https://openplat-user.kugou.com/")
        .put("format", "kugou-web")
        .put("cookieNames", JSONArray().put("KuGoo"))
        .put("requiredCookieNames", JSONArray().put("KuGoo"))
        .put("credentialOrigins", JSONArray().put(origin))

    @Test fun parsesAuthorizedOriginsAndReturnsOnlyDeclaredCookies() {
        val session = OAuthBrowserSession.parse(policy().toString())!!
        val cookies = session.capture("unrelated=value; KuGoo=authorized-value")!!
        assertEquals(1, cookies.length())
        assertEquals("KuGoo", cookies.getJSONObject(0).getString("name"))
        assertEquals("authorized-value", cookies.getJSONObject(0).getString("value"))
        assertNull(session.capture("unrelated=value"))
        assertNull(session.capture("KuGoo=first; KuGoo=duplicate"))
        assertNull(session.capture("KuGoo=${"x".repeat(16_384)}"))
    }

    @Test fun rejectsMissingOrUnsafeCredentialOrigins() {
        for (origin in listOf("http://gateway.kugou.com", "https://gateway.kugou.com/path",
            "https://account@gateway.kugou.com", "https://gateway.kugou.com?q=value")) {
            assertNull(OAuthBrowserSession.parse(policy(origin).toString()))
        }
        val missing = policy().apply { remove("credentialOrigins") }
        assertNull(OAuthBrowserSession.parse(missing.toString()))
    }
}
