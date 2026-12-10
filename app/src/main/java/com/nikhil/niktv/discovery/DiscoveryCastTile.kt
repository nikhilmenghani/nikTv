package com.nikhil.niktv.discovery

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal fun DiscoveryCastTile(person: DiscoveryPerson, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // Detailed character aliases and years remain on the actor's credits page.
    val primaryRole = person.role.lineSequence().firstOrNull().orEmpty().substringBefore(" / ").substringBefore(" (").trim()
    SeriesExtrasCard(person.name, primaryRole, person.portrait, person = true, modifier = modifier, enabled = (person.id ?: 0) > 0, onClick = onClick)
}
