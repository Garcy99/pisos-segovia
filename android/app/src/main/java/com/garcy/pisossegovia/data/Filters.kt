package com.garcy.pisossegovia.data

import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** "Cerca" para los filtros de servicios: en línea recta, unos 15-20 minutos andando. */
const val SERVICE_KM = 1.2

const val SEGOVIA_LAT = 40.9481
const val SEGOVIA_LON = -4.1184

@Serializable
data class Filters(
    val query: String = "",
    val priceMin: Int? = null,
    val priceMax: Int? = null,
    val areaMin: Int? = null,
    val areaMax: Int? = null,
    val pricePerM2Max: Int? = null,
    val roomsMin: Int = 0,
    val bathsMin: Int = 0,
    val types: Set<String> = emptySet(),
    val conditions: Set<String> = emptySet(),
    val features: Set<String> = emptySet(),
    val radiusKm: Int? = null,          // null = toda la provincia
    val municipios: Set<String> = emptySet(),
    val maxDays: Int? = null,           // publicados en los últimos N días
    val onlyDrops: Boolean = false,     // solo con bajada de precio
    val excludeGroundFloor: Boolean = false,
    val sources: Set<String> = emptySet(),  // vacío = todas
    val bbox: List<Double>? = null,     // zona del mapa: [sur, oeste, norte, este]
    val hideSeen: Boolean = false,      // ocultar los ya abiertos
    val belowZone: Boolean = false,     // solo por debajo del precio medio de su zona
    val maxDrive: Map<String, Int> = emptyMap(),  // destino -> minutos máximos en coche
    val services: Set<String> = emptySet(),       // servicios que debe tener a menos de SERVICE_KM
) {
    val activeCount: Int
        get() = listOf(
            priceMin != null || priceMax != null, areaMin != null || areaMax != null, pricePerM2Max != null,
            roomsMin > 0, bathsMin > 0, types.isNotEmpty(), conditions.isNotEmpty(), features.isNotEmpty(),
            radiusKm != null, municipios.isNotEmpty(), maxDays != null, onlyDrops, excludeGroundFloor,
            sources.isNotEmpty(), bbox != null, hideSeen, belowZone,
            maxDrive.isNotEmpty(), services.isNotEmpty(),
        ).count { it }
}

enum class Sort(val label: String) {
    RECENT("Más recientes"),
    PRICE_ASC("Precio más bajo"),
    PRICE_DESC("Precio más alto"),
    PRICE_M2("Precio por m² más bajo"),
    AREA("Más metros"),
    DISTANCE("Más cerca de Segovia"),
    DROPS("Mayor bajada de precio"),
    ZONE("Más barato para su zona"),
    OLDEST("Más tiempo anunciados"),
}

fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * r * atan2(sqrt(a), sqrt(1 - a))
}

fun Listing.kmFromSegovia(): Double? =
    km ?: if (lat != null && lon != null) distanceKm(SEGOVIA_LAT, SEGOVIA_LON, lat, lon) else null

private fun norm(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

fun Listing.matches(f: Filters, today: LocalDate = LocalDate.now()): Boolean {
    if (!active) return false
    if (f.query.isNotBlank()) {
        val hay = norm("$title $place $municipio $desc $srcName")
        if (!norm(f.query).split(" ").filter { it.isNotBlank() }.all { hay.contains(it) }) return false
    }
    val p = price
    if (f.priceMin != null && (p == null || p < f.priceMin)) return false
    if (f.priceMax != null && (p == null || p > f.priceMax)) return false
    val a = area
    if (f.areaMin != null && (a == null || a < f.areaMin)) return false
    if (f.areaMax != null && (a == null || a > f.areaMax)) return false
    if (f.pricePerM2Max != null) {
        val ppm = pricePerM2 ?: return false
        if (ppm > f.pricePerM2Max) return false
    }
    if (f.roomsMin > 0 && (rooms ?: 0) < f.roomsMin) return false
    if (f.bathsMin > 0 && (baths ?: 0) < f.bathsMin) return false
    if (f.types.isNotEmpty() && (type == null || type !in f.types)) return false
    if (f.conditions.isNotEmpty() && (condition == null || condition !in f.conditions)) return false
    if (f.features.isNotEmpty() && !features.containsAll(f.features)) return false
    if (f.radiusKm != null) {
        val d = kmFromSegovia() ?: return false
        if (d > f.radiusKm) return false
    }
    if (f.municipios.isNotEmpty() && (municipio ?: place) !in f.municipios && place !in f.municipios) return false
    if (f.maxDays != null && daysSinceFirstSeen(today) > f.maxDays) return false
    if (f.onlyDrops && (priceChange ?: 0) >= 0) return false
    if (f.excludeGroundFloor && floor != null && Regex("baj|semis|s[oó]tano|entres", RegexOption.IGNORE_CASE).containsMatchIn(floor)) return false
    if (f.sources.isNotEmpty() && src !in f.sources) return false
    if (f.bbox != null && f.bbox.size == 4) {
        val la = lat ?: return false
        val lo = lon ?: return false
        if (la < f.bbox[0] || la > f.bbox[2] || lo < f.bbox[1] || lo > f.bbox[3]) return false
    }
    if (f.maxDrive.any { (k, max) -> (drive[k] ?: Int.MAX_VALUE) > max }) return false
    if (f.services.any { k -> (nearest(k)?.first ?: 99.0) > SERVICE_KM }) return false
    if (f.belowZone && (ZoneIndex.diffPct(this) ?: 0) >= 0) return false
    return true
}

/** Un inmueble (con sus duplicados) cumple si cualquiera de sus anuncios cumple. */
fun Home.matches(f: Filters, seen: Set<String> = emptySet()): Boolean {
    if (f.hideSeen && all.any { it.id in seen }) return false
    return all.any { it.matches(f) }
}

fun List<Home>.sortHomes(sort: Sort): List<Home> = when (sort) {
    Sort.RECENT -> sortedWith(compareByDescending<Home> { it.firstSeen }.thenByDescending { it.main.price ?: 0 })
    Sort.PRICE_ASC -> sortedBy { it.minPrice ?: Int.MAX_VALUE }
    Sort.PRICE_DESC -> sortedByDescending { it.minPrice ?: 0 }
    Sort.PRICE_M2 -> sortedBy { it.main.pricePerM2 ?: Int.MAX_VALUE }
    Sort.AREA -> sortedByDescending { it.main.area ?: 0 }
    Sort.DISTANCE -> sortedBy { it.main.kmFromSegovia() ?: 999.0 }
    Sort.DROPS -> sortedBy { it.main.priceChange ?: 0 }
    Sort.ZONE -> sortedBy { ZoneIndex.diffPct(it.main) ?: 999 }
    Sort.OLDEST -> sortedBy { it.firstSeen }
}
