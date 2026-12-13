package dev.andikune.iocloud.data.storage

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Persistent local index for files stored in the dedicated iOCLOUD Telegram channel.
 * The index stores metadata only; file bytes remain in Telegram.
 */
data class VirtualFolder(
    val id: String,
    val name: String,
    val createdAt: Long
)

data class CloudFileRecord(
    val id: String,
    val telegramMessageId: Long,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val telegramFileId: Int,
    val thumbnailFileId: Int? = null,
    val durationSeconds: Int? = null,
    val folderId: String? = null,
    val deletedAt: Long? = null,
    val createdAt: Long
)

class LocalFileIndex(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "iocloud_file_index_v1",
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun folders(): List<VirtualFolder> = readFolders().sortedBy { it.name.lowercase() }

    @Synchronized
    fun createFolder(name: String): VirtualFolder {
        val normalized = name.trim()
        require(normalized.isNotEmpty()) { "Nama folder tidak boleh kosong." }
        require(normalized.length <= 80) { "Nama folder maksimal 80 karakter." }
        val existing = readFolders()
        require(existing.none { it.name.equals(normalized, ignoreCase = true) }) {
            "Folder dengan nama tersebut sudah ada."
        }
        val folder = VirtualFolder(UUID.randomUUID().toString(), normalized, System.currentTimeMillis())
        persistFolders(existing + folder)
        return folder
    }

    @Synchronized
    fun renameFolder(folderId: String, name: String) {
        val normalized = name.trim()
        require(normalized.isNotEmpty() && normalized.length <= 80) { "Nama folder harus 1–80 karakter." }
        val folders = readFolders()
        require(folders.any { it.id == folderId }) { "Folder tidak ditemukan." }
        require(folders.none { it.id != folderId && it.name.equals(normalized, ignoreCase = true) }) {
            "Folder dengan nama tersebut sudah ada."
        }
        persistFolders(folders.map { if (it.id == folderId) it.copy(name = normalized) else it })
    }

    @Synchronized
    fun deleteFolder(folderId: String) {
        val folders = readFolders()
        require(folders.any { it.id == folderId }) { "Folder tidak ditemukan." }
        check(readAll().none { it.folderId == folderId }) {
            "Folder masih berisi file. Pindahkan file terlebih dahulu."
        }
        persistFolders(folders.filterNot { it.id == folderId })
    }

    @Synchronized
    fun all(includeTrash: Boolean = false): List<CloudFileRecord> =
        readAll().filter { includeTrash || it.deletedAt == null }

    @Synchronized
    fun inFolder(folderId: String?): List<CloudFileRecord> =
        readAll().filter { it.deletedAt == null && it.folderId == folderId }

    @Synchronized
    fun trash(): List<CloudFileRecord> =
        readAll().filter { it.deletedAt != null }.sortedByDescending { it.deletedAt }

    @Synchronized
    fun upsert(record: CloudFileRecord) {
        require(record.id.isNotBlank()) { "ID file tidak boleh kosong." }
        require(record.telegramMessageId > 0L) { "ID pesan Telegram tidak valid." }
        require(record.fileName.isNotBlank()) { "Nama file tidak boleh kosong." }
        require(record.sizeBytes >= 0L) { "Ukuran file tidak valid." }
        if (record.folderId != null) {
            require(readFolders().any { it.id == record.folderId }) { "Folder file tidak ditemukan." }
        }
        val records = readAll()
        val existing = records.firstOrNull { it.id == record.id }
        // Telegram history refresh must never undo a user's local folder or Trash decision.
        val merged = if (existing == null) record else record.copy(
            folderId = existing.folderId ?: record.folderId,
            deletedAt = existing.deletedAt
        )
        val updated = records.filterNot { it.id == record.id }.toMutableList()
        updated.add(merged)
        persist(updated)
    }

    @Synchronized
    fun moveToFolder(fileId: String, folderId: String?) {
        if (folderId != null) check(readFolders().any { it.id == folderId }) { "Folder tujuan tidak ditemukan." }
        update(fileId) { it.copy(folderId = folderId) }
    }

    @Synchronized
    fun moveToTrash(fileId: String, deletedAt: Long = System.currentTimeMillis()) {
        update(fileId) { it.copy(deletedAt = deletedAt) }
    }

    @Synchronized
    fun restore(fileId: String) {
        update(fileId) { it.copy(deletedAt = null) }
    }

    @Synchronized
    fun permanentlyDelete(fileId: String) {
        val records = readAll()
        check(records.any { it.id == fileId }) { "File tidak ditemukan." }
        persist(records.filterNot { it.id == fileId })
    }

    /**
     * Reconciles the local index only after a complete channel-history scan.
     * Message IDs still present in Telegram retain their local folder and Trash metadata.
     */
    @Synchronized
    fun removeMessagesMissingFromChannel(messageIds: Set<Long>): Int {
        val records = readAll()
        val retained = records.filter { it.telegramMessageId in messageIds }
        val removed = records.size - retained.size
        if (removed > 0) persist(retained)
        return removed
    }

    @Synchronized
    fun clearIndex() {
        check(preferences.edit().remove(KEY_RECORDS).remove(KEY_FOLDERS).commit()) {
            "Indeks file dan folder gagal dibersihkan."
        }
    }

    private fun update(fileId: String, transform: (CloudFileRecord) -> CloudFileRecord) {
        val records = readAll()
        val index = records.indexOfFirst { it.id == fileId }
        check(index >= 0) { "File tidak ditemukan." }
        records[index] = transform(records[index])
        persist(records)
    }

    private fun readFolders(): List<VirtualFolder> {
        val raw = preferences.getString(KEY_FOLDERS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                VirtualFolder(item.getString("id"), item.getString("name"), item.optLong("created_at", 0L))
            }
        }.getOrElse {
            throw IllegalStateException("Indeks folder iOCLOUD rusak; data tidak dihapus otomatis.", it)
        }
    }

    private fun persistFolders(folders: List<VirtualFolder>) {
        val array = JSONArray()
        folders.forEach { folder ->
            array.put(JSONObject().apply {
                put("id", folder.id)
                put("name", folder.name)
                put("created_at", folder.createdAt)
            })
        }
        check(preferences.edit().putString(KEY_FOLDERS, array.toString()).commit()) {
            "Indeks folder iOCLOUD gagal disimpan."
        }
    }

    private fun readAll(): MutableList<CloudFileRecord> {
        val raw = preferences.getString(KEY_RECORDS, null) ?: return mutableListOf()
        return runCatching {
            val array = JSONArray(raw)
            MutableList(array.length()) { index ->
                val item = array.getJSONObject(index)
                CloudFileRecord(
                    id = item.getString("id"),
                    telegramMessageId = item.getLong("message_id"),
                    fileName = item.getString("name"),
                    mimeType = item.optString("mime_type", "application/octet-stream"),
                    sizeBytes = item.optLong("size_bytes", 0L),
                    telegramFileId = item.optInt("file_id", 0),
                    thumbnailFileId = item.optInt("thumbnail_file_id", 0).takeIf { it > 0 },
                    durationSeconds = item.optInt("duration_seconds", 0).takeIf { it > 0 },
                    folderId = item.optString("folder_id").takeIf { it.isNotBlank() },
                    deletedAt = if (item.isNull("deleted_at")) null else item.optLong("deleted_at"),
                    createdAt = item.optLong("created_at", 0L)
                )
            }
        }.getOrElse {
            throw IllegalStateException("Indeks file iOCLOUD rusak; data tidak dihapus otomatis.", it)
        }
    }

    private fun persist(records: List<CloudFileRecord>) {
        val array = JSONArray()
        records.forEach { record ->
            array.put(JSONObject().apply {
                put("id", record.id)
                put("message_id", record.telegramMessageId)
                put("name", record.fileName)
                put("mime_type", record.mimeType)
                put("size_bytes", record.sizeBytes)
                put("file_id", record.telegramFileId)
                put("thumbnail_file_id", record.thumbnailFileId ?: 0)
                put("duration_seconds", record.durationSeconds ?: 0)
                put("folder_id", record.folderId)
                put("deleted_at", record.deletedAt)
                put("created_at", record.createdAt)
            })
        }
        check(preferences.edit().putString(KEY_RECORDS, array.toString()).commit()) {
            "Indeks file iOCLOUD gagal disimpan."
        }
    }

    private companion object {
        const val KEY_RECORDS = "cloud_file_records"
        const val KEY_FOLDERS = "virtual_folders"
    }
}
