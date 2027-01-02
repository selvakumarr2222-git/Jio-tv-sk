package com.omnijtv.app

import android.app.Application
import androidx.room.Room
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.omnijtv.app.data.local.PreferencesRepository
import com.omnijtv.app.data.local.SeedDataLoader
import com.omnijtv.app.data.local.db.OmniJtvDatabase
import com.omnijtv.app.data.repository.ChannelRepository
import com.omnijtv.app.player.OmniPlayerManager

class AppContainer(application: Application) {
    private val database: OmniJtvDatabase by lazy {
        Room.databaseBuilder(
            application,
            OmniJtvDatabase::class.java,
            "omni_jtv_db"
        )
            .addMigrations(OmniJtvDatabase.MIGRATION_2_3)
            .fallbackToDestructiveMigration()
            .build()
    }

    private val seedDataLoader: SeedDataLoader by lazy {
        SeedDataLoader(application)
    }

    val channelRepository: ChannelRepository by lazy {
        ChannelRepository(
            channelDao = database.channelDao(),
            epgDao = database.epgDao(),
            seedDataLoader = seedDataLoader
        )
    }

    val preferencesRepository: PreferencesRepository by lazy {
        PreferencesRepository(application)
    }

    fun createPlayerManager(application: Application): OmniPlayerManager =
        OmniPlayerManager(application)
}

class OmniJtvApplication : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(): ImageLoader {
        val am = getSystemService(ACTIVITY_SERVICE) as? android.app.ActivityManager
        val mem = android.app.ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mem)
        val isUltraLowRam = am?.isLowRamDevice == true || (mem.totalMem in 1L..1_300_000_000L)
        val isLowRam = isUltraLowRam || (mem.totalMem in 1L..2_200_000_000L)
        return ImageLoader.Builder(this)
            .allowRgb565(true)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(
                        when {
                            isUltraLowRam -> 0.07
                            isLowRam -> 0.12
                            else -> 0.22
                        }
                    )
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("logo_cache"))
                    .maxSizeBytes(
                        when {
                            isUltraLowRam -> 20L
                            isLowRam -> 32L
                            else -> 64L
                        } * 1024L * 1024L
                    )
                    .build()
            }
            .respectCacheHeaders(false)
            .crossfade(false)
            .build()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW ||
            level >= TRIM_MEMORY_UI_HIDDEN ||
            level >= TRIM_MEMORY_BACKGROUND
        ) {
            runCatching { coil.Coil.imageLoader(this).memoryCache?.clear() }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { coil.Coil.imageLoader(this).memoryCache?.clear() }
    }
}
