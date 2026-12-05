package com.nikhil.niktv.data

/** Repair known punctuation damage without guessing missing letters or changing other scripts. */
internal fun readableEpisodeTitle(value: String): String = value
    .replace("\u00e2\u0080\u0099", "’")
    .replace("â€™", "’")
    .replace(Regex("(?<=\\p{L})\uFFFD(?=s\\b)"), "’")
