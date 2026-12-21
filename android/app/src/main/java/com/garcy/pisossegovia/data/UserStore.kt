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

    suspend fun toggleFavorite(l: Listing) = update { u ->
        if (l.id in u.favorites) u.copy(favorites = u.favorites - l.id)
        else u.copy(favorites = u.favorites + (l.id to Favorite(l.id, LocalDate.now().toString(), l, l.price)))
    }

    suspend fun editFavorite(id: String, change: (Favorite) -> Favorite) = update { u ->
        val f = u.favorites[id] ?: return@update u
        u.copy(favorites = u.favorites + (id to change(f)))
    }
}
