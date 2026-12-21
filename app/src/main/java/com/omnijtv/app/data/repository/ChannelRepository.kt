package com.omnijtv.app.data.repository

import com.omnijtv.app.core.model.Channel
import com.omnijtv.app.core.model.EpgProgram
import com.omnijtv.app.data.local.ChannelNumberMapper
import com.omnijtv.app.data.local.M3uParser
import com.omnijtv.app.data.local.SeedDataLoader
import com.omnijtv.app.data.local.db.ChannelDao
import com.omnijtv.app.data.local.db.ChannelEntity
import com.omnijtv.app.data.local.db.EpgDao
import com.omnijtv.app.data.local.db.EpgEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class ChannelRepository(
    private val channelDao: ChannelDao,
    private val epgDao: EpgDao,
    private val seedDataLoader: SeedDataLoader
) {
    private val mapper: ChannelNumberMapper by lazy {
        seedDataLoader.loadChannelNumberMapper()
    }

    fun observeAllChannels(): Flow<List<Channel>> =
        channelDao.observeAllChannels().map { list -> list.map { it.toDomain() } }

    fun observeAllEpg(): Flow<Map<String, List<EpgProgram>>> =
        epgDao.observeAllEpg().map { list ->
            list.map { it.toDomain() }.groupBy { it.channelId }
        }

    /**
     * Populates Room on first run or refreshes EPG windows if stale while keeping startup instant.
     */
    suspend fun ensureInitialized() = withContext(Dispatchers.IO) {
        if (channelDao.count() == 0) {
            val seedChannels = seedDataLoader.loadSeedChannels(mapper)
            channelDao.upsertAll(seedChannels.map { ChannelEntity.fromDomain(it) })
            val seedEpg = seedDataLoader.loadSeedEpg()
            epgDao.upsertAll(seedEpg.map { EpgEntity.fromDomain(it) })
        }
    }

    suspend fun replaceAllEpg(programs: List<EpgProgram>) = withContext(Dispatchers.IO) {
        if (programs.isNotEmpty()) {
            epgDao.clearAll()
            epgDao.upsertAll(programs.map { EpgEntity.fromDomain(it) })
        }
    }

    suspend fun upsertChannelEpg(programs: List<EpgProgram>) = withContext(Dispatchers.IO) {
        if (programs.isNotEmpty()) {
            epgDao.upsertAll(programs.map { EpgEntity.fromDomain(it) })
        }
    }

    suspend fun clearEpg() = withContext(Dispatchers.IO) {
        epgDao.clearAll()
    }

    suspend fun toggleFavorite(channelId: String, currentlyFavorite: Boolean) {
        withContext(Dispatchers.IO) {
            channelDao.setFavorite(channelId, !currentlyFavorite)
        }
    }

    /**
     * Refreshes the channel catalog from an M3U playlist while keeping exact JioTV+ channel
     * numbers (from channel_number_map.json) and user favorites intact.
     */
    suspend fun importM3uPlaylist(m3uContent: String): Int = withContext(Dispatchers.IO) {
        val favorites = channelDao.getFavoriteIds().toSet()
        val parsed = M3uParser.parse(
            m3uContent = m3uContent,
            mapper = mapper,
            existingFavorites = favorites
        )
        if (parsed.isNotEmpty()) {
            channelDao.clearAll()
            channelDao.upsertAll(parsed.map { ChannelEntity.fromDomain(it) })
        }
        parsed.size
    }

    suspend fun resetToBundledCatalog() = withContext(Dispatchers.IO) {
        val favorites = channelDao.getFavoriteIds().toSet()
        val seedChannels = seedDataLoader.loadSeedChannels(mapper, favorites)
        channelDao.clearAll()
        channelDao.upsertAll(seedChannels.map { ChannelEntity.fromDomain(it) })
        val seedEpg = seedDataLoader.loadSeedEpg()
        epgDao.clearAll()
        epgDao.upsertAll(seedEpg.map { EpgEntity.fromDomain(it) })
    }
}
