package com.nikhil.niktv.ui

import kotlin.math.roundToInt

internal fun recommendedVideoAppearanceProfiles() = listOf(
    VideoAppearanceProfile("default", "Default", 0f, 0f, 0f, 0f, 0f),
    VideoAppearanceProfile("movie", "Movie", 0f, .06f, 0f, 0f, .05f),
    VideoAppearanceProfile("standard", "Standard", 0f, 0f, 0f, 0f, 0f),
    VideoAppearanceProfile("natural", "Natural", 0f, .03f, 0f, 0f, 0f),
    VideoAppearanceProfile("bright", "Bright room", 0f, 0f, 0f, 0f, 0f),
    VideoAppearanceProfile("bedroom", "Bedroom", 0f, .12f, 0f, 0f, .25f),
    VideoAppearanceProfile("night", "Night light", 0f, .20f, 0f, 0f, .45f),
    VideoAppearanceProfile("custom", "Custom", 0f, 0f, 0f, 0f, 0f)
)

internal fun legacyVideoAppearanceProfiles() = listOf(
    VideoAppearanceProfile("default", "Default", 0f, 0f, 0f, 0f, 0f),
    VideoAppearanceProfile("movie", "Movie", -.03f, .10f, 0f, .01f, .02f),
    VideoAppearanceProfile("standard", "Standard", 0f, 0f, 0f, 0f, 0f),
    VideoAppearanceProfile("natural", "Natural", -.02f, .04f, .01f, -.02f, 0f),
    VideoAppearanceProfile("bright", "Bright room", .16f, 0f, .03f, 0f, 0f),
    VideoAppearanceProfile("bedroom", "Bedroom", -.08f, .14f, 0f, 0f, .07f),
    VideoAppearanceProfile("night", "Night light", -.18f, .28f, 0f, 0f, .18f)
)

/** Upgrade only an untouched built-in. Preserve a renamed or edited preset as a whole. */
internal fun isUntouchedVideoAppearancePreset(profile: VideoAppearanceProfile, stored: Map<String, *>) =
    listOf("name" to profile.name, "brightness" to (profile.brightness * 100).roundToInt(),
        "warmth" to (profile.warmth * 100).roundToInt(), "coolness" to (profile.coolness * 100).roundToInt(),
        "tint" to (profile.tint * 100).roundToInt(), "dimming" to (profile.dimming * 100).roundToInt(), "blue_light" to 0)
        .all { (suffix, expected) -> stored["${profile.id}_$suffix"].let { it == null || it == expected } }
