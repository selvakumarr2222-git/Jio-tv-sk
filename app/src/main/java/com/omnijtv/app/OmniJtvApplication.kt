package com.omnijtv.app

import android.app.Application
import androidx.room.Room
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
        ).fallbackToDestructiveMigration().build()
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

class OmniJtvApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
