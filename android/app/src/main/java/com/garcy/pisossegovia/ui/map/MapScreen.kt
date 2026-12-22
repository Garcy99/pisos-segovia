package com.garcy.pisossegovia.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garcy.pisossegovia.MainViewModel
import com.garcy.pisossegovia.data.Home
import com.garcy.pisossegovia.data.SEGOVIA_LAT
import com.garcy.pisossegovia.data.SEGOVIA_LON
import com.garcy.pisossegovia.data.formatPrice
import com.garcy.pisossegovia.data.shortPrice
import com.garcy.pisossegovia.ui.common.FavButton
import com.garcy.pisossegovia.ui.common.Photo
import com.garcy.pisossegovia.ui.common.factsLine
import kotlinx.coroutines.delay
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import kotlin.math.cos
import kotlin.math.sin

/**
 * Mapa con mosaicos estándar de OpenStreetMap (no necesitan clave). Las chinchetas cercanas se
 * agrupan en un círculo con el número de viviendas; al tocarlo se acerca el mapa a ese grupo.
 */
@Composable
fun MapScreen(vm: MainViewModel, onOpen: (String) -> Unit) {
    val homes by vm.visible.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Home?>(null) }
    var moved by remember { mutableStateOf(false) }
    var viewTick by remember { mutableIntStateOf(0) }  // cambia al mover o hacer zoom: reagrupa
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 8.0
            maxZoomLevel = 19.0
            controller.setZoom(11.5)
            controller.setCenter(GeoPoint(SEGOVIA_LAT, SEGOVIA_LON))
        }
    }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        // los primeros eventos son del propio mapa al colocarse: no cuentan como "has movido el mapa"
        val readyAt = System.currentTimeMillis() + 2000
        val listener = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                if (System.currentTimeMillis() > readyAt) moved = true
                viewTick++; return false
            }
            override fun onZoom(event: ZoomEvent?): Boolean {
                if (System.currentTimeMillis() > readyAt) moved = true
                viewTick++; return false
            }
        }
        mapView.addMapListener(listener)
        onDispose {
            lifecycle.removeObserver(obs)
            mapView.removeMapListener(listener)
        }
    }
    val located = homes.filter { it.main.lat != null && it.main.lon != null }
    val favIds = user.favorites.keys

    // Reagrupar con un pequeño retardo tras mover el mapa (no en cada fotograma del gesto)
    var clusterTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(viewTick) {
        delay(180)
        clusterTick++
    }
    LaunchedEffect(clusterTick, located, favIds) {
        if (mapView.width == 0) delay(300)
        drawMarkers(mapView, located, favIds, onSelect = { selected = it }, onZoomTo = { box ->
            mapView.zoomToBoundingBox(box.increaseByScale(1.6f), true)
        })
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        Column(
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface, shadowElevation = 4.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${located.size} viviendas" + if (located.size < homes.size) " · ${homes.size - located.size} sin ubicar" else "",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 14.dp, end = if (user.filters.bbox != null) 0.dp else 14.dp, top = 8.dp, bottom = 8.dp),
                    )
                    if (user.filters.bbox != null) {
                        IconButton(onClick = { vm.setFilters(user.filters.copy(bbox = null)) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.Close, "Quitar zona del mapa", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            if (moved) {
                Spacer(Modifier.height(8.dp))
                ExtendedFloatingActionButton(
                    onClick = {
                        val b = mapView.boundingBox
                        vm.setFilters(user.filters.copy(bbox = listOf(b.latSouth, b.lonWest, b.latNorth, b.lonEast)))
                        moved = false
                        vm.message.value = "Lista y mapa limitados a esta zona"
                    },
                    icon = { Icon(Icons.Outlined.Search, null) },
                    text = { Text("Buscar en esta zona") },
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                )
            }
        }
        Text(
            "© OpenStreetMap",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
        )
        selected?.let { h ->
            val l = h.main
            Surface(
                shape = RoundedCornerShape(20.dp),
                shadowElevation = 8.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
                    .fillMaxWidth()
                    .clickable { onOpen(h.id) },
            ) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Photo(h.photos.firstOrNull(), Modifier.size(92.dp).clip(RoundedCornerShape(14.dp)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(formatPrice(l.price), style = MaterialTheme.typography.titleMedium)
                        Text("${l.typeLabel} en ${l.locationLabel}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium)
                        Text(factsLine(l), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            when (l.geo) {
                                "aprox" -> "Zona que indica la inmobiliaria (±200 m)"
                                "calle" -> "En ${l.street ?: "su calle"} (aproximada)"
                                else -> "Ubicación aproximada (${l.place})"
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        IconButton(onClick = { selected = null }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Outlined.Close, "Cerrar", modifier = Modifier.size(18.dp))
                        }
                        FavButton(h.all.any { it.id in favIds }, { vm.toggleFav(l) })
                    }
                }
            }
        }
    }
}

/** Agrupa las viviendas que caen a menos de ~56 dp en pantalla y dibuja una chincheta por grupo. */
private fun drawMarkers(
    mv: MapView,
    homes: List<Home>,
    favIds: Set<String>,
    onSelect: (Home) -> Unit,
    onZoomTo: (BoundingBox) -> Unit,
) {
    mv.overlays.removeAll { it is Marker }
    val proj = mv.projection
    val cell = 56 * mv.resources.displayMetrics.density
    val clusters = mutableListOf<MutableList<Pair<Home, GeoPoint>>>()
    val centers = mutableListOf<Point>()
    val maxZoom = mv.zoomLevelDouble >= 17.5
    for (h in homes) {
        val gp = spread(h)
        val p = proj.toPixels(gp, null)
        val idx = if (maxZoom) -1 else centers.indexOfFirst { c ->
            val dx = (c.x - p.x).toFloat()
            val dy = (c.y - p.y).toFloat()
            dx * dx + dy * dy < cell * cell
        }
        if (idx >= 0) clusters[idx].add(h to gp) else {
            clusters.add(mutableListOf(h to gp))
            centers.add(p)
        }
    }
    for (c in clusters) {
        val m = Marker(mv)
        m.infoWindow = null
        if (c.size == 1) {
            val (h, gp) = c[0]
            m.position = gp
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            m.icon = BitmapDrawable(mv.resources, pricePin(mv.context, shortPrice(h.main.price), h.all.any { it.id in favIds }))
            m.setOnMarkerClickListener { _, _ -> onSelect(h); true }
        } else {
            val lat = c.map { it.second.latitude }
            val lon = c.map { it.second.longitude }
            m.position = GeoPoint(lat.average(), lon.average())
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            m.icon = BitmapDrawable(mv.resources, clusterPin(mv.context, c.size))
            val box = BoundingBox(lat.max(), lon.max(), lat.min(), lon.min())
            m.setOnMarkerClickListener { _, _ -> onZoomTo(box); true }
        }
        mv.overlays.add(m)
    }
    mv.invalidate()
}

/** Los anuncios sin dirección exacta comparten el punto del pueblo/barrio: se reparten un poco. */
private fun spread(h: Home): GeoPoint {
    val l = h.main
    val lat = l.lat!!
    val lon = l.lon!!
    if (l.geo == "aprox") return GeoPoint(lat, lon)
    val seed = (h.id.hashCode() and 0x7fffffff)
    val angle = (seed % 360) * Math.PI / 180
    val r = (if (l.geo == "calle") 0.0002 else 0.0008) + (seed / 360 % 20) * (if (l.geo == "calle") 0.00002 else 0.00018)
    return GeoPoint(lat + r * sin(angle), lon + r * cos(angle) * 1.3)
}

private val pinCache = HashMap<String, Bitmap>()

private fun clusterPin(ctx: Context, n: Int): Bitmap {
    val key = "c$n"
    pinCache[key]?.let { return it }
    val d = ctx.resources.displayMetrics.density
    val size = ((if (n < 10) 34 else if (n < 100) 40 else 46) * d).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val r = size / 2f
    c.drawCircle(r, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55D85A30 })
    c.drawCircle(r, r, r - 4 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD85A30.toInt() })
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textSize = 13 * d; textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    c.drawText("$n", r, r - (text.descent() + text.ascent()) / 2, text)
    pinCache[key] = bmp
    return bmp
}

