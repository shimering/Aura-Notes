package com.auranotes.android.core.data.db

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "notes",
    indices = [
        Index("parent_id"),
        Index("updated_at")
    ]
)
data class NoteEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "parent_id")
    val parentId: String?,
    @ColumnInfo(name = "is_folder")
    val isFolder: Boolean,
    @ColumnInfo(name = "pinned")
    val pinned: Boolean,
    @ColumnInfo(name = "color")
    val color: String,
    @ColumnInfo(name = "tags_json")
    val tagsJson: String,
    @ColumnInfo(name = "payload_json")
    val payloadJson: String,
    @ColumnInfo(name = "searchable_text")
    val searchableText: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long
)

@Fts4(contentEntity = NoteEntity::class)
@Entity(tableName = "notes_fts")
data class NoteFtsEntity(
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "tags_json")
    val tagsJson: String,
    @ColumnInfo(name = "searchable_text")
    val searchableText: String
)

/**
 * Lightweight projection for reading notes without ever pulling a large
 * `payload_json` or `searchable_text` blob into Android's 2 MB CursorWindow.
 */
data class NoteRowMeta(
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "payload_head")
    val payloadHead: String,
    @ColumnInfo(name = "payload_length")
    val payloadLength: Int
)

@Dao
interface NoteDao {
    @Query(
        """
        SELECT id, updated_at,
               substr(payload_json, 1, 64) AS payload_head,
               length(payload_json) AS payload_length
        FROM notes
        ORDER BY pinned DESC, updated_at DESC
        """
    )
    fun observeAllMeta(): Flow<List<NoteRowMeta>>

    @Query(
        """
        SELECT id, updated_at,
               substr(payload_json, 1, 64) AS payload_head,
               length(payload_json) AS payload_length
        FROM notes
        ORDER BY pinned DESC, updated_at DESC
        """
    )
    suspend fun getAllMetaOnce(): List<NoteRowMeta>

    @Query(
        """
        SELECT id, updated_at,
               substr(payload_json, 1, 64) AS payload_head,
               length(payload_json) AS payload_length
        FROM notes
        WHERE id = :id
        LIMIT 1
        """
    )
    suspend fun getMetaById(id: String): NoteRowMeta?

    @Query("SELECT substr(payload_json, :start1Based, :chunkLen) FROM notes WHERE id = :id LIMIT 1")
    suspend fun readPayloadChunk(id: String, start1Based: Int, chunkLen: Int): String?

    @Query(
        """
        UPDATE notes
        SET payload_json = :marker,
            searchable_text = CASE
                WHEN length(searchable_text) > :maxSearchableChars
                THEN substr(searchable_text, 1, :maxSearchableChars)
                ELSE searchable_text
            END
        WHERE id = :id
        """
    )
    suspend fun markPayloadOffloaded(id: String, marker: String, maxSearchableChars: Int)

    @Query("SELECT COUNT(*) FROM notes")
    suspend fun count(): Int

    @Upsert
    suspend fun upsert(entity: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE notes SET parent_id = :newParentId, updated_at = :now WHERE parent_id = :deletedFolderId")
    suspend fun promoteChildren(deletedFolderId: String, newParentId: String?, now: Long)

    @Query(
        """
        SELECT notes.id, notes.updated_at,
               substr(notes.payload_json, 1, 64) AS payload_head,
               length(notes.payload_json) AS payload_length
        FROM notes
        JOIN notes_fts ON notes.rowid = notes_fts.rowid
        WHERE notes_fts MATCH :ftsQuery
        ORDER BY notes.pinned DESC, notes.updated_at DESC
        """
    )
    suspend fun searchFtsMeta(ftsQuery: String): List<NoteRowMeta>
}

@Database(
    entities = [NoteEntity::class, NoteFtsEntity::class],
    version = 1,
    exportSchema = true
)
abstract class AuraDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao

    companion object {
        @Volatile
        private var instance: AuraDatabase? = null

        fun getInstance(context: Context): AuraDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AuraDatabase::class.java,
                    "aura_notes.db"
                ).build().also { instance = it }
            }
    }
}
