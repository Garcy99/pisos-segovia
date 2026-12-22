package com.garcy.pisossegovia.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import com.garcy.pisossegovia.data.Home
import com.garcy.pisossegovia.data.Listing
import com.garcy.pisossegovia.data.formatPrice
import com.garcy.pisossegovia.data.ZoneIndex
import com.garcy.pisossegovia.ui.theme.Coral
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun Photo(url: String?, modifier: Modifier = Modifier) {
    val bg = MaterialTheme.colorScheme.surfaceVariant
    if (url == null) {
        Box(modifier.background(bg), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Home, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(40.dp))
        }
        return
    }
    SubcomposeAsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(bg),
        error = {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Home, null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(40.dp))
            }
        },
    )
}

@Composable
fun Pill(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier) {
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(50), modifier = modifier) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp))
    }
}

@Composable
fun FavButton(isFav: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.92f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (isFav) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = if (isFav) "Quitar de favoritos" else "Guardar en favoritos",
            tint = Coral,
            modifier = Modifier.size(20.dp),
        )
    }
}

fun factsLine(l: Listing): String = listOfNotNull(
    l.rooms?.let { if (it == 1) "1 hab" else "$it hab" },
    l.baths?.let { if (it == 1) "1 baño" else "$it baños" },
    l.area?.let { "$it m²" },
    l.floor?.takeIf { it.isNotBlank() }?.let { f -> if (f.first().isDigit()) "${f.trimEnd('ª')}ª planta" else f.replaceFirstChar { it.uppercase() } },
).joinToString(" · ")

@Composable
fun PriceChange(l: Listing, modifier: Modifier = Modifier) {
    val ch = l.priceChange ?: return
    if (ch == 0) return
    val first = l.history.first().second
    val pct = (abs(ch) * 100.0 / first).roundToInt().coerceAtLeast(1)
    val down = ch < 0
    Pill(
        if (down) "↓ $pct%" else "↑ $pct%",
        if (down) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
        if (down) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        modifier,
    )
}

/** Tarjeta del catálogo con foto grande (estilo A). */
@Composable
fun HomeCard(
    home: Home,
    isFav: Boolean,
    isNew: Boolean,
    onClick: () -> Unit,
    onFav: () -> Unit,
    modifier: Modifier = Modifier,
    seen: Boolean = false,
) {
    val l = home.main
    Column(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10.5f)
                .clip(RoundedCornerShape(18.dp)),
        ) {
            Photo(home.photos.firstOrNull(), Modifier.fillMaxSize())
            Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (isNew) Pill("Nuevo", Color.White, Coral)
                if (!l.active) Pill("Retirado", Color.White, MaterialTheme.colorScheme.error)
                if (seen && !isNew) Pill("Visto", Color.White.copy(alpha = 0.9f), Color(0xFF5F5E5A))
            }
            FavButton(isFav, onFav, Modifier.align(Alignment.TopEnd).padding(8.dp))
            if (home.photos.size > 1) {
                Row(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, null, tint = Color.White, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("${home.photos.size}", color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatPrice(l.price), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(8.dp))
            PriceChange(l)
            Spacer(Modifier.width(6.dp))
            ZoneBadge(l)
            Spacer(Modifier.weight(1f))
            l.pricePerM2?.let {
                Text("$it €/m²", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (l.priceDoubt != null) {
            Text("Precio sin confirmar: revísalo en el anuncio", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        }
        Text(
            "${l.typeLabel} en ${l.locationLabel}",
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val facts = factsLine(l)
        if (facts.isNotEmpty()) {
            Text(facts, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            buildString {
                append(home.sourceNames.first())
                if (home.sourceNames.size > 1) append(" + ${home.sourceNames.size - 1} más")
                l.km?.let { if (it >= 1) append(" · a ${it.roundToInt()} km de Segovia") }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
            fontWeight = FontWeight.Normal,
        )
    }
}


/** "12 % bajo media" / "8 % sobre media" respecto al €/m² mediano de su zona. */
@Composable
fun ZoneBadge(l: Listing, modifier: Modifier = Modifier) {
    val d = ZoneIndex.diffPct(l) ?: return
    if (kotlin.math.abs(d) < 5) return
    val cheap = d < 0
    Pill(
        if (cheap) "${-d} % bajo media" else "$d % sobre media",
        if (cheap) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        if (cheap) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier,
    )
}
