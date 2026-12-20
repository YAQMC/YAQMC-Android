package org.yaqmc.android.nativeui

import org.json.JSONObject
import org.yaqmc.android.R

internal data class AccountUi(
    val state: String = "guest", val nickname: String = "", val avatar: String = "",
    val qr: String = "", val attempt: String = "", val canFavorite: Boolean = false,
    val identity: String = "", val entitlement: JSONObject? = null, val revision: Long = 0,
    val capabilities: JSONObject = JSONObject(), val expiresAt: Long? = null,
    val upstreamCode: Int? = null,
    val providerId: String = "qqmusic", val profileId: String = "default",
) {
    val authenticated: Boolean get() = state == "authenticated"
    val loginPending: Boolean get() = state in setOf("starting-login", "waiting-for-scan", "waiting-for-confirmation")
    val needsLogin: Boolean get() = state in setOf("guest", "session-expired", "reauthentication-required", "expired", "cancelled", "rejected")
    fun canRead(kind: String): Boolean = capabilities.optBoolean(when (kind) {
        "favorites" -> "favoriteRead"; "recent" -> "recentHistoryRead"; else -> "playlistRead"
    })
    fun owns(track: Track): Boolean = track.providerId == providerId && track.profileId == profileId
    fun canFavorite(track: Track): Boolean = authenticated && canFavorite && owns(track) && track.writable
    fun canWrite(track: Track): Boolean = authenticated && capabilities.optBoolean("playlistWrite") && owns(track) && track.writable

    companion object {
        fun parse(value: JSONObject): AccountUi {
            val profile = value.optJSONObject("profile")
            val capabilities = value.optJSONObject("capabilities") ?: JSONObject()
            return AccountUi(value.text("state", "guest"), profile?.text("nickname").orEmpty(), profile?.text("avatarUrl").orEmpty(),
                value.text("qrImageDataUri"), value.text("attemptId"), capabilities.optBoolean("favoriteWrite"),
                profile?.text("maskedIdentity").orEmpty(), value.optJSONObject("entitlement"), value.optLong("revision"), capabilities,
                if (value.isNull("expiresAtMs")) null else value.optLong("expiresAtMs"),
                if (value.isNull("upstreamCode")) null else value.optInt("upstreamCode"), value.text("providerId", "qqmusic"), value.text("profileId", "default"))
        }
    }
}

internal data class PhoneLoginUi(
    val open: Boolean = false,
    val countryCode: String = "86",
    val phone: String = "",
    val code: String = "",
    val sending: Boolean = false,
    val verifying: Boolean = false,
    val attemptId: String = "",
    val expiresAtMs: Long? = null,
    val resendAtMs: Long? = null,
    val securityUrl: String = "",
    val securityAutoLaunch: Boolean = false,
    val securityAutoLaunchUsed: Boolean = false,
    val notice: NativeText? = null,
    val error: NativeText? = null,
) {
    val busy: Boolean get() = sending || verifying
    val hasAttempt: Boolean get() = attemptId.isNotBlank()
    val normalizedPhone: String get() = phoneDigits(phone, 20)
    val normalizedCountryCode: Int? get() =
        countryCode.toIntOrNull()?.takeIf { it in 1..999 }
    val validPhone: Boolean get() = normalizedPhone.length in 5..20 && normalizedCountryCode != null
    val validCode: Boolean get() = code.length in 4..8
}

/** Phone inputs accept digits only and stay bounded before they reach Core. */
internal fun phoneDigits(value: String, maxLength: Int): String = value.filter { it in '0'..'9' }.take(maxLength)

internal fun phoneLoginErrorText(error: Exception): NativeText {
    val failure = error as? CoreFailure
    val code = failure?.detailCode ?: failure?.code
    return when (code) {
        "verification-code-invalid" -> NativeText(R.string.native_phone_code_invalid)
        "device-limit" -> NativeText(R.string.native_login_device_limit)
        "rate-limited" -> NativeText(R.string.native_phone_rate_limited)
        "invalid-request" -> NativeText(R.string.native_phone_invalid)
        "timeout", "core.timeout" -> NativeText(R.string.native_timeout)
        "offline", "unavailable", "network-error", "core.unavailable" -> NativeText(R.string.native_login_network)
        "authorization-rejected" -> NativeText(R.string.native_login_rejected)
        "cancelled" -> NativeText(R.string.native_login_cancelled)
        "authentication-expired" -> NativeText(R.string.native_session_expired)
        else -> NativeText(R.string.native_login_protocol)
    }
}

/** A rejected code, a transient network failure and throttling all keep the active attempt usable. */
internal fun phoneAttemptKeepsRetries(error: Exception): Boolean {
    val failure = error as? CoreFailure
    val code = failure?.detailCode ?: failure?.code
    return code in setOf("verification-code-invalid", "rate-limited", "timeout", "core.timeout", "offline")
}

internal fun safePhoneSecurityUrl(value: String): String? {
    val url = value.trim()
    if (url.isEmpty() || url.length > 2_048 || url.any(Char::isWhitespace)) return null
    return runCatching {
        val uri = java.net.URI(url)
        url.takeIf { uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null }
    }.getOrNull()
}

internal enum class PhoneSecurityBridgeStatus { Verified, Rejected }