private fun pricePin(ctx: Context, text: String, fav: Boolean): Bitmap {
    val key = "$text|$fav"
    pinCache[key]?.let { return it }
    val d = ctx.resources.displayMetrics.density
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12.5f * d
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = if (fav) 0xFFFFFFFF.toInt() else 0xFF2C2C2A.toInt()
    }
    val label = if (fav) "♥ $text" else text
    val tw = paint.measureText(label)
    val padH = 9 * d
    val h = 26 * d
    val tail = 6 * d
    val w = tw + padH * 2
    val bmp = Bitmap.createBitmap((w + 2 * d).toInt(), (h + tail + 2 * d).toInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (fav) 0xFFD85A30.toInt() else 0xFFFFFFFF.toInt() }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.2f * d; color = if (fav) 0xFFD85A30.toInt() else 0xFFB4B2A9.toInt()
    }
    val rect = RectF(d, d, w + d, h + d)
    c.drawRoundRect(rect, h / 2, h / 2, bg)
    c.drawRoundRect(rect, h / 2, h / 2, stroke)
    val path = android.graphics.Path().apply {
        moveTo(rect.centerX() - tail, rect.bottom - 1)
        lineTo(rect.centerX(), rect.bottom + tail)
        lineTo(rect.centerX() + tail, rect.bottom - 1)
        close()
    }
    c.drawPath(path, bg)
    c.drawText(label, rect.left + padH, rect.centerY() - (paint.descent() + paint.ascent()) / 2, paint)
    pinCache[key] = bmp
    return bmp
}
