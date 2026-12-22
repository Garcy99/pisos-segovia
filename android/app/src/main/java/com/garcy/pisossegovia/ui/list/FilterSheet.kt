package com.garcy.pisossegovia.ui.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.garcy.pisossegovia.data.AROUND_LABELS
import com.garcy.pisossegovia.data.CONDITION_LABELS
import com.garcy.pisossegovia.data.DRIVE_LABELS
import com.garcy.pisossegovia.data.FEATURE_LABELS
import com.garcy.pisossegovia.data.Filters
import com.garcy.pisossegovia.data.Home
import com.garcy.pisossegovia.data.Source
import com.garcy.pisossegovia.data.TYPE_LABELS
import com.garcy.pisossegovia.data.formatPrice
import com.garcy.pisossegovia.data.matches
import kotlin.math.roundToInt

private const val PRICE_MAX = 800_000f
private const val AREA_MAX = 400f
private const val PPM_MAX = 4000f

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilterSheet(
    initial: Filters,
    homes: List<Home>,
    sources: List<Source>,
    onApply: (Filters) -> Unit,
    onDismiss: () -> Unit,
) {
    var f by remember { mutableStateOf(initial) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val municipios = remember(homes) {
        homes.mapNotNull { it.main.municipio ?: it.main.place }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }
    }
    val preview = remember(f, homes) { homes.count { it.matches(f) } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Filtros", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { f = Filters(query = f.query) }) { Text("Limpiar") }
            }

            Section("Precio")
            val pMin = (f.priceMin ?: 0).toFloat()
            val pMax = (f.priceMax?.toFloat() ?: PRICE_MAX).coerceAtMost(PRICE_MAX)
            Text(
                "${if (f.priceMin == null) "Sin mínimo" else formatPrice(f.priceMin)} — ${if (f.priceMax == null) "sin máximo" else formatPrice(f.priceMax)}",
                style = MaterialTheme.typography.bodyMedium,
            )
            RangeSlider(
                value = pMin..pMax,
                onValueChange = { r ->
                    val lo = (r.start / 5000).roundToInt() * 5000
                    val hi = (r.endInclusive / 5000).roundToInt() * 5000
                    f = f.copy(priceMin = lo.takeIf { it > 0 }, priceMax = hi.takeIf { it < PRICE_MAX })
                },
                valueRange = 0f..PRICE_MAX,
            )

            Section("Superficie")
            val aMin = (f.areaMin ?: 0).toFloat()
            val aMax = (f.areaMax?.toFloat() ?: AREA_MAX).coerceAtMost(AREA_MAX)
            Text(
                "${f.areaMin ?: 0} m² — ${if (f.areaMax == null) "sin máximo" else "${f.areaMax} m²"}",
                style = MaterialTheme.typography.bodyMedium,
            )
            RangeSlider(
                value = aMin..aMax,
                onValueChange = { r ->
                    val lo = (r.start / 5).roundToInt() * 5
                    val hi = (r.endInclusive / 5).roundToInt() * 5
                    f = f.copy(areaMin = lo.takeIf { it > 0 }, areaMax = hi.takeIf { it < AREA_MAX })
                },
                valueRange = 0f..AREA_MAX,
            )
            Text(
                "Precio por m² máximo: ${f.pricePerM2Max?.let { "$it €/m²" } ?: "sin límite"}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = (f.pricePerM2Max?.toFloat() ?: PPM_MAX),
                onValueChange = { v ->
                    val x = (v / 50).roundToInt() * 50
                    f = f.copy(pricePerM2Max = x.takeIf { it < PPM_MAX })
                },
                valueRange = 500f..PPM_MAX,
            )

            Section("Habitaciones")
            ChipRow((0..5).map { if (it == 0) "Todas" else "$it+" }, listOf(if (f.roomsMin == 0) "Todas" else "${f.roomsMin}+")) { s ->
                f = f.copy(roomsMin = if (s == "Todas") 0 else s.removeSuffix("+").toInt())
            }
            Section("Baños")
            ChipRow((0..3).map { if (it == 0) "Todos" else "$it+" }, listOf(if (f.bathsMin == 0) "Todos" else "${f.bathsMin}+")) { s ->
                f = f.copy(bathsMin = if (s == "Todos") 0 else s.removeSuffix("+").toInt())
            }

            Section("Tipo de vivienda")
            ToggleChips(TYPE_LABELS, f.types) { f = f.copy(types = it) }

            Section("Estado")
            ToggleChips(CONDITION_LABELS, f.conditions) { f = f.copy(conditions = it) }

            Section("Debe tener")
            ToggleChips(FEATURE_LABELS, f.features) { f = f.copy(features = it) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Text("Excluir bajos y sótanos", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(checked = f.excludeGroundFloor, onCheckedChange = { f = f.copy(excludeGroundFloor = it) })
            }

            Section("Zona")
            Text(
                if (f.radiusKm == null) "Toda la provincia" else "A menos de ${f.radiusKm} km de Segovia capital",
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = (f.radiusKm ?: 80).toFloat(),
                onValueChange = { v -> val k = v.roundToInt(); f = f.copy(radiusKm = k.takeIf { it < 80 }) },
                valueRange = 2f..80f,
            )
            if (municipios.isNotEmpty()) {
                Text("Municipios", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                ToggleChips(municipios.take(40).associateWith { it }, f.municipios) { f = f.copy(municipios = it) }
            }

            Section("En coche, como mucho a…")
            DRIVE_LABELS.forEach { (k, label) ->
                val top = if (k == "madrid") 150 else 75
                val v = f.maxDrive[k]
                Text("$label: ${if (v == null) "sin límite" else "$v min"}", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = (v ?: top).toFloat(),
                    onValueChange = { x ->
                        val m = (x / 5).roundToInt() * 5
                        f = f.copy(maxDrive = if (m >= top) f.maxDrive - k else f.maxDrive + (k to m))
                    },
                    valueRange = 5f..top.toFloat(),
                )
            }

            Section("Con estos servicios cerca")
            ToggleChips(AROUND_LABELS, f.services) { f = f.copy(services = it) }
            Text("A menos de 1,2 km. En los anuncios sin calle se mide desde el centro del pueblo o barrio.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Section("Publicado")
            val dayOpts = linkedMapOf("Cualquier fecha" to null, "Últimas 24 h" to 1, "Últimos 3 días" to 3, "Última semana" to 7, "Último mes" to 30)
            ChipRow(dayOpts.keys.toList(), listOf((dayOpts.entries.firstOrNull { it.value == f.maxDays } ?: dayOpts.entries.first()).key)) { s ->
                f = f.copy(maxDays = dayOpts[s])
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Text("Solo con bajada de precio", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(checked = f.onlyDrops, onCheckedChange = { f = f.copy(onlyDrops = it) })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Más baratos que la media de su zona", style = MaterialTheme.typography.bodyLarge)
                    Text("Precio por m² por debajo de la mediana de pisos o casas de esa zona",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = f.belowZone, onCheckedChange = { f = f.copy(belowZone = it) })
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Text("Ocultar los que ya he visto", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(checked = f.hideSeen, onCheckedChange = { f = f.copy(hideSeen = it) })
            }
            if (f.bbox != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Text("Limitado a la zona elegida en el mapa", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    OutlinedButton(onClick = { f = f.copy(bbox = null) }) { Text("Quitar") }
                }
            }

            if (sources.isNotEmpty()) {
                Section("Fuentes")
                ToggleChips(sources.associate { it.id to it.name }, f.sources) { f = f.copy(sources = it) }
            }

            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { onApply(f); onDismiss() },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("Ver $preview viviendas") }
            Spacer(Modifier.height(12.dp))
            Spacer(Modifier.navigationBarsPadding())
        }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(14.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(12.dp))
    Text(title, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(6.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipRow(options: List<String>, selected: List<String>, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            FilterChip(
                selected = o in selected,
                onClick = { onSelect(o) },
                label = { Text(o) },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondary,
                    selectedLabelColor = MaterialTheme.colorScheme.onSecondary,
                ),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToggleChips(options: Map<String, String>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (k, label) ->
            FilterChip(
                selected = k in selected,
                onClick = { onChange(if (k in selected) selected - k else selected + k) },
                label = { Text(label) },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondary,
                    selectedLabelColor = MaterialTheme.colorScheme.onSecondary,
                ),
            )
        }
    }
}
