package com.nikhil.niktv.model

private val cooldownPrefixes = listOf(
    "The provider's request limit has been reached (HTTP 429). Try again in ",
    "The provider's request limit has been reached (HTTP 429). NikTV has paused requests. Try again in ",
    "Portal requests are paused for ",
    "Portal protection is active. Wait ",
    "The portal is temporarily rate-limiting requests. Wait "
)
private val waitDuration = Regex("^(?:(?:\\d+h\\s+)?(?:\\d+m\\s+)?\\d+s\\b|\\d+\\s+seconds?\\b)")

internal fun isPortalCooldownDiagnostic(message: String): Boolean = cooldownPrefixes.any(message::startsWith)

internal fun portalCooldownMessage(seconds: Long, providerDelay: Boolean = true): String =
    (if (providerDelay) cooldownPrefixes[0] else cooldownPrefixes[1]) +
        providerSearchWaitLabel(seconds) + "."

/** Render from the original provider deadline, not from when the popup was opened. */
internal fun portalDiagnosticsCountdown(message: String, deadlineMillis: Long?, nowMillis: Long): String {
    val prefix = cooldownPrefixes.firstOrNull(message::startsWith) ?: return message
    if (deadlineMillis == null) return message
    val tail = message.removePrefix(prefix)
    if (!waitDuration.containsMatchIn(tail)) return message
    if (deadlineMillis <= nowMillis) return "The provider’s requested wait has ended. You can try again."
    val seconds = (deadlineMillis - nowMillis + 999L) / 1000L
    val providerDelay = !message.startsWith(cooldownPrefixes[1]) &&
        !message.startsWith("Portal protection is active.") && !message.contains("NikTV retry backoff")
    return portalCooldownMessage(seconds, providerDelay)
}
