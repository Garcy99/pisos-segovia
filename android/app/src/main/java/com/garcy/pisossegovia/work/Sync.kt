package com.garcy.pisossegovia.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.garcy.pisossegovia.MainActivity
import com.garcy.pisossegovia.PisosApp
import com.garcy.pisossegovia.R
import com.garcy.pisossegovia.data.Catalog
import com.garcy.pisossegovia.data.Updater
import com.garcy.pisossegovia.data.ZoneIndex
import com.garcy.pisossegovia.data.UserStore
import com.garcy.pisossegovia.data.formatPrice
import com.garcy.pisossegovia.data.groupHomes
import com.garcy.pisossegovia.data.matches
import java.util.concurrent.TimeUnit

data class SyncSummary(val newHomes: Int, val drops: Int, val removed: Int)

object Sync {
    const val CH_NEW = "nuevos"
    const val CH_DROPS = "bajadas"
    const val CH_UPDATE = "actualizaciones"

    /** Avisa (una sola vez por versión) de que hay una versión nueva de la app. */
    suspend fun checkAppUpdate(ctx: Context, store: UserStore) {
        val info = Updater.check().getOrNull() ?: return
        if (info.versionCode <= store.state.value.notifiedVersion) return
        show(ctx, CH_UPDATE, 1003, "Nueva versión de Pisos Segovia (${info.versionName})",
            listOf("Abre la app y pulsa «Actualizar» para instalarla"))
        store.update { it.copy(notifiedVersion = info.versionCode) }
    }

    /** Compara el catálogo con lo ya conocido; avisa (si notify) y actualiza el estado guardado. */
    suspend fun process(ctx: Context, cat: Catalog, store: UserStore, notify: Boolean): SyncSummary {
        val user = store.state.value
        val active = cat.listings.filter { it.active }
        val allIds = cat.listings.map { it.id }.toSet()
        if (user.knownIds.isEmpty()) {  // primera vez: nada es "nuevo"
            store.update { it.copy(knownIds = allIds) }
            return SyncSummary(0, 0, 0)
        }
        val homes = groupHomes(active)
        ZoneIndex.rebuild(homes)
        // Avisos: con búsquedas guardadas (con aviso activado) se usan esas; si no, los filtros actuales
        val watched = user.searches.filter { it.notify }
        val fresh = homes.filter { h -> h.all.none { it.id in user.knownIds } }
        val newHomes = if (watched.isEmpty()) fresh.filter { it.matches(user.filters) }
        else fresh.filter { h -> watched.any { h.matches(it.filters) } }
        val searchNames = watched.filter { s -> newHomes.any { it.matches(s.filters) } }.map { it.name }
        val byId = cat.listings.associateBy { it.id }
        val drops = mutableListOf<Triple<String, Int, Int>>()   // título, antes, ahora
        val removed = mutableListOf<String>()
        val favUpdates = user.favorites.mapValues { (id, fav) ->
            val cur = byId[id]
            when {
                cur == null || !cur.active -> {
                    if (!fav.removedNotified) removed += fav.snapshot.title
                    fav.copy(removedNotified = true, snapshot = cur ?: fav.snapshot)
                }
                cur.price != null && fav.lastPrice != null && cur.price < fav.lastPrice -> {
                    drops += Triple(cur.title, fav.lastPrice, cur.price)
                    fav.copy(lastPrice = cur.price, snapshot = cur, removedNotified = false)
                }
                else -> fav.copy(lastPrice = cur.price ?: fav.lastPrice, snapshot = cur, removedNotified = false)
            }
        }
        store.update {
            it.copy(
                knownIds = allIds,
                favorites = favUpdates,
                newSinceVisit = (it.newSinceVisit + newHomes.map { h -> h.id }).intersect(allIds),
            )
        }
        if (notify) {
            if (user.notifyNew && newHomes.isNotEmpty()) {
                val lines = newHomes.take(5).map { "${formatPrice(it.minPrice)} · ${it.main.title}" }
                show(
                    ctx, CH_NEW, 1001,
                    (if (newHomes.size == 1) "1 vivienda nueva" else "${newHomes.size} viviendas nuevas") +
                        if (searchNames.isNotEmpty()) " · ${searchNames.joinToString(", ")}" else "",
                    lines,
                )
            }
            // Una web ha dejado de leerse o ha cambiado: avisar una vez por cada situación nueva
            val fp = cat.alerts.joinToString("|") { "${it.source}:${it.level}" }
            if (fp.isNotEmpty() && fp != user.notifiedAlerts) {
                show(ctx, CH_UPDATE, 1004, "Revisa las fuentes del catálogo",
                    cat.alerts.map { "${it.name}: ${it.msg}" })
            }
            if (fp != user.notifiedAlerts) store.update { it.copy(notifiedAlerts = fp) }
            if (user.notifyDrops && (drops.isNotEmpty() || removed.isNotEmpty())) {
                val lines = drops.map { (t, a, b) -> "↓ ${formatPrice(a)} → ${formatPrice(b)} · $t" } +
                    removed.map { "Retirado · $it" }
                show(
                    ctx, CH_DROPS, 1002,
                    when {
                        drops.isNotEmpty() && removed.isEmpty() -> "Bajada de precio en tus favoritos"
                        drops.isEmpty() -> "Un favorito ya no está anunciado"
                        else -> "Cambios en tus favoritos"
                    },
                    lines,
                )
            }
        }
        return SyncSummary(newHomes.size, drops.size, removed.size)
    }

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CH_NEW, "Viviendas nuevas", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Pisos nuevos que cumplen tus filtros" },
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_DROPS, "Favoritos", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Bajadas de precio y anuncios retirados de tus favoritos" },
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_UPDATE, "Actualizaciones de la app", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Aviso cuando hay una versión nueva de Pisos Segovia" },
            )
        }
    }

    private fun show(ctx: Context, channel: String, id: Int, title: String, lines: List<String>) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val intent = PendingIntent.getActivity(
            ctx, id, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val style = NotificationCompat.InboxStyle()
        lines.take(6).forEach { style.addLine(it) }
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFD85A30.toInt())
            .setContentTitle(title)
            .setContentText(lines.firstOrNull() ?: "")
            .setStyle(style)
            .setContentIntent(intent)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: SecurityException) {
        }
    }

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("sync", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

/** Cada ~6 h: descarga el catálogo (si no ha cambiado, la descarga es de unos pocos bytes) y avisa. */
class SyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as PisosApp
        runCatching { Sync.checkAppUpdate(applicationContext, app.store) }
        val r = app.catalog.refresh()
        if (r.isFailure) return Result.retry()
        val cat = app.catalog.catalog.value ?: return Result.success()
        if (r.getOrDefault(false)) Sync.process(applicationContext, cat, app.store, notify = true)
        return Result.success()
    }
}
