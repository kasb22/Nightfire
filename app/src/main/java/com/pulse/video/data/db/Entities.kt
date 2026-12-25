package com.pulse.video.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.Database
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "streams")
data class StreamEntity(
    @PrimaryKey val url: String,
    val name: String,          // 自动提取的房间号
    val protocol: String,      // HLS / RTMP / RTSP
    val favorite: Boolean = false,
    val online: Boolean = false,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "records")
data class RecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val room: String,
    val fileName: String,
    val path: String,
    val startedAt: Long,
    val endedAt: Long,
    val sizeBytes: Long,
    val reason: String = "手动停止"
)

@Dao
interface StreamDao {
    @Query("SELECT * FROM streams ORDER BY online DESC, addedAt DESC")
    fun observeAll(): Flow<List<StreamEntity>>

    @Query("SELECT * FROM streams WHERE favorite = 1 ORDER BY online DESC, addedAt DESC")
    fun observeFavorites(): Flow<List<StreamEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: StreamEntity)

    @Update
    suspend fun update(item: StreamEntity)

    @Delete
    suspend fun delete(item: StreamEntity)

    @Query("DELETE FROM streams WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Query("UPDATE streams SET favorite = :fav WHERE url = :url")
    suspend fun setFavorite(url: String, fav: Boolean)

    @Query("UPDATE streams SET online = :online WHERE url = :url")
    suspend fun setOnline(url: String, online: Boolean)

    @Query("SELECT * FROM streams WHERE url = :url")
    suspend fun find(url: String): StreamEntity?
}

@Dao
interface RecordDao {
    @Query("SELECT * FROM records ORDER BY endedAt DESC LIMIT 100")
    fun observeAll(): Flow<List<RecordEntity>>

    @Insert
    suspend fun insert(item: RecordEntity): Long

    @Delete
    suspend fun delete(item: RecordEntity)

    @Query("DELETE FROM records")
    suspend fun deleteAll()
}

@Database(entities = [StreamEntity::class, RecordEntity::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun streamDao(): StreamDao
    abstract fun recordDao(): RecordDao

    companion object {
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE records ADD COLUMN reason TEXT NOT NULL DEFAULT '手动停止'")
            }
        }
    }
}
