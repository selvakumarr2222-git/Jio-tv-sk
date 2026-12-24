package com.omnijtv.app.data.local.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface ChannelDao {
    @Query("SELECT * FROM channels ORDER BY channelNumber ASC")
    fun observeAllChannels(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels ORDER BY channelNumber ASC")
    suspend fun getAllChannelsSnapshot(): List<ChannelEntity>

    @Query("SELECT id FROM channels WHERE isFavorite = 1")
    suspend fun getFavoriteIds(): List<String>

    @Query("SELECT COUNT(*) FROM channels")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM channels WHERE id LIKE 'iptvorg_%'")
    suspend fun countIptvOrg(): Int

    @Query("SELECT channelNumber FROM channels WHERE id NOT LIKE 'iptvorg_%'")
    suspend fun getPrimaryChannelNumbers(): List<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(channels: List<ChannelEntity>)

    @Query("UPDATE channels SET isFavorite = :isFavorite WHERE id = :channelId")
    suspend fun setFavorite(channelId: String, isFavorite: Boolean)

    @Query("DELETE FROM channels WHERE id NOT LIKE 'iptvorg_%'")
    suspend fun clearPrimaryChannels()

    @Query("DELETE FROM channels WHERE id LIKE 'iptvorg_%'")
    suspend fun clearIptvOrgChannels()

    @Query("DELETE FROM channels")
    suspend fun clearAll()
}

@Dao
interface EpgDao {
    @Query("SELECT * FROM epg_programs ORDER BY startTimeMs ASC")
    fun observeAllEpg(): Flow<List<EpgEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(programs: List<EpgEntity>)

    @Query("DELETE FROM epg_programs")
    suspend fun clearAll()
}

@Database(
    entities = [ChannelEntity::class, EpgEntity::class],
    version = 2,
    exportSchema = true
)
abstract class OmniJtvDatabase : RoomDatabase() {
    abstract fun channelDao(): ChannelDao
    abstract fun epgDao(): EpgDao
}
