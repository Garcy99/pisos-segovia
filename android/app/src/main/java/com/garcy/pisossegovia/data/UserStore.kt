package com.garcy.pisossegovia.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

@Serializable
enum class VisitStatus(val label: String) {
    INTERESA("Me interesa"),
    LLAMADO("Llamado"),
    VISITA("Visita"),
    OFERTA("Oferta"),
    DESCARTADO("Descartado"),
}

@Serializable
data class Favorite(
    val id: String,
    val addedAt: String,
    val snapshot: Listing,              // copia por si el anuncio desaparece del catálogo
    val lastPrice: Int? = null,         // último precio notificado
    val status: VisitStatus = VisitStatus.INTERESA,
    val note: String = "",
    val visitDate: String = "",
    val removedNotified: Boolean = false,
)

@Serializable
data class UserData(
    val favorites: Map<String, Favorite> = emptyMap(),
    val hidden: Set<String> = emptySet(),        // anuncios descartados en la lista
    val filters: Filters = Filters(),
    val sort: Sort = Sort.RECENT,
    val knownIds: Set<String> = emptySet(),      // ids ya vistos por el sistema de avisos
    val newSinceVisit: Set<String> = emptySet(), // nuevos desde la última vez que se abrió la app
    val notifyNew: Boolean = true,
    val notifyDrops: Boolean = true,
    val githubToken: String = "",
    val lastScanRequest: String = "",
    val notifiedVersion: Int = 0,               // última versión de la app ya avisada por notificación
    val searches: List<SavedSearch> = emptyList(),
    val seen: Set<String> = emptySet(),          // anuncios ya abiertos
    val notifiedAlerts: String = "",             // huella de los avisos de fuentes ya notificados
    val compare: List<String> = emptyList(),     // anuncios marcados para comparar (máx. 3)
    val calc: CalcPrefs = CalcPrefs(),
    val catastro: Map<String, CatastroInfo> = emptyMap(),  // anuncio -> datos oficiales consultados
    val realPrices: Map<String, Int> = emptyMap(),         // "grupo|municipio" -> €/m² real (Notariado)
)

/** Búsqueda guardada: unos filtros con nombre y, si se quiere, sus propios avisos. */
@Serializable
data class SavedSearch(val id: String, val name: String, val filters: Filters, val notify: Boolean = true)

/** Valores por defecto de la calculadora de compra. */
@Serializable
data class CalcPrefs(
    val downPct: Int = 20,          // entrada (% del precio)
    val rate: Double = 2.9,         // interés anual (%)
    val years: Int = 30,
    val taxPct: Double = 8.0,       // impuesto de la compraventa (ITP en segunda mano)
    val newTaxPct: Double = 11.5,   // obra nueva: IVA + AJD aproximados
    val feesPct: Double = 1.5,      // notaría, registro, gestoría, tasación
)

/** Datos del usuario en un JSON privado de la app (pocos KB). */
class UserStore(context: Context) {
    private val file = File(context.filesDir, "user.json")
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val _state = MutableStateFlow(load())
    val state: StateFlow<UserData> = _state.asStateFlow()

    private fun load(): UserData = runCatching {
        if (file.exists()) json.decodeFromString(UserData.serializer(), file.readText()) else UserData()
    }.getOrDefault(UserData())

    suspend fun update(transform: (UserData) -> UserData) {
        mutex.withLock {
            val next = transform(_state.value)
            _state.value = next
            withContext(Dispatchers.IO) {
                val tmp = File(file.parentFile, "user.json.tmp")
                tmp.writeText(json.encodeToString(UserData.serializer(), next))
                tmp.renameTo(file)
            }
        }
    }

    /** Copia de seguridad: favoritos, notas, búsquedas, filtros y ocultos (sin el token de GitHub). */
    fun exportJson(): String = json.encodeToString(UserData.serializer(), _state.value.copy(githubToken = ""))

    /** Restaura una copia: suma favoritos/búsquedas a los actuales y conserva el token y los avisos ya vistos. */
    suspend fun importJson(text: String): Result<Int> = runCatching {
        val other = json.decodeFromString(UserData.serializer(), text)
        update { u ->
            u.copy(
                favorites = u.favorites + other.favorites,
                searches = (u.searches + other.searches).distinctBy { it.id },
                hidden = u.hidden + other.hidden,
                seen = u.seen + other.seen,
                filters = other.filters,
                calc = other.calc,
                catastro = u.catastro + other.catastro,
                realPrices = u.realPrices + other.realPrices,
            )
        }
        other.favorites.size
    }

    suspend fun toggleFavorite(l: Listing) = update { u ->
        if (l.id in u.favorites) u.copy(favorites = u.favorites - l.id)
        else u.copy(favorites = u.favorites + (l.id to Favorite(l.id, LocalDate.now().toString(), l, l.price)))
    }

    suspend fun editFavorite(id: String, change: (Favorite) -> Favorite) = update { u ->
        val f = u.favorites[id] ?: return@update u
        u.copy(favorites = u.favorites + (id to change(f)))
    }
}
