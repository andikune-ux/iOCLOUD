package dev.andikune.iocloud.data.storage

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent local index for files stored in the dedicated iOCLOUD Telegram channel.
 * The index stores metadata only; file bytes remain in Telegram.
 */
data class CloudFileRecord(
    val id: String,
    val telegramMessageId: Long,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val telegramFileId: Int,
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
        val records = readAll().filterNot { it.id == record.id }.toMutableList()
        records.add(record)
        persist(records)
    }

    @Synchronized
    fun moveToFolder(fileId: String, folderId: String?) {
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

    @Synchronized
    fun clearIndex() {
        check(preferences.edit().remove(KEY_RECORDS).commit()) {
            "Indeks file gagal dibersihkan."
        }
    }

    private fun update(fileId: String, transform: (CloudFileRecord) -> CloudFileRecord) {
        val records = readAll()
        val index = records.indexOfFirst { it.id == fileId }
        check(index >= 0) { "File tidak ditemukan." }
        records[index] = transform(records[index])
        persist(records)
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
    }
}
