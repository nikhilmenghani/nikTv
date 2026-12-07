package com.nikhil.niktv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import com.nikhil.niktv.data.MovieBoxCatalogueItem

@Composable
internal fun MovieBoxCatalogueSheet(state: MovieBoxCatalogueState, close: () -> Unit,
    search: (String) -> Unit, choose: (MovieBoxCatalogueItem) -> Unit) {
    var query by remember(state.query) { mutableStateOf(state.query) }
    val entry = remember { FocusRequester() }
    TileOptionsSheet(close, maxHeightFraction = 1f, swipeToDismiss = false,
        sheetMaxWidth = tileActionSheetWidth(), scrollContent = false) {
        Column(Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .88f).dp)
            .initialFocusEntry(entry), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Search MovieBox", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TileSheetCloseButton(close)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AlternateSourceInput(query, { query = it }, "Movie or series title", true, Modifier.weight(1f).heightIn(min = 56.dp))
                SourcePickerButton("Search MovieBox", { search(query) }, Modifier.size(44.dp).focusRequester(entry),
                    iconOnly = true, icon = Icons.Default.Search, enabled = query.isNotBlank(), retainFocusWhenDisabled = true)
            }
            Box(Modifier.fillMaxWidth().height(3.dp)) { if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth()) }
            state.error?.let { Text(it, color = Color(0xFFFFB9C0), style = MaterialTheme.typography.bodySmall) }
            if (!state.loading && state.error == null && state.items.isEmpty()) Text("No matching titles. Try a different title.", color = Color.LightGray)
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(state.items, key = { it.id }) { item ->
                    var focused by remember { mutableStateOf(false) }
                    Surface(onClick = { choose(item) }, modifier = Modifier.fillMaxWidth().height(88.dp)
                        .onFocusChanged { focused = it.isFocused }, shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF272D39), border = BorderStroke(if (focused) 2.dp else 1.dp,
                            if (focused) Color.White else Color(0xFF414B5D))) {
                        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (item.poster != null) AsyncImage(item.poster, null, Modifier.width(48.dp).fillMaxHeight(), contentScale = ContentScale.Crop)
                            Column(Modifier.weight(1f)) {
                                Text(item.title, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(listOfNotNull(item.year?.toString(), if (item.series) "Series" else "Movie").joinToString(" · "),
                                    fontSize = 12.sp, color = Color.LightGray)
                            }
                        }
                    }
                }
            }
        }
    }
}
