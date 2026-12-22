package com.garcy.pisossegovia.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.garcy.pisossegovia.data.AROUND_LABELS
import com.garcy.pisossegovia.data.Catastro
import com.garcy.pisossegovia.data.CatastroInfo
import com.garcy.pisossegovia.data.CatastroResult
import com.garcy.pisossegovia.data.CatastroUnit
import com.garcy.pisossegovia.data.DRIVE_LABELS
import com.garcy.pisossegovia.data.Listing
import com.garcy.pisossegovia.data.ZoneIndex
import com.garcy.pisossegovia.data.nearest
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val ES = Locale("es", "ES")

@Composable
private fun Box(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) { content() }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(118.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))

/** Servicios cercanos y tiempo en coche. */
@Composable
fun AroundSection(l: Listing) {
    Text("Alrededores", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Box {
        DRIVE_LABELS.forEach { (k, label) -> l.drive[k]?.let { Line(label, if (it < 1) "menos de 1 min en coche" else "$it min en coche") } }
        AROUND_LABELS.forEach { (k, label) ->
            l.nearest(k)?.let { (km, name) ->
                Line(label, String.format(ES, "%.1f km", km) + if (name.isNotBlank()) " · $name" else "")
            }
        }
        Note(
            when (l.geo) {
                "calle" -> "Medido desde la calle del anuncio."
                "aprox" -> "Medido desde la zona que indica la inmobiliaria (unos 200 m de margen)."
                else -> "Medido desde el centro de ${l.place}: el anuncio no dice la calle, así que la distancia real puede variar bastante."
            } + " Distancias en línea recta; coche sin tráfico. Datos de OpenStreetMap, que puede no tener todos los servicios.",
        )
    }
}

/** Precio real de venta (Notariado) que el usuario consulta y apunta: su web no permite redistribuirlo. */
@Composable
fun RealPriceSection(l: Listing, saved: Int?, onSave: (Int?) -> Unit) {
    val ppm = l.pricePerM2 ?: return
    val ctx = LocalContext.current
    val town = l.municipio ?: l.place ?: return
    val house = ZoneIndex.group(l.type) == "casa"
    val kind = if (house) "casas" else "pisos"
    val the = if (house) "las casas" else "los pisos"
    val all = if (house) "todas las" else "todos los"
    var text by remember(saved) { mutableStateOf(saved?.toString() ?: "") }
    Text("Precio real de venta", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Box {
        if (saved != null && saved > 0) {
            val d = ((ppm - saved) * 100.0 / saved).roundToInt()
            Text(
                if (d > 0) "Pide un $d % más de lo que se paga" else if (d < 0) "Pide un ${-d} % menos de lo que se paga" else "Pide lo que se paga",
                style = MaterialTheme.typography.titleMedium,
            )
            Text("$ppm €/m² frente a $saved €/m² de media en $kind de $town, según lo que hayas apuntado.", style = MaterialTheme.typography.bodyMedium)
        } else {
            Text("Mira en el portal del Notariado a cuánto se escrituran de verdad $the de $town y apúntalo aquí. Vale para $all de ese municipio.",
                style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedTextField(text, { text = it.filter(Char::isDigit).take(5) }, label = { Text("€/m² según notarios") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            Button(onClick = { onSave(text.toIntOrNull()) }, enabled = text != (saved?.toString() ?: "")) { Text("Guardar") }
            OutlinedButton(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.penotariado.com/inmobiliario/buscador-precio-vivienda")))
            }) { Text("Abrir portal") }
        }
        Note("Solo se guarda en tu móvil.")
    }
}

/** Metros y año oficiales. El usuario aporta la dirección (la da la inmobiliaria) o la referencia. */
@Composable
fun CatastroSection(l: Listing, saved: CatastroInfo?, onSave: (CatastroInfo?) -> Unit) {
    val scope = rememberCoroutineScope()
    val town = l.municipio ?: l.place ?: "Segovia"
    var street by remember(l.id) { mutableStateOf("") }
    var number by remember(l.id) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var streets by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var units by remember { mutableStateOf<List<CatastroUnit>>(emptyList()) }

    fun run(block: suspend () -> CatastroResult?) {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                when (val r = block()) {
                    is CatastroResult.Detail -> { units = emptyList(); streets = emptyList(); onSave(r.info) }
                    is CatastroResult.Units -> { streets = emptyList(); units = r.units }
                    is CatastroResult.Failure -> error = r.msg
                    null -> {}
                }
            } catch (e: java.io.IOException) {
                error = "No se pudo consultar el Catastro: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    fun search() = run {
        units = emptyList(); streets = emptyList()
        if (Catastro.isRc(street)) return@run Catastro.byRc(street)
        val found = Catastro.streets(town, street)
        val exact = found.filter { it.second == Catastro.plain(street) }
        val pick = exact.singleOrNull() ?: found.singleOrNull()
        when {
            found.isEmpty() -> CatastroResult.Failure("No hay ninguna calle con ese nombre en $town. Prueba con una sola palabra, sin «calle».")
            pick != null -> Catastro.byAddress(town, pick.first, pick.second, number)
            else -> { streets = found.take(12); null }
        }
    }

    Text("Comprobar en el Catastro", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    Box {
        if (saved != null) {
            saved.area?.let { Line("Metros oficiales", "$it m² construidos") }
            saved.year?.let { Line("Año", "$it") }
            if (saved.use.isNotBlank()) Line("Uso", saved.use)
            Line("Dirección", saved.address)
            Line("Referencia", saved.rc)
            val a = l.area
            if (a != null && saved.area != null && saved.area > 0) {
                val d = ((a - saved.area) * 100.0 / saved.area).roundToInt()
                Text(
                    if (abs(d) <= 10) "Los metros del anuncio ($a m²) cuadran con el Catastro."
                    else "El anuncio dice $a m²: un ${abs(d)} % ${if (d > 0) "más" else "menos"} que el Catastro. Pregunta por la diferencia.",
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp),
                    color = if (abs(d) <= 10) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                )
            }
            Note("Los metros del Catastro pueden incluir parte de las zonas comunes o anexos.")
            TextButton(onClick = { onSave(null) }) { Text("Consultar otra dirección") }
            return@Box
        }
        Text("Los anuncios no dan la dirección exacta. Pídesela a la inmobiliaria y compara aquí los metros y el año con los oficiales.",
            style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(street, { street = it }, label = { Text("Calle o referencia catastral") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = if (Catastro.isRc(street)) ImeAction.Search else ImeAction.Next),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedTextField(number, { number = it.filter(Char::isDigit).take(4) }, label = { Text("Número") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (street.length >= 3 && number.isNotBlank()) search() }), modifier = Modifier.width(120.dp))
            Button(onClick = { search() }, enabled = !busy && (Catastro.isRc(street) || (street.length >= 3 && number.isNotBlank())),
                modifier = Modifier.padding(top = 12.dp)) { Text(if (busy) "Buscando…" else "Buscar") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp)) }
        if (streets.isNotEmpty()) {
            Note("¿Cuál es la calle?")
            streets.forEach { (k, n) ->
                Text("$k $n", color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth()
                    .clickable { run { Catastro.byAddress(town, k, n, number) } }.padding(vertical = 10.dp))
            }
        }
        if (units.isNotEmpty()) {
            Note("Elige la vivienda (${units.size}):")
            units.take(60).forEach { u ->
                Text(u.label, color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth()
                    .clickable { run { Catastro.byRc(u.rc) } }.padding(vertical = 10.dp))
            }
        }
    }
}
