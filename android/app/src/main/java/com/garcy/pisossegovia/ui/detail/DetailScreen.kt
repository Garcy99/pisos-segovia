package com.garcy.pisossegovia.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Bathtub
import androidx.compose.material.icons.outlined.Bed
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SquareFoot
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garcy.pisossegovia.MainViewModel
import com.garcy.pisossegovia.data.CONDITION_LABELS
import com.garcy.pisossegovia.data.FEATURE_LABELS
import com.garcy.pisossegovia.data.Home
import com.garcy.pisossegovia.data.Listing
import com.garcy.pisossegovia.data.VisitStatus
import com.garcy.pisossegovia.data.formatPrice
import com.garcy.pisossegovia.ui.common.FavButton
import com.garcy.pisossegovia.ui.common.Photo
import com.garcy.pisossegovia.ui.common.PriceChange
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(vm: MainViewModel, id: String, onBack: () -> Unit, onCompare: () -> Unit = {}) {
    androidx.compose.runtime.LaunchedEffect(id) { vm.markSeen(id) }
    val user by vm.user.collectAsStateWithLifecycle()
    vm.catalog.collectAsStateWithLifecycle().value  // recomponer cuando llegue un catálogo nuevo
    val home: Home = vm.home(id) ?: run {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Este anuncio ya no está en el catálogo") }
        return
    }
    val l = home.main
    val ctx = LocalContext.current
    val fav = home.all.firstNotNullOfOrNull { user.favorites[it.id] }
    var viewer by remember { mutableStateOf<Int?>(null) }
    var descOpen by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // ---------- fotos
            val photos = home.photos
            val pager = rememberPagerState { photos.size.coerceAtLeast(1) }
            Box(Modifier.fillMaxWidth().height(320.dp)) {
                HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                    Photo(photos.getOrNull(page), Modifier.fillMaxSize().clickable { if (photos.isNotEmpty()) viewer = page })
                }
                if (photos.size > 1) {
                    Text(
                        "${pager.currentPage + 1}/${photos.size}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", onBack)
                    Spacer(Modifier.weight(1f))
                    RoundIcon(Icons.Outlined.Share, "Compartir") {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "${l.title} · ${formatPrice(l.price)}\n${l.url}")
                        }
                        ctx.startActivity(Intent.createChooser(send, "Compartir anuncio"))
                    }
                    Spacer(Modifier.width(8.dp))
                    FavButton(fav != null, { vm.toggleFav(l) })
                }
            }

            Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                // ---------- precio y título
                if (!l.active) {
                    Text("Anuncio retirado${l.removedAt?.let { " el $it" } ?: ""}", color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelLarge)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatPrice(l.price), style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.width(10.dp))
                    PriceChange(l)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    l.pricePerM2?.let {
                        Text("$it €/m²", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                    }
                    com.garcy.pisossegovia.ui.common.ZoneBadge(l)
                }
                if (l.priceDoubt != null) {
                    Text("Precio sin confirmar (${l.priceDoubt}). Compruébalo en el anuncio original.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(6.dp))
                Text(l.title, style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Icon(Icons.Outlined.Place, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        (l.street?.let { "${it.replaceFirstChar { c -> c.uppercase() }}, " } ?: "") +
                            l.locationLabel + (l.km?.let { if (it >= 1) " · a ${it.roundToInt()} km de Segovia" else "" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // ---------- datos clave
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Fact(Icons.Outlined.Bed, l.rooms?.toString() ?: "—", "hab.", Modifier.weight(1f))
                    Fact(Icons.Outlined.Bathtub, l.baths?.toString() ?: "—", "baños", Modifier.weight(1f))
                    Fact(Icons.Outlined.SquareFoot, l.area?.toString() ?: "—", "m²", Modifier.weight(1f))
                    Fact(Icons.Outlined.Layers, l.floor?.takeIf { it.isNotBlank() }?.let { if (it.first().isDigit()) "${it.trimEnd('ª')}ª" else it.take(6) } ?: "—", "planta", Modifier.weight(1f))
                }
                val extra = listOfNotNull(
                    l.areaUseful?.let { "$it m² útiles" },
                    l.plot?.let { "Parcela de $it m²" },
                    l.condition?.let { CONDITION_LABELS[it] },
                    l.typeLabel,
                )
                if (extra.isNotEmpty() || l.features.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (extra + l.features.mapNotNull { FEATURE_LABELS[it] }).forEach {
                            AssistChip(onClick = {}, label = { Text(it) }, shape = RoundedCornerShape(50))
                        }
                    }
                }

                // ---------- historial de precio
                if (l.history.size >= 2) {
                    Divider()
                    Text("Historial de precio", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    PriceChart(l.history.map { it.second }, Modifier.fillMaxWidth().height(110.dp))
                    l.history.reversed().forEach { (d, p) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text(d, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            Text(formatPrice(p), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                MarketTime(home)

                // ---------- frente a la zona y calculadora
                if (l.pricePerM2 != null && com.garcy.pisossegovia.data.ZoneIndex.refFor(l) != null) {
                    Divider()
                    ZoneSection(l)
                }
                if (l.pricePerM2 != null && (l.municipio ?: l.place) != null) {
                    val key = com.garcy.pisossegovia.data.ZoneIndex.group(l.type) + "|" + (l.municipio ?: l.place)
                    Divider()
                    RealPriceSection(l, user.realPrices[key]) { vm.setRealPrice(key, it) }
                }
                if (l.near.isNotEmpty() || l.drive.isNotEmpty()) {
                    Divider()
                    AroundSection(l)
                }
                Divider()
                CatastroSection(l, user.catastro[l.id]) { vm.setCatastro(l.id, it) }
                if (l.price != null) {
                    Divider()
                    Calculator(l, user.calc) { vm.setCalc(it) }
                }

                // ---------- descripción
                val desc = home.all.mapNotNull { it.desc }.maxByOrNull { it.length }
                if (desc != null) {
                    Divider()
                    Text("Descripción", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        desc,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = if (descOpen) Int.MAX_VALUE else 7,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (desc.length > 350) {
                        TextButton(onClick = { descOpen = !descOpen }) { Text(if (descOpen) "Ver menos" else "Ver más") }
                    }
                }

                // ---------- fuentes
                Divider()
                Text(if (home.all.size > 1) "Anunciado en ${home.all.size} sitios" else "Anuncio original", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                home.all.forEach { s -> SourceRow(s) { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.url))) } }

                // ---------- mis notas
                Divider()
                Text("Mi seguimiento", style = MaterialTheme.typography.titleMedium)
                if (fav == null) {
                    Text(
                        "Guárdalo en favoritos para marcar llamadas, visitas y notas, y para recibir avisos si baja de precio.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                    OutlinedButton(onClick = { vm.toggleFav(l) }) { Text("Guardar en favoritos") }
                } else {
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VisitStatus.entries.forEach { st ->
                            FilterChip(
                                selected = fav.status == st,
                                onClick = { vm.editFav(fav.id) { it.copy(status = st) } },
                                label = { Text(st.label) },
                                shape = RoundedCornerShape(50),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            )
                        }
                    }
                    var note by remember(fav.id) { mutableStateOf(fav.note) }
                    VisitPicker(fav, l) { v -> vm.editFav(fav.id) { f -> f.copy(visitDate = v, status = if (v.isNotBlank() && f.status == VisitStatus.INTERESA) VisitStatus.VISITA else f.status) } }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it; vm.editFav(fav.id) { f -> f.copy(note = it) } },
                        label = { Text("Notas") },
                        placeholder = { Text("Teléfono, qué preguntar, impresiones…") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }

                Spacer(Modifier.height(18.dp))
                val inCompare = home.id in user.compare
                OutlinedButton(onClick = { vm.toggleCompare(home.id) }) {
                    Text(if (inCompare) "Quitar del comparador (${user.compare.size}/3)" else "Añadir al comparador (${user.compare.size}/3)")
                }
                if (user.compare.size >= 2) {
                    TextButton(onClick = onCompare) { Text("Ver comparación") }
                }
                TextButton(onClick = { vm.hide(home.id); onBack() }) {
                    Icon(Icons.Outlined.VisibilityOff, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("No me interesa (ocultar de la lista)")
                }
                Spacer(Modifier.navigationBarsPadding().height(16.dp))
            }
        }
    }

    viewer?.let { start ->
        PhotoViewer(home.photos, start) { viewer = null }
    }
}

@Composable
private fun Divider() {
    Spacer(Modifier.height(18.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun RoundIcon(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.92f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = Color(0xFF2C2C2A), modifier = Modifier.size(20.dp)) }
}

@Composable
private fun Fact(icon: ImageVector, value: String, label: String, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(14.dp), modifier = modifier) {
        Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SourceRow(s: Listing, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(s.srcName, style = MaterialTheme.typography.titleSmall)
            Text(
                (if (s.srcKind == "portal") "Portal" else "Inmobiliaria") + " · " + formatPrice(s.price),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("Abrir", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun PriceChart(values: List<Int>, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        val min = values.min().toFloat()
        val max = values.max().toFloat()
        val span = (max - min).takeIf { it > 0 } ?: 1f
        val pad = 8.dp.toPx()
        val w = size.width - pad * 2
        val h = size.height - pad * 2
        drawLine(grid, Offset(pad, size.height - pad), Offset(size.width - pad, size.height - pad), 1.dp.toPx())
        val pts = values.mapIndexed { i, v ->
            Offset(pad + w * (if (values.size == 1) 0.5f else i / (values.size - 1f)), pad + h * (1 - (v - min) / span))
        }
        val path = Path().apply {
            pts.forEachIndexed { i, p ->
                if (i == 0) moveTo(p.x, p.y) else {
                    lineTo(p.x, pts[i - 1].y)  // escalón: el precio se mantiene hasta el cambio
                    lineTo(p.x, p.y)
                }
            }
        }
        drawPath(path, line, style = Stroke(width = 2.5.dp.toPx()))
        pts.forEach { drawCircle(line, 4.dp.toPx(), it) }
    }
}

@Composable
private fun PhotoViewer(photos: List<String>, start: Int, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val pager = rememberPagerState(initialPage = start) { photos.size }
            HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                coil.compose.AsyncImage(
                    model = photos[page], contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Text(
                "${pager.currentPage + 1}/${photos.size}", color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(16.dp),
            )
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(6.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Cerrar", tint = Color.White)
            }
        }
    }
}
