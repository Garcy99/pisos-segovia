package com.garcy.pisossegovia.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.text.Normalizer
import java.util.concurrent.TimeUnit

/** Datos oficiales de una vivienda según el Catastro. */
@Serializable
data class CatastroInfo(
    val rc: String,
    val address: String = "",
    val use: String = "",
    val area: Int? = null,
    val year: Int? = null,
)

/** Una opción de la lista (vivienda de un edificio, o número de la calle si el pedido no existe). */
data class CatastroUnit(val rc: String, val label: String)

sealed interface CatastroResult {
    data class Detail(val info: CatastroInfo) : CatastroResult
    data class Units(val units: List<CatastroUnit>) : CatastroResult
    data class Failure(val msg: String) : CatastroResult
}

/**
 * Consulta pública y gratuita del Catastro (datos no protegidos: nunca incluye el propietario). Se
 * llama desde el móvil solo cuando el usuario indica la dirección o la referencia: los anuncios no
 * la dan, y adivinarla llevaría a los datos de otro edificio.
 */
object Catastro {
    private const val BASE = "https://ovc.catastro.meh.es/ovcservweb/OVCSWLocalizacionRC/OVCCallejero.asmx"
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()

    fun plain(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").uppercase().trim()

    fun cleanRc(s: String): String = s.uppercase().filter { it.isLetterOrDigit() }

    fun isRc(s: String): Boolean = cleanRc(s).let { it.length == 14 || it.length == 20 }

    private fun tag(x: String, t: String): String? = Regex("<$t>([^<]*)</$t>").find(x)?.groupValues?.get(1)?.trim()

    fun parse(xml: String): CatastroResult {
        val rcOf = { b: String -> listOf("pc1", "pc2", "car", "cc1", "cc2").joinToString("") { tag(b, it).orEmpty() } }
        Regex("<bico>.*?</bico>", RegexOption.DOT_MATCHES_ALL).find(xml)?.value?.let { b ->
            return CatastroResult.Detail(
                CatastroInfo(rcOf(b), tag(b, "ldt").orEmpty(), tag(b, "luso").orEmpty(), tag(b, "sfc")?.toIntOrNull(), tag(b, "ant")?.toIntOrNull()),
            )
        }
        val units = Regex("<rcdnp>.*?</rcdnp>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { m ->
            val b = m.value
            val parts = listOfNotNull(
                tag(b, "es")?.takeIf { it.isNotEmpty() }?.let { "Esc. $it" },
                tag(b, "pt")?.takeIf { it.isNotEmpty() }?.let { "Planta $it" },
                tag(b, "pu")?.takeIf { it.isNotEmpty() }?.let { "Puerta $it" },
            )
            CatastroUnit(rcOf(b), parts.joinToString(" · ").ifEmpty { "Inmueble ${rcOf(b).takeLast(6)}" })
        }.toList()
        if (units.isNotEmpty()) return CatastroResult.Units(units)
        val numbers = Regex("<nump>.*?</nump>", RegexOption.DOT_MATCHES_ALL).findAll(xml).map { m ->
            CatastroUnit(rcOf(m.value), "Número ${tag(m.value, "pnp") ?: "?"}")
        }.filter { it.rc.length == 14 }.toList()
        if (numbers.isNotEmpty()) return CatastroResult.Units(numbers)
        return CatastroResult.Failure(tag(xml, "des")?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "El Catastro no ha devuelto datos")
    }

    /** Calles que contienen el texto: pares (tipo de vía, nombre oficial). */
    fun parseStreets(xml: String): List<Pair<String, String>> =
        Regex("<tv>([^<]*)</tv>\\s*<nv>([^<]*)</nv>").findAll(xml).map { it.groupValues[1] to it.groupValues[2] }.distinct().toList()

    private suspend fun get(op: String, vararg q: Pair<String, String>): String = withContext(Dispatchers.IO) {
        val url = "$BASE/$op".toHttpUrl().newBuilder().apply { q.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("El Catastro respondió ${r.code}")
            r.body?.string() ?: throw IOException("Respuesta vacía")
        }
    }

    suspend fun byRc(rc: String): CatastroResult =
        parse(get("Consulta_DNPRC", "Provincia" to "", "Municipio" to "", "RC" to cleanRc(rc)))

    suspend fun streets(town: String, name: String): List<Pair<String, String>> =
        parseStreets(get("ConsultaVia", "Provincia" to "SEGOVIA", "Municipio" to plain(town), "TipoVia" to "", "NombreVia" to plain(name)))

    suspend fun byAddress(town: String, kind: String, street: String, number: String): CatastroResult =
        parse(get("Consulta_DNPLOC", "Provincia" to "SEGOVIA", "Municipio" to plain(town), "Sigla" to kind, "Calle" to street,
            "Numero" to number.trim(), "Bloque" to "", "Escalera" to "", "Planta" to "", "Puerta" to ""))
}
