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
        val extra = channelDao.countAdditional()
        (total - iptv - extra).coerceAtLeast(0)
    }

    /**
     * Non-destructively merges iptv-org Tamil channels (ID prefix `iptvorg_`, numbers 3001+)
     * alongside the user's primary JioTV Go or demo channels without overwriting them.
     */
    suspend fun syncIptvOrgTamil(m3uContent: String? = null): Int = withContext(Dispatchers.IO) {
        val raw = m3uContent ?: runCatching { seedDataLoader.loadBundledIptvOrgTamilM3u() }.getOrDefault("")
        if (raw.isBlank()) return@withContext 0
        val favorites = channelDao.getFavoriteIds().toSet()
        val reserved = channelDao.getChannelNumbersExcludingPrefix("iptvorg_").toSet()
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

    /**
     * Non-destructively merges a user-added additional IPTV M3U playlist (ID prefix `extra_<hash>_`,
     * numbers 4001+). Defaults untagged channels to Tamil while auto-routing any other languages
     * (Hindi, Malayalam, Telugu, Kannada, Bengali, Marathi, English) into their respective filter.
     */
    suspend fun syncAdditionalM3uPlaylist(url: String, m3uContent: String): Int = withContext(Dispatchers.IO) {
        if (m3uContent.isBlank()) return@withContext 0
        val prefix = additionalPlaylistPrefix(url)
        val favorites = channelDao.getFavoriteIds().toSet()
        val reserved = channelDao.getChannelNumbersExcludingPrefix(prefix).toSet()
        val parsed = M3uParser.parse(
            m3uContent = m3uContent,
            mapper = mapper,
            existingFavorites = favorites,
            defaultLanguage = AppLanguage.TAMIL,
            idPrefix = prefix,
            fallbackNumberStart = 4001,
            reservedNumbers = reserved,
            cleanDisplayNames = true
        )
        if (parsed.isNotEmpty()) {
            channelDao.replaceAdditionalChannels(prefix, parsed.map { ChannelEntity.fromDomain(it) })
        }
        parsed.size
    }

    suspend fun removeAdditionalM3uPlaylist(url: String) = withContext(Dispatchers.IO) {
        channelDao.clearAdditionalChannelsByPrefix(additionalPlaylistPrefix(url))
    }

    /**
     * Unified non-destructive sync for M3U playlists, direct `.m3u8`/`.mpd` stream links,
     * and Live TV addon manifests (`stremio://` / `manifest.json`).
     */
    suspend fun syncAdditionalSource(
        rawUrl: String,
        customName: String? = null,
        defaultLanguage: AppLanguage = AppLanguage.TAMIL
    ): com.omnijtv.app.data.remote.ApiResult<com.omnijtv.app.data.remote.ExtraImportResult> =
        withContext(Dispatchers.IO) {
            val normalized = com.omnijtv.app.data.remote.ExtraIptvImporter.normalizeLink(rawUrl)
            val prefix = additionalPlaylistPrefix(normalized)
            val favorites = channelDao.getFavoriteIds().toSet()
            val reserved = channelDao.getChannelNumbersExcludingPrefix(prefix).toSet()
            val res = com.omnijtv.app.data.remote.ExtraIptvImporter.fetchAndParse(
                rawUrl = normalized,
                prefix = prefix,
                mapper = mapper,
                existingFavorites = favorites,
                reservedNumbers = reserved,
                customName = customName,
                defaultLanguage = defaultLanguage,
                fallbackNumberStart = 4001
            )
            if (res is com.omnijtv.app.data.remote.ApiResult.Success && res.data.channels.isNotEmpty()) {
                channelDao.replaceAdditionalChannels(prefix, res.data.channels.map { ChannelEntity.fromDomain(it) })
            }
            res
        }

    companion object {
        fun additionalPlaylistPrefix(url: String): String {
            val normalized = com.omnijtv.app.data.remote.ExtraIptvImporter.normalizeLink(url).trim().lowercase()
            val hash = normalized.hashCode().toUInt().toString(16).padStart(8, '0')
            return "extra_${hash}_"
        }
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
