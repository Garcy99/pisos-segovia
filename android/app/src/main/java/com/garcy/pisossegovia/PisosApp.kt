package com.garcy.pisossegovia

import android.app.Application
import com.garcy.pisossegovia.data.CatalogRepository
import com.garcy.pisossegovia.data.UserStore
import com.garcy.pisossegovia.work.Sync
import org.osmdroid.config.Configuration

class PisosApp : Application() {
    lateinit var catalog: CatalogRepository
        private set
    lateinit var store: UserStore
        private set

    override fun onCreate() {
        super.onCreate()
        catalog = CatalogRepository(this)
        store = UserStore(this)
        Sync.createChannels(this)
        Sync.schedule(this)
        Configuration.getInstance().apply {
            load(this@PisosApp, getSharedPreferences("osmdroid", MODE_PRIVATE))
            userAgentValue = packageName
            osmdroidBasePath = cacheDir
            osmdroidTileCache = java.io.File(cacheDir, "tiles")
        }
    }
}
