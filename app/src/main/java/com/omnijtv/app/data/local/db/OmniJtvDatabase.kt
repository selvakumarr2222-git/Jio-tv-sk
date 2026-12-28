package com.omnijtv.app.data.local.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

    @Query("SELECT COUNT(*) FROM channels WHERE id LIKE 'extra_%'")
    suspend fun countAdditional(): Int

    @Query("SELECT channelNumber FROM channels WHERE id NOT LIKE 'iptvorg_%' AND id NOT LIKE 'extra_%'")
    suspend fun getPrimaryChannelNumbers(): List<Int>

    @Query("SELECT channelNumber FROM channels WHERE id NOT LIKE :prefix || '%'")
    suspend fun getChannelNumbersExcludingPrefix(prefix: String): List<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(channels: List<ChannelEntity>)

    @Query("UPDATE channels SET isFavorite = :isFavorite WHERE id = :channelId")
    suspend fun setFavorite(channelId: String, isFavorite: Boolean)

    @Query("DELETE FROM channels WHERE id NOT LIKE 'iptvorg_%' AND id NOT LIKE 'extra_%'")
    suspend fun clearPrimaryChannels()

    @Query("DELETE FROM channels WHERE id LIKE 'iptvorg_%'")
    suspend fun clearIptvOrgChannels()

    @Query("DELETE FROM channels WHERE id LIKE :prefix || '%'")
    suspend fun clearAdditionalChannelsByPrefix(prefix: String)

    @Query("DELETE FROM channels")
    suspend fun clearAll()

    @Transaction
    suspend fun replacePrimaryChannels(channels: List<ChannelEntity>) {
        clearPrimaryChannels()
        upsertAll(channels)
    }

    @Transaction
    suspend fun replaceIptvOrgChannels(channels: List<ChannelEntity>) {
        clearIptvOrgChannels()
        upsertAll(channels)
    }

    @Transaction
    suspend fun replaceAdditionalChannels(prefix: String, channels: List<ChannelEntity>) {
        clearAdditionalChannelsByPrefix(prefix)
        upsertAll(channels)
    }

    @Transaction
    suspend fun replaceAllChannels(channels: List<ChannelEntity>) {
        clearAll()
        upsertAll(channels)
    }
}

@Dao
interface EpgDao {
    @Query("SELECT * FROM epg_programs ORDER BY startTimeMs ASC")
    fun observeAllEpg(): Flow<List<EpgEntity>>

    @Query(
        "SELECT * FROM epg_programs WHERE endTimeMs >= :minEndTimeMs AND startTimeMs <= :maxStartTimeMs ORDER BY startTimeMs ASC"
    )
    fun observeEpgWindow(minEndTimeMs: Long, maxStartTimeMs: Long): Flow<List<EpgEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(programs: List<EpgEntity>)

    @Query("DELETE FROM epg_programs")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAllEpg(programs: List<EpgEntity>) {
        clearAll()
        upsertAll(programs)
    }
}

@Database(
    entities = [ChannelEntity::class, EpgEntity::class],
    version = 3,
    exportSchema = true
)
abstract class OmniJtvDatabase : RoomDatabase() {
    abstract fun channelDao(): ChannelDao
    abstract fun epgDao(): EpgDao

    companion object {
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_epg_programs_channelId ON epg_programs (channelId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_epg_programs_startTimeMs ON epg_programs (startTimeMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_epg_programs_endTimeMs ON epg_programs (endTimeMs)")
            }
        }
    }
}
