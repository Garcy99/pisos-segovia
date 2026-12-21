package com.garcy.pisossegovia.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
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
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import kotlin.math.cos
import kotlin.math.sin

private val CartoVoyager = XYTileSource(
    "CartoVoyager", 1, 19, 256, ".png",
    arrayOf(
        "https://a.basemaps.cartocdn.com/rastertiles/voyager/",
        "https://b.basemaps.cartocdn.com/rastertiles/voyager/",
        "https://c.basemaps.cartocdn.com/rastertiles/voyager/",
    ),
    "© OpenStreetMap contributors © CARTO",
)

@Composable
fun MapScreen(vm: MainViewModel, onOpen: (String) -> Unit) {
    val homes by vm.visible.collectAsStateWithLifecycle()
    val user by vm.user.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Home?>(null) }
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapView(ctx).apply {
            setTileSource(CartoVoyager)
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 8.0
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
        onDispose { lifecycle.removeObserver(obs) }
    }
    val located = homes.filter { it.main.lat != null && it.main.lon != null }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize(),
            update = { mv ->
                mv.overlays.removeAll { it is Marker }
                located.forEach { h ->
                    val l = h.main
                    val (lat, lon) = spread(h)
                    val m = Marker(mv)
                    m.position = GeoPoint(lat, lon)
                    m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    m.icon = BitmapDrawable(mv.resources, pricePin(mv.context, shortPrice(l.price), h.all.any { it.id in user.favorites }))
                    m.infoWindow = null
                    m.setOnMarkerClickListener { _, _ -> selected = h; true }
                    mv.overlays.add(m)
                }
                mv.invalidate()
            },
        )
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 4.dp,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 10.dp),
        ) {
            Text(
                "${located.size} viviendas en el mapa" + if (located.size < homes.size) " · ${homes.size - located.size} sin ubicar" else "",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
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
                        Text(if (l.geo == "exacta") "Ubicación del anuncio" else "Ubicación aproximada (${l.place})",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                    }
                    FavButton(h.all.any { it.id in user.favorites }, { vm.toggleFav(l) })
                }
            }
        }
    }
}

/** Los anuncios sin dirección exacta comparten el punto del pueblo/barrio: se reparten en espiral. */
private fun spread(h: Home): Pair<Double, Double> {
    val l = h.main
    val lat = l.lat!!
    val lon = l.lon!!
    if (l.geo == "exacta") return lat to lon
    val seed = (h.id.hashCode() and 0x7fffffff)
    val angle = (seed % 360) * Math.PI / 180
    val r = 0.0008 + (seed / 360 % 20) * 0.00018
    return (lat + r * sin(angle)) to (lon + r * cos(angle) * 1.3)
}

private val pinCache = HashMap<String, Bitmap>()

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
