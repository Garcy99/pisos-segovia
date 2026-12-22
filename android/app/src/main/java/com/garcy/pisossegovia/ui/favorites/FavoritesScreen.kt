package com.garcy.pisossegovia.ui.favorites

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garcy.pisossegovia.MainViewModel
import com.garcy.pisossegovia.data.VisitStatus
import com.garcy.pisossegovia.data.formatPrice
import com.garcy.pisossegovia.ui.common.FavButton
import com.garcy.pisossegovia.ui.common.Photo
import com.garcy.pisossegovia.ui.common.Pill
import com.garcy.pisossegovia.ui.common.PriceChange
import com.garcy.pisossegovia.ui.common.factsLine
import com.garcy.pisossegovia.ui.list.EmptyState

@Composable
fun FavoritesScreen(vm: MainViewModel, onOpen: (String) -> Unit, onCompare: () -> Unit = {}) {
    val user by vm.user.collectAsStateWithLifecycle()
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    var status by rememberSaveable { mutableStateOf<VisitStatus?>(null) }
    val byId = remember(catalog) { catalog?.listings?.associateBy { it.id } ?: emptyMap() }
    val favs = user.favorites.values
        .sortedByDescending { it.addedAt }
        .filter { status == null || it.status == status }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                Text("Favoritos", style = MaterialTheme.typography.headlineMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${user.favorites.size} guardados", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    if (user.compare.isNotEmpty()) {
                        androidx.compose.material3.OutlinedButton(onClick = onCompare) { Text("Comparar (${user.compare.size})") }
                    }
                }
            }
        }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { StatusChip("Todos (${user.favorites.size})", status == null) { status = null } }
                items(VisitStatus.entries.toList()) { st ->
                    val n = user.favorites.values.count { it.status == st }
                    StatusChip("${st.label} ($n)", status == st) { status = if (status == st) null else st }
                }
            }
        }
        if (favs.isEmpty()) {
            item {
                EmptyState(
                    if (user.favorites.isEmpty()) "Aún no tienes favoritos" else "Nada en este estado",
                    "Toca el corazón de un anuncio para guardarlo y seguir su precio.",
                )
            }
        }
        items(favs, key = { it.id }) { fav ->
            val l = byId[fav.id] ?: fav.snapshot
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(fav.id) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Photo(l.photos.firstOrNull(), Modifier.size(104.dp).clip(RoundedCornerShape(16.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatPrice(l.price), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.width(6.dp))
                        PriceChange(l)
                    }
                    Text("${l.typeLabel} en ${l.locationLabel}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium)
                    Text(factsLine(l), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill(fav.status.label, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                        if (!l.active || byId[fav.id] == null) {
                            Pill("Retirado", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                    if (fav.visitDate.isNotBlank()) {
                        Text("Visita: ${fav.visitDate}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp))
                    }
                }
                FavButton(true, { vm.toggleFav(l) })
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun StatusChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) }, shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondary,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondary,
        ),
    )
}
