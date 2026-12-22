package com.garcy.pisossegovia.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Serializable
data class Catalog(
    val version: Int = 1,
    val generated: String = "",
    val today: String = "",
    val sources: List<Source> = emptyList(),
    val alerts: List<SourceAlert> = emptyList(),
    val audit: Audit? = null,
    val listings: List<Listing> = emptyList(),
)

/** Aviso del control de calidad: una web falla o ha cambiado. */
@Serializable
data class SourceAlert(val source: String, val name: String, val level: String = "aviso", val msg: String)

@Serializable
data class AuditItem(val id: String, val src: String = "", val msg: String = "")

/** Auditoría diaria de una muestra de precios contra las fichas originales. */
@Serializable
data class Audit(val date: String = "", val checked: Int = 0, val doubtful: List<AuditItem> = emptyList())

@Serializable
data class Source(
    val id: String,
    val name: String,
    val kind: String = "agencia",
    val web: String? = null,
    val ok: Boolean = false,
    val count: Int = 0,
    val error: String? = null,
)

@Serializable
data class Listing(
    val id: String,
    val src: String,
    val srcName: String,
    val srcKind: String = "agencia",
    val url: String,
    val title: String = "",
    val type: String? = null,
    val price: Int? = null,
    val rooms: Int? = null,
    val baths: Int? = null,
    val area: Int? = null,
    val areaUseful: Int? = null,
    val plot: Int? = null,
    val floor: String? = null,
    val features: List<String> = emptyList(),
    val condition: String? = null,
    val photos: List<String> = emptyList(),
    val desc: String? = null,
    val place: String? = null,
    val municipio: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val geo: String? = null,
    val km: Double? = null,
    val firstSeen: String = "",
    val lastSeen: String = "",
    val prices: List<JsonArray> = emptyList(),  // [["fecha", precio], ...]
    val active: Boolean = true,
    val removedAt: String? = null,
    val group: String? = null,
    val street: String? = null,       // calle, si se ha podido situar el anuncio en ella
    val priceDoubt: String? = null,   // la auditoría no ha podido confirmar el precio
    val near: Map<String, JsonArray> = emptyMap(),  // servicio -> [km, nombre]
    val drive: Map<String, Int> = emptyMap(),       // destino -> minutos en coche
) {
    val pricePerM2: Int? get() = if (price != null && area != null && area > 0) price / area else null

    /** Historial como pares (fecha, precio). */
    val history: List<Pair<String, Int>>
        get() = prices.mapNotNull { p ->
            val d = p.getOrNull(0)?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val v = p.getOrNull(1)?.jsonPrimitive?.doubleOrNull?.toInt() ?: return@mapNotNull null
            d to v
        }

    /** Bajada de precio respecto al primer precio visto (negativo = ha bajado). */
    val priceChange: Int?
        get() {
            val h = history
            if (h.size < 2) return null
            return h.last().second - h.first().second
        }

    fun daysSinceFirstSeen(today: LocalDate = LocalDate.now()): Long =
        runCatching { ChronoUnit.DAYS.between(LocalDate.parse(firstSeen), today) }.getOrDefault(999)

    val typeLabel: String get() = TYPE_LABELS[type] ?: "Vivienda"
    val locationLabel: String
        get() = when {
            place == null -> "Provincia de Segovia"
            municipio != null && municipio != place -> "$place · $municipio"
            else -> place
        }
}

val DRIVE_LABELS = linkedMapOf(
    "segovia" to "Segovia centro", "ave" to "Estación del AVE", "hospital" to "Hospital", "madrid" to "Madrid (Moncloa)",
)
val AROUND_LABELS = linkedMapOf(
    "super" to "Supermercado", "colegio" to "Colegio", "salud" to "Centro médico", "farmacia" to "Farmacia",
    "bus" to "Parada de bus", "tren" to "Estación de tren",
)

/** (km, nombre) del servicio más cercano de ese tipo. */
fun Listing.nearest(kind: String): Pair<Double, String>? {
    val a = near[kind] ?: return null
    val km = a.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return null
    return km to (a.getOrNull(1)?.jsonPrimitive?.contentOrNull ?: "")
}

val TYPE_LABELS = linkedMapOf(
    "piso" to "Piso", "atico" to "Ático", "duplex" to "Dúplex", "estudio" to "Estudio",
    "chalet" to "Chalet", "adosado" to "Adosado", "casa" to "Casa",
)
val CONDITION_LABELS = linkedMapOf(
    "obra_nueva" to "Obra nueva", "buen_estado" to "Buen estado", "a_reformar" to "A reformar",
)
val FEATURE_LABELS = linkedMapOf(
    "ascensor" to "Ascensor", "garaje" to "Garaje", "terraza" to "Terraza", "jardin" to "Jardín",
    "trastero" to "Trastero", "piscina" to "Piscina", "calefaccion" to "Calefacción",
    "aire" to "Aire acondicionado", "chimenea" to "Chimenea", "balcon" to "Balcón", "exterior" to "Exterior",
)

/** Una ficha del catálogo tal y como se muestra: un inmueble con una o varias fuentes (duplicados unidos). */
data class Home(val main: Listing, val others: List<Listing>) {
    val id: String get() = main.id
    val all: List<Listing> get() = listOf(main) + others
    val sourceNames: List<String> get() = all.map { it.srcName }.distinct()
    val firstSeen: String get() = all.minOf { it.firstSeen }
    val minPrice: Int? get() = all.mapNotNull { it.price }.minOrNull()
    val photos: List<String> get() = all.flatMap { it.photos }.distinct()
}

fun groupHomes(listings: List<Listing>): List<Home> {
    val (grouped, single) = listings.partition { it.group != null && it.active }
    val homes = single.map { Home(it, emptyList()) }.toMutableList()
    grouped.groupBy { it.group }.values.forEach { g ->
        // la principal: la que tiene más información (fotos + descripción)
        val sorted = g.sortedByDescending { it.photos.size + (if (it.desc != null) 10 else 0) + (if (it.srcKind == "agencia") 1 else 0) }
        homes += Home(sorted.first(), sorted.drop(1))
    }
    return homes
}

fun formatPrice(p: Int?): String {
    if (p == null) return "Consultar"
    val s = p.toString().reversed().chunked(3).joinToString(".").reversed()
    return "$s €"
}

fun shortPrice(p: Int?): String = when {
    p == null -> "Consultar"
    p >= 1_000_000 -> String.format(java.util.Locale("es", "ES"), "%.2fM", p / 1_000_000.0).replace(",00M", "M")
    else -> "${(p + 500) / 1000}k"
}
