package com.garcy.pisossegovia.data

import android.content.Context
import com.garcy.pisossegovia.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Descarga el catálogo que genera el escáner diario (rama "data" del repositorio) y lo guarda en caché. */
class CatalogRepository(context: Context) {
    private val file = File(context.filesDir, "catalog.json")
    private val etagFile = File(context.filesDir, "catalog.etag")
    private val mutex = Mutex()
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()
    val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

    private val _catalog = MutableStateFlow<Catalog?>(null)
    val catalog: StateFlow<Catalog?> = _catalog.asStateFlow()

    val catalogUrl = "https://raw.githubusercontent.com/${BuildConfig.REPO}/data/catalog.json"

    suspend fun loadCached() = withContext(Dispatchers.IO) {
        if (_catalog.value == null && file.exists()) {
            runCatching { json.decodeFromString(Catalog.serializer(), file.readText()) }
                .onSuccess { _catalog.value = it }
        }
    }

    /** Devuelve true si ha llegado un catálogo nuevo. */
    suspend fun refresh(): Result<Boolean> = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                loadCached()
                val req = Request.Builder().url(catalogUrl)
                    .header("Cache-Control", "no-cache")
                    .apply {
                        if (etagFile.exists() && _catalog.value != null) header("If-None-Match", etagFile.readText())
                    }
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 304) return@runCatching false
                    if (!resp.isSuccessful) throw IOException("El servidor respondió ${resp.code}")
                    val body = resp.body?.string() ?: throw IOException("Respuesta vacía")
                    val cat = json.decodeFromString(Catalog.serializer(), body)
                    val changed = cat.generated != _catalog.value?.generated
                    file.writeText(body)
                    resp.header("ETag")?.let { etagFile.writeText(it) }
                    _catalog.value = cat
                    changed
                }
            }
        }
    }

    /** Lanza el escaneo en GitHub Actions (necesita un token con permiso Actions: escritura). */
    suspend fun triggerScan(token: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://api.github.com/repos/${BuildConfig.REPO}/actions/workflows/scan.yml/dispatches")
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer ${token.trim()}")
                .post("""{"ref":"main"}""".toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code != 204) throw IOException(
                    when (resp.code) {
                        401 -> "Token no válido"
                        403, 404 -> "El token no tiene permiso para lanzar el escaneo"
                        else -> "GitHub respondió ${resp.code}"
                    }
                )
            }
        }
    }
}
