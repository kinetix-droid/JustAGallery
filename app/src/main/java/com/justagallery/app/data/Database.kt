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

/**
 * Camera model and lens read from EXIF in the background, kept apart so a MediaStore rescan never wipes them.
 * The lens name is what tells a front-camera selfie from a back-camera shot.
 */
@Entity(tableName = "meta")
data class Meta(@PrimaryKey val uri: String, val camera: String, @ColumnInfo(defaultValue = "''") val lens: String = "")

@Entity(tableName = "favorites")
data class Favorite(@PrimaryKey val uri: String)

// Legacy v1.2 tables (OCR text and face groups). The features are gone in v2.0, but the entities stay declared so the
// Room schema is byte-for-byte what v1.2 devices already have: upgrades open instantly and Vault / Favorites data is never touched.
/** Retired in v2.0: no code reads or writes this table any more. */
@Entity(tableName = "ocr")
data class OcrRow(@PrimaryKey val uri: String, val text: String)

/** Retired in v2.0 (see above). */
@Entity(tableName = "people")
data class Person(@PrimaryKey val id: Long, val name: String, val avatar: String)

/** Retired in v2.0 (see above). */
@Entity(tableName = "faces")
data class FaceRow(@PrimaryKey val fkey: String, val uri: String, val personId: Long, val vec: String)

/** Retired in v2.0 (see above). */
@Entity(tableName = "faces_done")
data class FaceDone(@PrimaryKey val uri: String)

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
    @Query("SELECT uri FROM favorites") suspend fun favoriteUris(): List<String>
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

/** v2 -> v3: the lens name. Camera rows are cleared so the background index reads them again, now with the lens. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE meta ADD COLUMN lens TEXT NOT NULL DEFAULT ''")
        db.execSQL("DELETE FROM meta")
    }
}

/** v3 -> v4: adds the tables v1.2 introduced. Nothing existing is touched, so favorites and caches survive. Kept as is for upgrades. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS ocr (uri TEXT NOT NULL, text TEXT NOT NULL, PRIMARY KEY(uri))")
        db.execSQL("CREATE TABLE IF NOT EXISTS people (id INTEGER NOT NULL, name TEXT NOT NULL, avatar TEXT NOT NULL, PRIMARY KEY(id))")
        db.execSQL("CREATE TABLE IF NOT EXISTS faces (fkey TEXT NOT NULL, uri TEXT NOT NULL, personId INTEGER NOT NULL, vec TEXT NOT NULL, PRIMARY KEY(fkey))")
        db.execSQL("CREATE TABLE IF NOT EXISTS faces_done (uri TEXT NOT NULL, PRIMARY KEY(uri))")
    }
}

@Database(
    entities = [Media::class, Favorite::class, Meta::class, OcrRow::class, Person::class, FaceRow::class, FaceDone::class],
    version = 4, exportSchema = false
)
abstract class GalleryDatabase : RoomDatabase() {
    abstract fun dao(): MediaDao
}
