package com.omnijtv.app.data.repository

import com.omnijtv.app.core.model.AppLanguage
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

    fun observeAllEpg(): Flow<Map<String, List<EpgProgram>>> {
        val now = System.currentTimeMillis()
        val minEndMs = now - 2 * 60 * 60 * 1000L
        val maxStartMs = now + 36 * 60 * 60 * 1000L
        return epgDao.observeEpgWindow(minEndMs, maxStartMs).map { list ->
            list.map { it.toDomain() }.groupBy { it.channelId }
        }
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
            epgDao.replaceAllEpg(programs.map { EpgEntity.fromDomain(it) })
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
     * Refreshes the primary channel catalog from an M3U playlist while keeping exact JioTV+
     * channel numbers, user favorites, and merged IPTV-org Tamil channels intact.
     */
    suspend fun importM3uPlaylist(m3uContent: String): Int = withContext(Dispatchers.IO) {
        val favorites = channelDao.getFavoriteIds().toSet()
        val parsed = M3uParser.parse(
            m3uContent = m3uContent,
            mapper = mapper,
            existingFavorites = favorites
        )
        if (parsed.isNotEmpty()) {
            channelDao.replacePrimaryChannels(parsed.map { ChannelEntity.fromDomain(it) })
        }
        parsed.size
    }

    suspend fun hasIptvOrgChannels(): Boolean = withContext(Dispatchers.IO) {
        channelDao.countIptvOrg() > 0
    }

    suspend fun countPrimaryChannels(): Int = withContext(Dispatchers.IO) {
        val total = channelDao.count()
        val iptv = channelDao.countIptvOrg()
        (total - iptv).coerceAtLeast(0)
    }

    /**
     * Non-destructively merges iptv-org Tamil channels (ID prefix `iptvorg_`, numbers 3001+)
     * alongside the user's primary JioTV Go or demo channels without overwriting them.
     */
    suspend fun syncIptvOrgTamil(m3uContent: String? = null): Int = withContext(Dispatchers.IO) {
        val raw = m3uContent ?: runCatching { seedDataLoader.loadBundledIptvOrgTamilM3u() }.getOrDefault("")
        if (raw.isBlank()) return@withContext 0
        val favorites = channelDao.getFavoriteIds().toSet()
        val reserved = channelDao.getPrimaryChannelNumbers().toSet()
        val parsed = M3uParser.parse(
            m3uContent = raw,
            mapper = mapper,
            existingFavorites = favorites,
            defaultLanguage = AppLanguage.TAMIL,
            idPrefix = "iptvorg_",
            fallbackNumberStart = 3001,
            reservedNumbers = reserved,
            cleanDisplayNames = true
        )
        if (parsed.isNotEmpty()) {
            channelDao.replaceIptvOrgChannels(parsed.map { ChannelEntity.fromDomain(it) })
        }
        parsed.size
    }

    suspend fun removeIptvOrgTamil() = withContext(Dispatchers.IO) {
        channelDao.clearIptvOrgChannels()
    }

    suspend fun resetToBundledCatalog(keepIptvOrg: Boolean = true) = withContext(Dispatchers.IO) {
        val favorites = channelDao.getFavoriteIds().toSet()
        val seedChannels = seedDataLoader.loadSeedChannels(mapper, favorites)
        val entities = seedChannels.map { ChannelEntity.fromDomain(it) }
        if (keepIptvOrg) {
            channelDao.replacePrimaryChannels(entities)
        } else {
            channelDao.replaceAllChannels(entities)
        }
        val seedEpg = seedDataLoader.loadSeedEpg()
        epgDao.replaceAllEpg(seedEpg.map { EpgEntity.fromDomain(it) })
    }
}
