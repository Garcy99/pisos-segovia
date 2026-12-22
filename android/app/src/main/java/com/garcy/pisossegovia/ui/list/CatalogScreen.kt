package com.garcy.pisossegovia.ui.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garcy.pisossegovia.MainViewModel
import com.garcy.pisossegovia.data.Sort
import com.garcy.pisossegovia.data.TYPE_LABELS
import com.garcy.pisossegovia.ui.common.HomeCard
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatalogScreen(vm: MainViewModel, onOpen: (String) -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    val visible by vm.visible.collectAsStateWithLifecycle()
    val all by vm.homes.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var saveDialog by remember { mutableStateOf(false) }
    val f = user.filters
    var query by rememberSaveable { mutableStateOf(f.query) }
    val focus = LocalFocusManager.current

    // búsqueda con un pequeño retardo para no refiltrar en cada pulsación
    LaunchedEffect(query) {
        delay(300)
        if (query != vm.user.value.filters.query) vm.setFilters(vm.user.value.filters.copy(query = query))
    }

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = { vm.refresh() }, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Comprar en Segovia", style = MaterialTheme.typography.headlineMedium)
                            Text(
                                when {
                                    !loaded -> "Cargando…"
                                    all.isEmpty() -> "Sin catálogo todavía"
                                    visible.size == all.size -> "${all.size} viviendas"
                                    else -> "${visible.size} de ${all.size} viviendas"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box {
                            IconButton(onClick = { sortMenu = true }) { Icon(Icons.Outlined.SwapVert, "Ordenar") }
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                Sort.entries.forEach { s ->
                                    DropdownMenuItem(
                                        text = { Text(s.label, color = if (s == user.sort) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                                        onClick = { vm.setSort(s); sortMenu = false },
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Buscar calle, pueblo…", maxLines = 1) },
                            leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            trailingIcon = {
                                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Borrar") }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            ),
                        )
                        Spacer(Modifier.size(6.dp))
                        BadgedBox(badge = { if (f.activeCount > 0) Badge { Text("${f.activeCount}") } }) {
                            IconButton(onClick = { showFilters = true }) {
                                Icon(Icons.Outlined.Tune, "Filtros", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            if (user.searches.isNotEmpty() || f.activeCount > 0) {
                item {
                    LazyRow(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        items(user.searches, key = { it.id }) { s ->
                            val on = s.filters.copy(query = "") == f.copy(query = "")
                            FilterChip(
                                selected = on,
                                onClick = { vm.applySearch(if (on) s.copy(filters = com.garcy.pisossegovia.data.Filters()) else s) },
                                label = { Text(s.name) },
                                leadingIcon = { Icon(Icons.Outlined.BookmarkBorder, null, Modifier.size(16.dp)) },
                                shape = RoundedCornerShape(50),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            )
                        }
                        if (f.activeCount > 0 && user.searches.none { it.filters.copy(query = "") == f.copy(query = "") }) {
                            item {
                                TextButton(onClick = { saveDialog = true }) {
                                    Icon(Icons.Outlined.BookmarkAdd, null, Modifier.size(18.dp))
                                    Spacer(Modifier.size(4.dp))
                                    Text("Guardar búsqueda")
                                }
                            }
                        }
                    }
                }
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (f.bbox != null) {
                        item { QuickChip("Zona del mapa ✕", true) { vm.setFilters(f.copy(bbox = null)) } }
                    }
                    item {
                        QuickChip("Nuevos", f.maxDays == 3) {
                            vm.setFilters(f.copy(maxDays = if (f.maxDays == 3) null else 3))
                        }
                    }
                    item {
                        QuickChip("Bajadas de precio", f.onlyDrops) { vm.setFilters(f.copy(onlyDrops = !f.onlyDrops)) }
                    }
                    item {
                        QuickChip("Bajo la media", f.belowZone) { vm.setFilters(f.copy(belowZone = !f.belowZone)) }
                    }
                    item {
                        QuickChip("Sin ver", f.hideSeen) { vm.setFilters(f.copy(hideSeen = !f.hideSeen)) }
                    }
                    item {
                        QuickChip(if (f.radiusKm != null) "A ${f.radiusKm} km" else "Radio", f.radiusKm != null) {
                            vm.setFilters(f.copy(radiusKm = if (f.radiusKm != null) null else 15))
                        }
                    }
                    items(TYPE_LABELS.entries.toList()) { (k, label) ->
                        QuickChip(label, k in f.types) {
                            vm.setFilters(f.copy(types = if (k in f.types) f.types - k else f.types + k))
                        }
                    }
                }
            }
            if (user.newSinceVisit.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${user.newSinceVisit.size} " + if (user.newSinceVisit.size == 1) "vivienda nueva desde tu última visita" else "viviendas nuevas desde tu última visita",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { vm.clearNew() }) { Text("Vistas") }
                        }
                    }
                }
            }
            if (loaded && all.isEmpty() && !refreshing) {
                item { EmptyState("Todavía no hay catálogo", "Desliza hacia abajo para descargarlo. Si es la primera vez, el escáner diario aún no ha terminado.") { vm.refresh() } }
            } else if (loaded && visible.isEmpty() && all.isNotEmpty()) {
                item {
                    EmptyState("Nada con estos filtros", "Prueba a quitar alguno o a ampliar el radio.") {
                        query = ""
                        vm.setFilters(com.garcy.pisossegovia.data.Filters())
                    }
                }
            } else if (!loaded) {
                item { Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            }
            items(visible, key = { it.id }) { h ->
                HomeCard(
                    home = h,
                    isFav = h.all.any { it.id in user.favorites },
                    isNew = vm.isNew(h),
                    seen = h.all.any { it.id in user.seen },
                    onClick = { onOpen(h.id) },
                    onFav = { vm.toggleFav(h.main) },
                )
            }
        }
    }
    if (saveDialog) {
        var name by remember { mutableStateOf("") }
        var notify by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            title = { Text("Guardar búsqueda") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Nombre") },
                        placeholder = { Text("Chalet en La Granja hasta 300k") }, singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                        Text("Avisarme de pisos nuevos", Modifier.weight(1f))
                        Switch(checked = notify, onCheckedChange = { notify = it })
                    }
                }
            },
            confirmButton = { Button(onClick = { vm.saveSearch(name, notify); saveDialog = false }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { saveDialog = false }) { Text("Cancelar") } },
        )
    }
    if (showFilters) {
        FilterSheet(
            initial = f,
            homes = all,
            sources = vm.catalog.value?.sources.orEmpty(),
            onApply = { vm.setFilters(it.copy(query = query)) },
            onDismiss = { showFilters = false },
        )
    }
}

@Composable
private fun QuickChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        shape = RoundedCornerShape(50),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondary,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondary,
        ),
    )
}

@Composable
fun EmptyState(title: String, body: String, action: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null) {
            Spacer(Modifier.height(14.dp))
            Button(onClick = action) { Text(if (title.startsWith("Nada")) "Quitar filtros" else "Actualizar") }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
