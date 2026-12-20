package org.yaqmc.android.nativeui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.yaqmc.android.R

class NativeAccountModelsTest {
    @Test fun phoneInputStaysDigitsAndValidates() {
        assertEquals("13800138000", phoneDigits("138-0013-8000", 20))
        assertEquals("123", phoneDigits("12a34", 3))

        val state = PhoneLoginUi(open = true, phone = "13800138000", code = "123456")
        assertTrue(state.validPhone)
        assertTrue(state.validCode)
        assertEquals(86, state.normalizedCountryCode)
        assertFalse(PhoneLoginUi(countryCode = "").validPhone)
        assertFalse(PhoneLoginUi(phone = "1234").validPhone)
        assertFalse(PhoneLoginUi(code = "123").validCode)
    }

    @Test fun commandErrorDetailPreservesProviderCode() {
        try {
            decodeEnvelope("""{"ok":false,"error":{"code":"core.command_error","message":"verification failed","retryable":false,"details":{"code":"verification-code-invalid","message":"bad code","retryable":false}}}""")
            org.junit.Assert.fail("expected failure")
        } catch (error: CoreFailure) {
            assertEquals("core.command_error", error.code)
            assertEquals("verification-code-invalid", error.detailCode)
        }
    }

    @Test fun phoneErrorsMapToActionableMessages() {
        val invalid = CoreFailure("core.command_error", "", detailCode = "verification-code-invalid")
        assertEquals(R.string.native_phone_code_invalid, phoneLoginErrorText(invalid).resource)
        assertTrue(phoneAttemptKeepsRetries(invalid))

        val deviceLimit = CoreFailure("core.command_error", "", detailCode = "device-limit")
        assertEquals(R.string.native_login_device_limit, phoneLoginErrorText(deviceLimit).resource)
        assertFalse(phoneAttemptKeepsRetries(deviceLimit))

        val throttled = CoreFailure("core.command_error", "", detailCode = "rate-limited")
        assertEquals(R.string.native_phone_rate_limited, phoneLoginErrorText(throttled).resource)
        assertTrue(phoneAttemptKeepsRetries(throttled))

        assertEquals(R.string.native_phone_invalid,
            phoneLoginErrorText(CoreFailure("core.command_error", "", detailCode = "invalid-request")).resource)
        assertEquals(R.string.native_login_protocol, phoneLoginErrorText(IllegalStateException("unexpected")).resource)
    }

    @Test fun phoneSecurityUrlOnlyAllowsBoundedHttpsTargets() {
        assertEquals("https://y.qq.com/security?x=1", safePhoneSecurityUrl(" https://y.qq.com/security?x=1 "))
        assertNull(safePhoneSecurityUrl("http://y.qq.com/security"))
        assertNull(safePhoneSecurityUrl("https://user@y.qq.com/security"))
        assertNull(safePhoneSecurityUrl("https://y.qq.com/security path"))
        assertNull(safePhoneSecurityUrl(""))
    }

    @Test fun phoneSecurityBridgeRecognizesOfficialUrlAndConsoleEvents() {
        assertEquals(
            PhoneSecurityBridgeStatus.Verified,
            parsePhoneSecurityBridgeStatus(
                "qqmusic://qq.com/ui/setSecureVerificationStatus?p=%7B%22status%22%3A0%7D#1",
            ),
        )
        assertEquals(
            PhoneSecurityBridgeStatus.Rejected,
            parsePhoneSecurityBridgeStatus(
                "qqmusic://qq.com/ui/setSecureVerificationStatus?p=%7B%22status%22%3A1%7D#2",
            ),
        )
        assertEquals(
            PhoneSecurityBridgeStatus.Verified,
            parsePhoneSecurityBridgeStatus(
                """{"handlerName":"ui.setSecureVerificationStatus","data":"{\"status\":0}"}""",
            ),
        )
        assertEquals(
            PhoneSecurityBridgeStatus.Verified,
            parsePhoneSecurityBridgeStatus(
                """{"handlerName":"setSecureVerificationStatus","data":"[{\"status\":0}]"}""",
            ),
        )
        assertNull(parsePhoneSecurityBridgeStatus("qqmusic://qq.com/ui/openUrl?p=%7B%22status%22%3A0%7D"))
        assertNull(parsePhoneSecurityBridgeStatus("https://example.com/?qqmusic://qq.com/ui/setSecureVerificationStatus?p=%7B%22status%22%3A0%7D"))
        assertNull(parsePhoneSecurityBridgeStatus("qqmusic://qq.com/ui/setSecureVerificationStatus?p=%7B%22status%22%3A%22x%22%7D"))
        assertNull(parsePhoneSecurityBridgeStatus(""))
    }
}
