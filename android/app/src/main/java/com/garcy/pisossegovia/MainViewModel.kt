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
import com.garcy.pisossegovia.data.CalcPrefs
import com.garcy.pisossegovia.data.SavedSearch
import com.garcy.pisossegovia.data.ZoneIndex
import com.garcy.pisossegovia.data.UpdateInfo
import com.garcy.pisossegovia.data.Updater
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
        .map { c ->
            val hs = c?.let { groupHomes(it.listings.filter { l -> l.active }) } ?: emptyList()
            ZoneIndex.rebuild(hs)  // precios medios por zona para comparar
            hs
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Lo que se ve en la lista: filtros + orden del usuario. */
    val visible: StateFlow<List<Home>> = combine(homes, user) { hs, u ->
        hs.filter { it.id !in u.hidden && it.matches(u.filters, u.seen) }.sortHomes(u.sort)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ---------------------------------------------------------------- búsquedas guardadas
    fun saveSearch(name: String, notify: Boolean) = viewModelScope.launch {
        pisos.store.update { u ->
            val s = SavedSearch(System.currentTimeMillis().toString(36), name.trim().ifBlank { "Mi búsqueda" },
                u.filters, notify)
            u.copy(searches = u.searches + s)
        }
        message.value = "Búsqueda guardada"
    }
    fun applySearch(s: SavedSearch) = setFilters(s.filters)
    fun deleteSearch(id: String) = viewModelScope.launch {
        pisos.store.update { u -> u.copy(searches = u.searches.filterNot { it.id == id }) }
    }
    fun toggleSearchNotify(id: String) = viewModelScope.launch {
        pisos.store.update { u -> u.copy(searches = u.searches.map { if (it.id == id) it.copy(notify = !it.notify) else it }) }
    }

    // ---------------------------------------------------------------- vistos, comparador, calculadora
    fun markSeen(id: String) = viewModelScope.launch {
        if (id !in user.value.seen) pisos.store.update { it.copy(seen = it.seen + id) }
    }
    fun toggleCompare(id: String) = viewModelScope.launch {
        pisos.store.update { u ->
            when {
                id in u.compare -> u.copy(compare = u.compare - id)
                u.compare.size >= 3 -> { message.value = "Puedes comparar hasta 3 viviendas"; u }
                else -> u.copy(compare = u.compare + id)
            }
        }
    }
    fun clearCompare() = viewModelScope.launch { pisos.store.update { it.copy(compare = emptyList()) } }
    fun setCatastro(id: String, info: com.garcy.pisossegovia.data.CatastroInfo?) = viewModelScope.launch {
        pisos.store.update { it.copy(catastro = if (info == null) it.catastro - id else it.catastro + (id to info)) }
    }
    fun setRealPrice(key: String, v: Int?) = viewModelScope.launch {
        pisos.store.update { it.copy(realPrices = if (v == null || v == 0) it.realPrices - key else it.realPrices + (key to v)) }
    }
    fun setCalc(c: CalcPrefs) = viewModelScope.launch { pisos.store.update { it.copy(calc = c) } }

    // ---------------------------------------------------------------- copia de seguridad
    fun exportBackup(uri: android.net.Uri) = viewModelScope.launch {
        runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use {
                    it.write(pisos.store.exportJson().toByteArray())
                } ?: error("no se pudo abrir el archivo")
            }
        }.onSuccess { message.value = "Copia guardada (${user.value.favorites.size} favoritos)" }
            .onFailure { message.value = "No se pudo guardar la copia: ${it.message}" }
    }
    fun importBackup(uri: android.net.Uri) = viewModelScope.launch {
        val text = runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            }
        }.getOrNull()
        if (text == null) {
            message.value = "No se pudo leer el archivo"
            return@launch
        }
        pisos.store.importJson(text)
            .onSuccess { n -> message.value = "Copia restaurada: $n favoritos" }
            .onFailure { message.value = "El archivo no es una copia válida de Pisos Segovia" }
    }

    /** Versión nueva disponible (null = al día) y progreso de su descarga (null = no se descarga). */
    val update = MutableStateFlow<UpdateInfo?>(null)
    val updateProgress = MutableStateFlow<Float?>(null)

    init {
        viewModelScope.launch {
            pisos.catalog.loadCached()
            loaded.value = true
            refresh(silent = true)
        }
        checkUpdate()
    }

    fun checkUpdate(manual: Boolean = false) = viewModelScope.launch {
        Updater.check()
            .onSuccess {
                update.value = it
                if (manual && it == null) message.value = "Tienes la última versión (${BuildConfig.VERSION_NAME})"
            }
            .onFailure { if (manual) message.value = "No se pudo comprobar: ${it.message}" }
    }

    fun dismissUpdate() {
        update.value = null
    }

    fun startUpdate() {
        val info = update.value ?: return
        val ctx = getApplication<Application>()
        if (!Updater.canInstall(ctx)) {
            Updater.openInstallPermission(ctx)
            message.value = "Activa «Permitir de esta fuente», vuelve y pulsa Actualizar otra vez"
            return
        }
        if (updateProgress.value != null) return
        viewModelScope.launch {
            updateProgress.value = 0f
            runCatching { Updater.download(ctx, info) { p -> updateProgress.value = p } }
                .onSuccess { apk ->
                    updateProgress.value = null
                    Updater.install(ctx, apk)
                }
                .onFailure {
                    updateProgress.value = null
                    message.value = "No se pudo descargar la actualización: ${it.message}"
                }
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
