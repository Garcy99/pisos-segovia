package com.garcy.pisossegovia.ui.favorites

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garcy.pisossegovia.MainViewModel
import com.garcy.pisossegovia.data.CONDITION_LABELS
import com.garcy.pisossegovia.data.FEATURE_LABELS
import com.garcy.pisossegovia.data.Home
import com.garcy.pisossegovia.data.ZoneIndex
import com.garcy.pisossegovia.data.formatPrice
import com.garcy.pisossegovia.data.monthlyPayment
import com.garcy.pisossegovia.ui.common.Photo
import com.garcy.pisossegovia.ui.list.EmptyState
import kotlin.math.roundToInt

@Composable
fun CompareScreen(vm: MainViewModel, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val user by vm.user.collectAsStateWithLifecycle()
    vm.catalog.collectAsStateWithLifecycle().value
    val homes: List<Home> = user.compare.mapNotNull { vm.home(it) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
            Text("Comparar", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            if (homes.isNotEmpty()) TextButton(onClick = { vm.clearCompare() }) { Text("Vaciar") }
        }
        if (homes.size < 2) {
            EmptyState("Elige al menos dos viviendas",
                "En la ficha de cada una pulsa «Añadir al comparador». Puedes comparar hasta tres.")
            return@Column
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.width(LABEL_W))
            homes.forEach { h ->
                Column(Modifier.weight(1f).clickable { onOpen(h.id) }) {
                    Photo(h.photos.firstOrNull(), Modifier.fillMaxWidth().aspectRatio(1.2f).clip(RoundedCornerShape(12.dp)))
                    Text("${h.main.typeLabel} en ${h.main.place ?: "Segovia"}", style = MaterialTheme.typography.labelLarge,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        val calc = user.calc
        val rows: List<Pair<String, (Home) -> String>> = listOf(
            "Precio" to { h -> formatPrice(h.main.price) },
            "€/m²" to { h -> h.main.pricePerM2?.let { "$it" } ?: "—" },
            "Frente a la zona" to { h -> ZoneIndex.diffPct(h.main)?.let { if (it <= 0) "$it %" else "+$it %" } ?: "—" },
            "Cuota/mes" to { h ->
                h.main.price?.let { p -> formatPrice(monthlyPayment(p * (1 - calc.downPct / 100.0), calc.rate, calc.years).roundToInt()) } ?: "—"
            },
            "Metros" to { h -> h.main.area?.let { "$it m²" } ?: "—" },
            "Habitaciones" to { h -> h.main.rooms?.toString() ?: "—" },
            "Baños" to { h -> h.main.baths?.toString() ?: "—" },
            "Planta" to { h -> h.main.floor ?: "—" },
            "Estado" to { h -> h.main.condition?.let { CONDITION_LABELS[it] } ?: "—" },
            "Parcela" to { h -> h.main.plot?.let { "$it m²" } ?: "—" },
            "Distancia" to { h -> h.main.km?.let { "${it.roundToInt()} km" } ?: "—" },
            "Al AVE" to { h -> h.main.drive["ave"]?.let { "$it min" } ?: "—" },
            "A Madrid" to { h -> h.main.drive["madrid"]?.let { "$it min" } ?: "—" },
            "m² Catastro" to { h -> user.catastro[h.main.id]?.area?.let { "$it m²" } ?: "—" },
            "Anunciado" to { h -> "${h.main.daysSinceFirstSeen()} días" },
            "Bajada" to { h -> h.main.priceChange?.takeIf { it < 0 }?.let { formatPrice(-it) } ?: "—" },
        )
        Spacer(Modifier.height(10.dp))
        rows.forEachIndexed { i, (label, value) ->
            CompareRow(label, homes.map(value), i % 2 == 0)
        }
        val feats = FEATURE_LABELS.keys.filter { k -> homes.any { k in it.main.features } }
        if (feats.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            feats.forEachIndexed { i, k ->
                CompareRow(FEATURE_LABELS[k] ?: k, homes.map { if (k in it.main.features) "Sí" else "—" }, i % 2 == 0)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

private val LABEL_W = 96.dp

@Composable
private fun CompareRow(label: String, values: List<String>, shaded: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (shaded) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.background)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(LABEL_W))
        // destacar el mejor precio y €/m² (el más bajo)
        val nums = values.map { v -> v.filter { it.isDigit() }.toLongOrNull() }
        val best = if (label in setOf("Precio", "€/m²", "Cuota/mes") && nums.all { it != null }) nums.minByOrNull { it!! } else null
        values.forEachIndexed { i, v ->
            Text(v, style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (best != null && nums[i] == best) FontWeight.SemiBold else FontWeight.Normal,
                color = if (best != null && nums[i] == best) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f))
        }
    }
}
