package app.pocketnotes

import android.app.Application
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.util.UUID
import kotlinx.coroutines.flow.Flow

// Days are local calendar dates stored as yyyy-MM-dd, so they sort and survive time zone changes.
// The unique draftKey (the file name for images) stops one draft from being saved twice.

@Entity(tableName = "images", indices = [Index("file", unique = true)])
data class ImageItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val day: String,
    val file: String,
)

@Entity(tableName = "links", indices = [Index("draftKey", unique = true)])
data class LinkItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val day: String,
    val url: String,
    val description: String,
    val draftKey: String = UUID.randomUUID().toString(),
)

@Entity(tableName = "notes", indices = [Index("draftKey", unique = true)])
data class NoteItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val body: String,
    val draftKey: String = UUID.randomUUID().toString(),
)

@Dao
interface ItemDao {
    @Query("SELECT * FROM images ORDER BY day DESC, createdAt DESC, id DESC")
    fun images(): Flow<List<ImageItem>>

    @Query("SELECT * FROM links ORDER BY createdAt DESC, id DESC")
    fun links(): Flow<List<LinkItem>>

    @Query("SELECT * FROM notes ORDER BY createdAt DESC, id DESC")
    fun notes(): Flow<List<NoteItem>>

    @Insert
    suspend fun insert(item: ImageItem): Long

    @Insert
    suspend fun insert(item: LinkItem): Long

    @Insert
    suspend fun insert(item: NoteItem): Long

    @Query("UPDATE images SET day = :day WHERE id = :id")
    suspend fun updateImage(id: Long, day: String): Int

    @Query("UPDATE links SET url = :url, description = :description WHERE id = :id")
    suspend fun updateLink(id: Long, url: String, description: String): Int

    @Query("UPDATE notes SET body = :body WHERE id = :id")
    suspend fun updateNote(id: Long, body: String): Int

    @Query("DELETE FROM images WHERE id = :id")
    suspend fun deleteImage(id: Long): Int

    @Query("DELETE FROM links WHERE id = :id")
    suspend fun deleteLink(id: Long): Int

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNote(id: Long): Int

    @Query("SELECT COUNT(*) FROM images WHERE file = :file")
    suspend fun countImageFile(file: String): Int

    @Query("SELECT id FROM images WHERE file = :file")
    suspend fun findImage(file: String): Long?

    @Query("SELECT id FROM links WHERE draftKey = :draftKey")
    suspend fun findLink(draftKey: String): Long?

    @Query("SELECT id FROM notes WHERE draftKey = :draftKey")
    suspend fun findNote(draftKey: String): Long?
}

// Never add a destructive fallback. Every schema change needs a tested migration.
@Database(entities = [ImageItem::class, LinkItem::class, NoteItem::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun items(): ItemDao
}

/** Android's default corruption handler deletes the database. Keep the file and fail instead. */
private object KeepCorruptFile : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val room = configuration.callback
        val safe = object : SupportSQLiteOpenHelper.Callback(room.version) {
            override fun onConfigure(db: SupportSQLiteDatabase) = room.onConfigure(db)
            override fun onCreate(db: SupportSQLiteDatabase) = room.onCreate(db)
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                room.onUpgrade(db, oldVersion, newVersion)
            override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                room.onDowngrade(db, oldVersion, newVersion)
            override fun onOpen(db: SupportSQLiteDatabase) = room.onOpen(db)
            override fun onCorruption(db: SupportSQLiteDatabase) = Unit
        }
        return FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
                .name(configuration.name)
                .callback(safe)
                .build()
        )
    }
}

class PocketApp : Application() {
    val database: AppDatabase by lazy {
        Room.databaseBuilder(this, AppDatabase::class.java, "pocket_notes.db")
            .openHelperFactory(KeepCorruptFile)
            .build()
    }
}
