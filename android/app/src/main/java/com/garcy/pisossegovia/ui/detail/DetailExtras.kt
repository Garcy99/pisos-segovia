package com.garcy.pisossegovia.ui.detail

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.garcy.pisossegovia.data.CalcPrefs
import com.garcy.pisossegovia.data.Favorite
import com.garcy.pisossegovia.data.Home
import com.garcy.pisossegovia.data.Listing
import com.garcy.pisossegovia.data.ZoneIndex
import com.garcy.pisossegovia.data.formatPrice
import com.garcy.pisossegovia.data.monthlyPayment
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val ES = Locale("es", "ES")

private fun pct(v: Double): String = String.format(ES, if (v % 1.0 == 0.0) "%.0f %%" else "%.1f %%", v)

/** "En el catálogo desde el 3 dic (19 días) · ha bajado un 6 % desde entonces". */
@Composable
fun MarketTime(home: Home) {
    val first = runCatching { LocalDate.parse(home.firstSeen) }.getOrNull() ?: return
    val days = ChronoUnit.DAYS.between(first, LocalDate.now())
    val l = home.main
    val parts = mutableListOf(
        "En el catálogo desde el ${first.format(DateTimeFormatter.ofPattern("d MMM yyyy", ES))}" +
            when (days) { 0L -> " (hoy)"; 1L -> " (ayer)"; else -> " ($days días)" },
    )
    l.priceChange?.let { ch ->
        val pct = (abs(ch) * 100.0 / l.history.first().second).roundToInt()
        if (ch < 0) parts += "ha bajado un $pct % desde entonces"
        if (ch > 0) parts += "ha subido un $pct % desde entonces"
    }
    if (l.srcKind == "portal" && l.lastSeen.isNotEmpty()) parts += "última alerta: ${l.lastSeen}"
    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp))
    if (days >= 90) {
        Text("Lleva mucho tiempo anunciado: suele haber margen para negociar.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
    }
}

/** Precio por m² frente a la mediana de pisos (o casas) de su zona. */
@Composable
fun ZoneSection(l: Listing) {
    val ppm = l.pricePerM2 ?: return
    val ref = ZoneIndex.refFor(l) ?: return
    val d = ZoneIndex.diffPct(l) ?: return
    val kind = if (ZoneIndex.group(l.type) == "casa") "casas" else "pisos"
    Text("Precio frente a la zona", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    when {
                        d <= -5 -> "${-d} % más barato"
                        d >= 5 -> "$d % más caro"
                        else -> "En la media"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = if (d <= -5) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                "$ppm €/m² frente a una mediana de ${ref.medianPpm} €/m² en $kind de ${ref.label} (${ref.samples} anuncios).",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Orientativo: compara precios pedidos, no de venta, y no tiene en cuenta estado ni extras.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** Calculadora de compra: entrada, hipoteca, cuota y gastos aproximados. */
@Composable
fun Calculator(l: Listing, prefs: CalcPrefs, onChange: (CalcPrefs) -> Unit) {
    val price = l.price ?: return
    var p by remember(prefs) { mutableStateOf(prefs) }
    val isNew = l.condition == "obra_nueva"
    val taxes = price * (if (isNew) p.newTaxPct else p.taxPct) / 100
    val fees = price * p.feesPct / 100
    val down = price * p.downPct / 100.0
    val loan = price - down
    val monthly = monthlyPayment(loan, p.rate, p.years)
    val cash = down + taxes + fees
    fun eur(v: Double) = formatPrice(v.roundToInt())

    Text("Calculadora de compra", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(eur(monthly), style = MaterialTheme.typography.headlineSmall)
                Text(" /mes", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("Necesitas ahorrado unos ${eur(cash)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            CalcRow("Entrada (${p.downPct} %)", eur(down))
            CalcRow(if (isNew) "IVA y AJD (${pct(p.newTaxPct)})" else "Impuesto ITP (${pct(p.taxPct)})", eur(taxes))
            CalcRow("Notaría, registro, gestoría (${pct(p.feesPct)})", eur(fees))
            CalcRow("Hipoteca", eur(loan))
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SliderRow("Entrada", "${p.downPct} %", p.downPct.toFloat(), 0f..50f) { p = p.copy(downPct = it.roundToInt()) }
            SliderRow("Interés", String.format(ES, "%.2f %%", p.rate), p.rate.toFloat(), 0.5f..6f) {
                p = p.copy(rate = (it * 20).roundToInt() / 20.0)
            }
            SliderRow("Plazo", "${p.years} años", p.years.toFloat(), 5f..40f) { p = p.copy(years = it.roundToInt()) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Cifras orientativas. El impuesto depende de tu situación (en Castilla y León hay tipos reducidos para jóvenes, familias numerosas…): ajústalo con tu gestor.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
            if (p != prefs) {
                TextButton(onClick = { onChange(p) }) { Text("Usar estos valores por defecto") }
            }
        }
    }
}

@Composable
private fun CalcRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SliderRow(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp))
        Slider(value = v.coerceIn(range), onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(76.dp).padding(start = 6.dp))
    }
}

private val VISIT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val VISIT_SHOW = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM, HH:mm", ES)

fun parseVisit(s: String): LocalDateTime? = runCatching { LocalDateTime.parse(s, VISIT_FMT) }.getOrNull()

/** Fecha y hora de la visita con los selectores del sistema, y botón para pasarla al calendario. */
@Composable
fun VisitPicker(fav: Favorite, l: Listing, onChange: (String) -> Unit) {
    val ctx = LocalContext.current
    val dt = parseVisit(fav.visitDate)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
        Icon(Icons.Outlined.Event, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(
            when {
                dt != null -> dt.format(VISIT_SHOW).replaceFirstChar { it.uppercase() }
                fav.visitDate.isNotBlank() -> fav.visitDate
                else -> "Sin visita programada"
            },
            style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        OutlinedButton(onClick = { pickVisit(ctx, dt) { onChange(it.format(VISIT_FMT)) } }) {
            Text(if (dt == null) "Programar visita" else "Cambiar")
        }
        if (dt != null) {
            OutlinedButton(onClick = { addToCalendar(ctx, l, dt) }) {
                Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Al calendario")
            }
            TextButton(onClick = { onChange("") }) { Text("Quitar") }
        }
    }
}

private fun pickVisit(ctx: Context, current: LocalDateTime?, onPicked: (LocalDateTime) -> Unit) {
    val start = current ?: LocalDateTime.now().plusDays(1).withHour(10).withMinute(0)
    DatePickerDialog(ctx, { _, y, m, d ->
        TimePickerDialog(ctx, { _, h, min ->
            onPicked(LocalDateTime.of(y, m + 1, d, h, min))
        }, start.hour, start.minute, true).show()
    }, start.year, start.monthValue - 1, start.dayOfMonth).show()
}

private fun addToCalendar(ctx: Context, l: Listing, dt: LocalDateTime) {
    val begin = dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val intent = Intent(Intent.ACTION_INSERT)
        .setData(CalendarContract.Events.CONTENT_URI)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + 45 * 60 * 1000)
        .putExtra(CalendarContract.Events.TITLE, "Visita: ${l.typeLabel} en ${l.place ?: "Segovia"}")
        .putExtra(CalendarContract.Events.EVENT_LOCATION, listOfNotNull(l.street, l.place, "Segovia").joinToString(", "))
        .putExtra(CalendarContract.Events.DESCRIPTION, "${formatPrice(l.price)} · ${l.srcName}\n${l.url}")
    runCatching { ctx.startActivity(intent) }
}
