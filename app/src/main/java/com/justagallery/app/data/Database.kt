package com.justagallery.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "media")
data class Media(
    @PrimaryKey val uri: String,
    val id: Long,
    val path: String,
    val name: String,
    val mimeType: String,
    val isVideo: Boolean,
    val dateTaken: Long,
    val duration: Long,
    val size: Long,
    val bucketId: Long,
    val bucketName: String,
    @ColumnInfo(defaultValue = "0") val width: Int = 0,
    @ColumnInfo(defaultValue = "0") val height: Int = 0,
)

/** Camera model read from EXIF in the background, kept apart so a MediaStore rescan never wipes it. */
@Entity(tableName = "meta")
data class Meta(@PrimaryKey val uri: String, val camera: String)

@Entity(tableName = "favorites")
data class Favorite(@PrimaryKey val uri: String)

@Dao
interface MediaDao {
    @Query("SELECT * FROM media ORDER BY dateTaken DESC") fun observe(): Flow<List<Media>>
    @Query("SELECT * FROM media") suspend fun snapshot(): List<Media>
    @Upsert suspend fun upsert(items: List<Media>)
    @Query("DELETE FROM media WHERE uri IN (:uris)") suspend fun delete(uris: List<String>)

    @Query("SELECT * FROM meta") fun metas(): Flow<List<Meta>>
    @Query("SELECT uri FROM media WHERE isVideo = 0 AND uri NOT IN (SELECT uri FROM meta) LIMIT :n")
    suspend fun unindexed(n: Int): List<String>
    @Upsert suspend fun putMeta(rows: List<Meta>)
    @Query("DELETE FROM meta WHERE uri NOT IN (SELECT uri FROM media)") suspend fun pruneMeta()

    @Query("SELECT uri FROM favorites") fun favorites(): Flow<List<String>>
    @Upsert suspend fun addFavorite(favorite: Favorite)
    @Delete suspend fun removeFavorite(favorite: Favorite)
}

/** v1 -> v2: resolution columns and the camera-model table. Favorites are kept. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE media ADD COLUMN width INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE media ADD COLUMN height INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE IF NOT EXISTS meta (uri TEXT NOT NULL, camera TEXT NOT NULL, PRIMARY KEY(uri))")
    }
}

@Database(entities = [Media::class, Favorite::class, Meta::class], version = 2, exportSchema = false)
abstract class GalleryDatabase : RoomDatabase() {
    abstract fun dao(): MediaDao
}
