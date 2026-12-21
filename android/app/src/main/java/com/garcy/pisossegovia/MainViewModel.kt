package com.garcy.pisossegovia

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.garcy.pisossegovia.data.Catalog
import com.garcy.pisossegovia.data.Favorite
import com.garcy.pisossegovia.data.Filters
import com.garcy.pisossegovia.data.Home
import com.garcy.pisossegovia.data.Listing
import com.garcy.pisossegovia.data.Sort
import com.garcy.pisossegovia.data.UserData
import com.garcy.pisossegovia.data.groupHomes
import com.garcy.pisossegovia.data.matches
import com.garcy.pisossegovia.data.sortHomes
import com.garcy.pisossegovia.work.Sync
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val pisos = app as PisosApp
    val user: StateFlow<UserData> = pisos.store.state
    val catalog: StateFlow<Catalog?> = pisos.catalog.catalog
    val refreshing = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    val loaded = MutableStateFlow(false)

    /** Todos los inmuebles activos, con duplicados unidos. */
    val homes: StateFlow<List<Home>> = catalog
        .map { c -> c?.let { groupHomes(it.listings.filter { l -> l.active }) } ?: emptyList() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Lo que se ve en la lista: filtros + orden del usuario. */
    val visible: StateFlow<List<Home>> = combine(homes, user) { hs, u ->
        hs.filter { it.id !in u.hidden && it.matches(u.filters) }.sortHomes(u.sort)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            pisos.catalog.loadCached()
            loaded.value = true
            refresh(silent = true)
        }
    }

    fun refresh(silent: Boolean = false) {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            val r = pisos.catalog.refresh()
            refreshing.value = false
            loaded.value = true
            r.onFailure { if (!silent || catalog.value == null) message.value = "No se pudo actualizar: ${it.message}" }
            catalog.value?.let { Sync.process(getApplication(), it, pisos.store, notify = false) }
        }
    }

    fun setFilters(f: Filters) = viewModelScope.launch { pisos.store.update { it.copy(filters = f) } }
    fun setSort(s: Sort) = viewModelScope.launch { pisos.store.update { it.copy(sort = s) } }
    fun toggleFav(l: Listing) = viewModelScope.launch { pisos.store.toggleFavorite(l) }
    fun hide(id: String) = viewModelScope.launch { pisos.store.update { it.copy(hidden = it.hidden + id) } }
    fun unhideAll() = viewModelScope.launch { pisos.store.update { it.copy(hidden = emptySet()) } }
    fun clearNew() = viewModelScope.launch { pisos.store.update { it.copy(newSinceVisit = emptySet()) } }
    fun editFav(id: String, change: (Favorite) -> Favorite) = viewModelScope.launch { pisos.store.editFavorite(id, change) }
    fun setNotify(new: Boolean? = null, drops: Boolean? = null) = viewModelScope.launch {
        pisos.store.update { it.copy(notifyNew = new ?: it.notifyNew, notifyDrops = drops ?: it.notifyDrops) }
    }
    fun setToken(t: String) = viewModelScope.launch { pisos.store.update { it.copy(githubToken = t.trim()) } }

    fun triggerScan() = viewModelScope.launch {
        val token = user.value.githubToken
        if (token.isBlank()) {
            message.value = "Primero pega un token de GitHub en Ajustes"
            return@launch
        }
        pisos.catalog.triggerScan(token)
            .onSuccess {
                pisos.store.update { it.copy(lastScanRequest = LocalDate.now().toString()) }
                message.value = "Escaneo lanzado. Tarda unos 10-15 minutos; luego desliza hacia abajo para actualizar."
            }
            .onFailure { message.value = it.message ?: "No se pudo lanzar el escaneo" }
    }

    fun listing(id: String): Listing? =
        catalog.value?.listings?.firstOrNull { it.id == id } ?: user.value.favorites[id]?.snapshot

    fun home(id: String): Home? {
        homes.value.firstOrNull { h -> h.all.any { it.id == id } }?.let { return it }
        return listing(id)?.let { Home(it, emptyList()) }
    }

    fun isNew(h: Home): Boolean = h.id in user.value.newSinceVisit || h.main.daysSinceFirstSeen() <= 2
}