private const val PHONE_SECURITY_BRIDGE_METHOD = "setSecureVerificationStatus"
private val PHONE_SECURITY_BRIDGE_URL = Regex("(?i)(?:^|[\\s\"'`])(qqmusic://[^\\s\"'<>`]+)")

/**
 * Reads the completion event emitted by QQ Music's security verification page.
 * The official Android client handles this through `ui.setSecureVerificationStatus`;
 * status 0 closes the page as verified, while any other terminal status is rejected.
 */
internal fun parsePhoneSecurityBridgeStatus(raw: String): PhoneSecurityBridgeStatus? {
    val message = raw.trim()
    if (message.isEmpty() || message.length > 16_384) return null
    parsePhoneSecurityConsolePayload(message)?.let { return it }
    val url = PHONE_SECURITY_BRIDGE_URL.find(message)?.groupValues?.get(1) ?: return null
    return runCatching { parsePhoneSecurityBridgeUrl(url) }.getOrNull()
}

private fun parsePhoneSecurityBridgeUrl(value: String): PhoneSecurityBridgeStatus? {
    val uri = java.net.URI(value)
    if (!uri.scheme.equals("qqmusic", ignoreCase = true) || !uri.host.equals("qq.com", ignoreCase = true)) return null
    val segments = uri.path?.trim('/')?.split('/') ?: return null
    if (segments.size != 2 || !segments[0].equals("ui", ignoreCase = true) ||
        !segments[1].equals(PHONE_SECURITY_BRIDGE_METHOD, ignoreCase = true)) return null
    val encodedPayload = uri.rawQuery?.split('&')?.firstNotNullOfOrNull { part ->
        part.takeIf { it.startsWith("p=") }?.substringAfter('=')
    } ?: return null
    val decoded = java.net.URLDecoder.decode(encodedPayload, Charsets.UTF_8.name())
    return phoneSecurityJsonStatus(JSONObject(decoded))
}

private fun parsePhoneSecurityConsolePayload(value: String): PhoneSecurityBridgeStatus? {
    if (!value.startsWith('{')) return null
    return runCatching {
        val payload = JSONObject(value)
        val handler = payload.optString("handlerName")
        if (handler != PHONE_SECURITY_BRIDGE_METHOD && handler != "ui.$PHONE_SECURITY_BRIDGE_METHOD") {
            return@runCatching null
        }
        val data = parsePhoneSecurityData(payload.opt("data")) ?: return@runCatching null
        phoneSecurityJsonStatus(data)
    }.getOrNull()
}

private fun parsePhoneSecurityData(value: Any?): JSONObject? = when (value) {
    is JSONObject -> value
    is org.json.JSONArray -> value.optJSONObject(0)
    is String -> runCatching {
        val trimmed = value.trim()
        when {
            trimmed.startsWith('{') -> JSONObject(trimmed)
            trimmed.startsWith('[') -> org.json.JSONArray(trimmed).optJSONObject(0)
            else -> null
        }
    }.getOrNull()
    else -> null
}

private fun phoneSecurityJsonStatus(payload: JSONObject): PhoneSecurityBridgeStatus? {
    if (!payload.has("status")) return null
    val status = payload.opt("status")?.toString()?.toIntOrNull() ?: return null
    return if (status == 0) PhoneSecurityBridgeStatus.Verified else PhoneSecurityBridgeStatus.Rejected
}

internal data class PlaylistPickerState(val track: Track, val playlists: List<CatalogItem> = emptyList(), val cursor: String? = null,
    val loaded: Boolean = false, val loading: Boolean = true, val error: NativeText? = null, val stale: Boolean = false)

internal fun JSONObject.canEdit(capability: String): Boolean = optJSONObject("capabilities")?.optBoolean(capability) == true

internal fun validPlaylistTitle(value: String): Boolean {
    val title = value.trim()
    return title.isNotBlank() && title.codePointCount(0, title.length) <= 80 && title.codePoints().noneMatch {
        Character.getType(it) in setOf(Character.CONTROL.toInt(), Character.FORMAT.toInt())
    }
}

internal fun membershipTier(value: String): Int = when (value) {
    "free" -> R.string.native_tier_free; "green-diamond" -> R.string.native_tier_green
    "super-vip" -> R.string.native_tier_super; else -> R.string.native_unknown
}
internal fun membershipState(value: String): Int = when (value) {
    "active" -> R.string.native_membership_active; "expired" -> R.string.native_membership_expired
    "inactive" -> R.string.native_membership_inactive; else -> R.string.native_unknown
}
internal fun secondaryEntitlement(value: String): Int? = when (value) {
    "luxury-green-diamond" -> R.string.native_secondary_luxury
    "annual-green-diamond" -> R.string.native_secondary_annual
    "annual-luxury-green-diamond" -> R.string.native_secondary_annual_luxury
    "star" -> R.string.native_secondary_star; "annual-star" -> R.string.native_secondary_annual_star
    "eight-platform" -> R.string.native_secondary_eight; "twelve-platform" -> R.string.native_secondary_twelve
    "family" -> R.string.native_secondary_family; "child" -> R.string.native_secondary_child
    "trial" -> R.string.native_secondary_trial; "couple" -> R.string.native_secondary_couple
    "ad-free" -> R.string.native_secondary_ad_free; else -> null
}
