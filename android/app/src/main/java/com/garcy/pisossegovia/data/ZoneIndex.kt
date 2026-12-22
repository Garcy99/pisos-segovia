package com.garcy.pisossegovia.data

import kotlin.math.roundToInt

/**
 * Precio mediano por m² de cada zona, calculado con el catálogo actual. Se separan pisos
 * (piso, ático, dúplex, estudio) de casas (chalet, adosado, casa) porque cuestan distinto.
 * Una zona necesita al menos [MIN_SAMPLES] anuncios; si no los tiene se usa su municipio y,
 * en último caso, la provincia.
 */
object ZoneIndex {
    const val MIN_SAMPLES = 5

    data class Ref(val label: String, val medianPpm: Int, val samples: Int)

    @Volatile
    private var byPlace: Map<String, Ref> = emptyMap()
    @Volatile
    private var byMuni: Map<String, Ref> = emptyMap()
    @Volatile
    private var byGroup: Map<String, Ref> = emptyMap()

    fun group(type: String?): String = when (type) {
        "chalet", "adosado", "casa" -> "casa"
        else -> "piso"
    }

    private fun median(v: List<Int>): Int {
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** Recalcula con los anuncios activos (una ficha por inmueble, sin duplicados). */
    fun rebuild(homes: List<Home>) {
        val pts = homes.map { it.main }.filter { l ->
            val ppm = l.pricePerM2
            ppm != null && ppm in 200..8000
        }
        fun build(key: (Listing) -> String?, label: (Listing) -> String): Map<String, Ref> =
            pts.groupBy { l -> key(l)?.let { "${group(l.type)}|$it" } }
                .filterKeys { it != null }
                .mapNotNull { (k, ls) ->
                    if (ls.size < MIN_SAMPLES) null
                    else k!! to Ref(label(ls.first()), median(ls.map { it.pricePerM2!! }), ls.size)
                }.toMap()
        byPlace = build({ it.place }, { it.place ?: "" })
        byMuni = build({ it.municipio ?: it.place }, { it.municipio ?: it.place ?: "" })
        byGroup = build({ "provincia" }, { "la provincia" })
    }

    fun refFor(l: Listing): Ref? {
        val g = group(l.type)
        return byPlace["$g|${l.place}"] ?: byMuni["$g|${l.municipio ?: l.place}"] ?: byGroup["$g|provincia"]
    }

    /** % del precio por m² respecto a la mediana de su zona (negativo = más barato). */
    fun diffPct(l: Listing): Int? {
        val ppm = l.pricePerM2 ?: return null
        val ref = refFor(l) ?: return null
        return ((ppm - ref.medianPpm) * 100.0 / ref.medianPpm).roundToInt()
    }
}

/** Cuota mensual de una hipoteca a tipo fijo (sistema francés). */
fun monthlyPayment(principal: Double, annualRatePct: Double, years: Int): Double {
    if (principal <= 0 || years <= 0) return 0.0
    val n = years * 12
    val r = annualRatePct / 100 / 12
    if (r == 0.0) return principal / n
    return principal * r / (1 - Math.pow(1 + r, -n.toDouble()))
}
