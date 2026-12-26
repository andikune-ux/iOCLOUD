package dev.andikune.iocloud.data.storage

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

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
    val createdAt: Long,
    val capturedAt: Long? = null,
    val backupSourceId: String? = null,
    val backupVersion: Long? = null,
    val backupSha256: String? = null,
    val remoteUniqueId: String? = null
)

class LocalFileIndex(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "iocloud_file_index_v1",
        Context.MODE_PRIVATE
    )

    private val database = LocalFileIndexDatabase.getInstance(context.applicationContext)

    init {
        migrateLegacyPreferences()
    }

    private fun migrateLegacyPreferences() {
        if (preferences.getBoolean(KEY_SQLITE_MIGRATED, false)) return
        val legacyRecords = preferences.getString(KEY_RECORDS, null)?.let(::parseLegacyRecords).orEmpty()
        val legacyFolders = preferences.getString(KEY_FOLDERS, null)?.let(::parseLegacyFolders).orEmpty()
        // The import is transactional and conflict-ignoring, so retrying after process death is safe.
        database.importLegacy(legacyRecords, legacyFolders)
        check(preferences.edit().putBoolean(KEY_SQLITE_MIGRATED, true).commit()) {
            "Penanda migrasi indeks SQLite gagal disimpan; data lama tetap dipertahankan."
        }
        check(preferences.edit().remove(KEY_RECORDS).remove(KEY_FOLDERS).commit()) {
            "Indeks lama belum dapat dibersihkan; data SQLite sudah tersimpan dan migrasi tidak akan diulang."
        }
    }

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
        check(database.readFiles(includeTrash = true).none { it.folderId == folderId }) {
            "Folder masih berisi file. Pindahkan file terlebih dahulu."
        }
        persistFolders(folders.filterNot { it.id == folderId })
    }

    @Synchronized
    fun all(includeTrash: Boolean = false): List<CloudFileRecord> =
        database.readFiles(includeTrash)

    @Synchronized
    fun inFolder(folderId: String?): List<CloudFileRecord> =
        database.readFilesInFolder(folderId)

    @Synchronized
    fun trash(): List<CloudFileRecord> =
        database.readTrash()

    /** Persist original capture time recovered from a verified local media copy. */
    @Synchronized
    fun updateCapturedAt(fileId: String, capturedAt: Long): Boolean {
        if (fileId.isBlank() || capturedAt <= 0L) return false
        val records = readAll()
        val position = records.indexOfFirst { it.id == fileId }
        if (position < 0 || records[position].capturedAt != null) return false
        records[position] = records[position].copy(capturedAt = capturedAt)
        persist(records)
        return true
    }

    @Synchronized
    fun upsert(record: CloudFileRecord) {
        require(record.id.isNotBlank()) { "ID file tidak boleh kosong." }
        require(record.telegramMessageId > 0L) { "ID pesan Telegram tidak valid." }
        require(record.fileName.isNotBlank()) { "Nama file tidak boleh kosong." }
        require(record.sizeBytes >= 0L) { "Ukuran file tidak valid." }
        if (preferences.getBoolean(permanentDeleteKey(record.telegramMessageId), false)) return
        val records = readAll()
        val existing = records.firstOrNull { it.id == record.id }
        val validBackupIdentity = record.backupSourceId
            ?.takeIf { record.backupVersion != null && record.backupSha256?.matches(Regex("[a-fA-F0-9]{64}")) == true }
        val duplicateRecords = records.filter { candidate ->
            if (candidate.id == record.id) return@filter false
            val sameRemoteMedia = !record.remoteUniqueId.isNullOrBlank() &&
                !candidate.remoteUniqueId.isNullOrBlank() &&
                candidate.remoteUniqueId == record.remoteUniqueId
            // Telegram can expose the same uploaded media through different message
            // representations with different remote IDs (for example, document vs video).
            // Exact filename + byte size + MIME type is the fallback identity; this also
            // reconciles duplicate rows already present in the local index during history sync.
            val sameFallbackIdentity =
                candidate.fileName.equals(record.fileName, ignoreCase = true) &&
                    candidate.sizeBytes == record.sizeBytes &&
                    candidate.mimeType.equals(record.mimeType, ignoreCase = true) &&
                    (candidate.durationSeconds == null || record.durationSeconds == null ||
                        candidate.durationSeconds == record.durationSeconds)
            sameRemoteMedia || sameFallbackIdentity ||
                (validBackupIdentity != null &&
                    candidate.backupSourceId == validBackupIdentity &&
                    candidate.backupVersion == record.backupVersion &&
                    candidate.backupSha256.equals(record.backupSha256, ignoreCase = true))
        }
        val prior = existing ?: duplicateRecords.maxByOrNull { it.telegramMessageId }
        // TDLib remote.uniqueId identifies the same underlying media across distinct
        // Telegram messages. Keep one local entry, prefer the newest live message
        // reference, and preserve the user's local name/folder/trash decisions.
        val newestMessageId = (duplicateRecords + record).maxOf { it.telegramMessageId }
        val selected = if (record.telegramMessageId == newestMessageId) record
            else duplicateRecords.first { it.telegramMessageId == newestMessageId }
        val metadataSources = listOfNotNull(existing) + duplicateRecords
        val merged = selected.copy(
            fileName = prior?.fileName ?: selected.fileName,
            thumbnailFileId = selected.thumbnailFileId
                ?: metadataSources.firstNotNullOfOrNull { it.thumbnailFileId },
            durationSeconds = selected.durationSeconds
                ?: metadataSources.firstNotNullOfOrNull { it.durationSeconds },
            folderId = metadataSources.firstNotNullOfOrNull { it.folderId } ?: selected.folderId,
            deletedAt = metadataSources.firstNotNullOfOrNull { it.deletedAt } ?: selected.deletedAt,
            backupSourceId = metadataSources.firstNotNullOfOrNull { it.backupSourceId } ?: selected.backupSourceId,
            backupVersion = metadataSources.firstNotNullOfOrNull { it.backupVersion } ?: selected.backupVersion,
            backupSha256 = metadataSources.firstNotNullOfOrNull { it.backupSha256 } ?: selected.backupSha256,
            capturedAt = selected.capturedAt ?: metadataSources.firstNotNullOfOrNull { it.capturedAt },
            remoteUniqueId = selected.remoteUniqueId
                ?: metadataSources.firstNotNullOfOrNull { it.remoteUniqueId }
        )
        val duplicateIds = duplicateRecords.mapTo(HashSet()) { it.id }
        val updated = records.filterNot { it.id == record.id || it.id in duplicateIds }.toMutableList()
        updated.add(merged)
        persist(updated)
        val pendingKey = pendingFileKey(record.telegramMessageId)
        val pendingRaw = preferences.getString(pendingKey, null)
        if (pendingRaw != null) {
            val event = ChannelMetadataEvent.parse(ChannelMetadataEvent.PREFIX + pendingRaw)
            if (event != null) {
                if (event.kind == "file_delete") {
                    permanentlyDeleteByMessageId(record.telegramMessageId)
                } else {
                    val latest = readAll()
                    val position = latest.indexOfFirst { it.telegramMessageId == record.telegramMessageId }
                    if (position >= 0) {
                        latest[position] = latest[position].copy(
                            fileName = event.name ?: latest[position].fileName,
                            folderId = event.folderId?.takeUnless { isFolderDeletedAfter(it, event) },
                            deletedAt = event.deletedAt
                        )
                        persist(latest)
                    }
                }
            }
            preferences.edit().remove(pendingKey).apply()
        }
    }

    /** Keeps a four-slot rotating list of the latest successful uploads for the Home screen. */
    @Synchronized
    fun addRecentUpload(fileId: String) = synchronized(RECENT_UPLOAD_LOCK) {
        require(fileId.isNotBlank()) { "ID file terbaru tidak boleh kosong." }
        val raw = preferences.getString(KEY_RECENT_UPLOAD_SLOTS, null)
        val slots = MutableList(RECENT_UPLOAD_LIMIT) { "" }
        runCatching {
            val array = raw?.let(::JSONArray) ?: JSONArray()
            for (index in 0 until minOf(array.length(), RECENT_UPLOAD_LIMIT)) {
                slots[index] = array.optString(index, "")
            }
        }
        if (fileId in slots) return@synchronized
        val activeIds = all(includeTrash = false).mapTo(HashSet()) { it.id }
        slots.indices.forEach { index ->
            if (slots[index].isNotBlank() && slots[index] !in activeIds) slots[index] = ""
        }
        val next = preferences.getInt(KEY_RECENT_UPLOAD_NEXT_SLOT, 0)
            .coerceIn(0, RECENT_UPLOAD_LIMIT - 1)
        val freeOffset = (0 until RECENT_UPLOAD_LIMIT)
            .firstOrNull { slots[(next + it) % RECENT_UPLOAD_LIMIT].isBlank() }
        val target = if (freeOffset == null) next else (next + freeOffset) % RECENT_UPLOAD_LIMIT
        slots[target] = fileId
        val nextSlot = (target + 1) % RECENT_UPLOAD_LIMIT
        val serialized = JSONArray().apply { slots.forEach(::put) }.toString()
        check(preferences.edit()
            .putString(KEY_RECENT_UPLOAD_SLOTS, serialized)
            .putInt(KEY_RECENT_UPLOAD_NEXT_SLOT, nextSlot)
            .commit()) { "Urutan File Terbaru gagal disimpan." }
    }

    /** Returns active recent uploads in their stable rotating-slot order. */
    @Synchronized
    fun recentUploadIds(): List<String> = synchronized(RECENT_UPLOAD_LOCK) {
        val raw = preferences.getString(KEY_RECENT_UPLOAD_SLOTS, null) ?: return@synchronized emptyList()
        val activeIds = all(includeTrash = false).mapTo(HashSet()) { it.id }
        runCatching {
            val array = JSONArray(raw)
            (0 until minOf(array.length(), RECENT_UPLOAD_LIMIT))
                .map { array.optString(it, "") }
                .filter { it.isNotBlank() && it in activeIds }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun markLocalFolderRevision(folderId: String, updatedAt: Long, actorId: String) {
        saveRevision("folder:$folderId", updatedAt, actorId)
    }

    @Synchronized
    fun markLocalFileRevision(messageId: Long, updatedAt: Long, actorId: String) {
        saveRevision("file:$messageId", updatedAt, actorId)
    }

    @Synchronized
    fun applyRemoteEvent(event: ChannelMetadataEvent) {
        when (event.kind) {
            "folder_upsert" -> {
                if (!isNewer("folder:${event.entityId}", event)) return
                val name = event.name?.trim()?.takeIf { it.isNotEmpty() } ?: return
                val folders = readFolders()
                val incoming = VirtualFolder(event.entityId, name, event.createdAt)
                val conflicts = folders.filter {
                    it.id != event.entityId && (
                        it.name.equals(name, ignoreCase = true) ||
                            it.name.startsWith("$name (", ignoreCase = true)
                    )
                }
                val resolved = if (conflicts.isEmpty()) listOf(incoming) else {
                    // Resolve the complete conflict set from stable IDs, not arrival order.
                    (conflicts + incoming)
                        .distinctBy { it.id }
                        .sortedBy { it.id }
                        .map { folder -> folder.copy(name = "$name (${folder.id.take(6)})") }
                }
                val replacedIds = resolved.map { it.id }.toSet()
                persistFolders((folders.filterNot { it.id in replacedIds } + resolved).sortedBy { it.id })
                saveRevision("folder:${event.entityId}", event.updatedAt, event.actorId)
            }
            "folder_delete" -> {
                if (!isNewer("folder:${event.entityId}", event)) return
                persistFolders(readFolders().filterNot { it.id == event.entityId })
                val records = readAll().map {
                    if (it.folderId == event.entityId) it.copy(folderId = null) else it
                }
                persist(records)
                saveRevision("folder:${event.entityId}", event.updatedAt, event.actorId)
            }
            "file_state" -> {
                if (preferences.getBoolean(permanentDeleteKey(event.telegramMessageId), false)) return
                if (!isNewer("file:${event.telegramMessageId}", event)) return
                val records = readAll()
                val position = records.indexOfFirst { it.telegramMessageId == event.telegramMessageId }
                if (position < 0) {
                    preferences.edit().putString(
                        pendingFileKey(event.telegramMessageId),
                        event.toJson()
                    ).apply()
                } else {
                    val record = records[position]
                    val folderId = event.folderId?.takeUnless { isFolderDeletedAfter(it, event) }
                    records[position] = record.copy(
                        fileName = event.name ?: record.fileName,
                        folderId = folderId,
                        deletedAt = event.deletedAt
                    )
                    persist(records)
                }
                saveRevision("file:${event.telegramMessageId}", event.updatedAt, event.actorId)
            }
            "file_delete" -> {
                if (!isNewer("file:${event.telegramMessageId}", event)) return
                permanentlyDeleteByMessageId(event.telegramMessageId)
                saveRevision("file:${event.telegramMessageId}", event.updatedAt, event.actorId)
            }
        }
    }

    private fun permanentlyDeleteByMessageId(messageId: Long) {
        val records = readAll()
        val retained = records.filterNot { it.telegramMessageId == messageId }
        if (retained.size != records.size) persist(retained)
        check(preferences.edit()
            .putBoolean(permanentDeleteKey(messageId), true)
            .remove(pendingFileKey(messageId))
            .commit()) { "Tombstone penghapusan permanen gagal disimpan." }
    }

    private fun isFolderDeletedAfter(folderId: String, event: ChannelMetadataEvent): Boolean {
        return readFolders().none { it.id == folderId } &&
            readRevision("folder:$folderId") != null
    }

    private fun isNewer(key: String, event: ChannelMetadataEvent): Boolean {
        val current = readRevision(key) ?: return true
        return event.updatedAt > current.first ||
            (event.updatedAt == current.first && event.actorId > current.second)
    }

    private fun readRevision(key: String): Pair<Long, String>? {
        val raw = preferences.getString("revision_$key", null) ?: return null
        return runCatching {
            val value = JSONObject(raw)
            value.getLong("updated_at") to value.getString("actor_id")
        }.getOrNull()
    }

    private fun saveRevision(key: String, updatedAt: Long, actorId: String) {
        preferences.edit().putString(
            "revision_$key",
            JSONObject().put("updated_at", updatedAt).put("actor_id", actorId).toString()
        ).apply()
    }

    private fun pendingFileKey(messageId: Long) = "pending_file_$messageId"
    private fun permanentDeleteKey(messageId: Long) = "permanent_delete_$messageId"

    @Synchronized
    fun renameFile(fileId: String, name: String) {
        val normalized = name.trim()
        require(normalized.isNotEmpty() && normalized.length <= 255) {
            "Nama file harus 1–255 karakter."
        }
        require(normalized.none { it == '/' || it == '\\' || it.code < 32 }) {
            "Nama file tidak boleh berisi pemisah folder atau karakter kontrol."
        }
        update(fileId) { it.copy(fileName = normalized) }
    }

    @Synchronized
    fun moveToFolder(fileId: String, folderId: String?) {
        if (folderId != null) check(readFolders().any { it.id == folderId }) { "Folder tujuan tidak ditemukan." }
        update(fileId) { it.copy(folderId = folderId) }
    }

    @Synchronized
    fun moveToTrash(fileId: String, deletedAt: Long = System.currentTimeMillis()) {
        // Keep the first trash timestamp; repeated actions must not extend the 30-day retention.
        update(fileId) { current -> current.copy(deletedAt = current.deletedAt ?: deletedAt) }
    }

    @Synchronized
    fun expiredTrashFiles(nowEpochMillis: Long = System.currentTimeMillis()): List<CloudFileRecord> {
        val deadline = nowEpochMillis - TRASH_RETENTION_MILLIS
        return readAll().filter { it.deletedAt != null && it.deletedAt <= deadline }
    }

    @Synchronized
    fun restore(fileId: String) {
        update(fileId) { it.copy(deletedAt = null) }
    }

    @Synchronized
    fun permanentlyDelete(fileId: String) {
        val records = readAll()
        val target = records.firstOrNull { it.id == fileId }
            ?: throw IllegalStateException("File tidak ditemukan.")
        persist(records.filterNot { it.id == fileId })
        check(preferences.edit().putBoolean(permanentDeleteKey(target.telegramMessageId), true).commit()) {
            "Tombstone penghapusan permanen gagal disimpan."
        }
    }

    /** Removes one channel message from the local index without creating a permanent-delete tombstone. */
    @Synchronized
    fun removeMessageFromChannel(messageId: Long): Boolean {
        require(messageId > 0L) { "ID pesan Telegram tidak valid." }
        val records = readAll()
        val retained = records.filterNot { it.telegramMessageId == messageId }
        if (retained.size == records.size) return false
        persist(retained)
        return true
    }

    @Synchronized
    fun removeMessagesMissingFromChannel(messageIds: Set<Long>): Int {
        val records = readAll()
        val retained = records.filter { it.telegramMessageId in messageIds }
        val removed = records.size - retained.size
        if (removed > 0) persist(retained)
        return removed
    }

    /** Closes the SQLite helper when an owning component or test scope is finished. */
    fun close() {
        database.close()
    }

    @Synchronized
    fun clearIndex() {
        database.replaceFiles(emptyList())
        database.replaceFolders(emptyList())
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

    private fun readFolders(): List<VirtualFolder> = database.readFolders()

    private fun persistFolders(folders: List<VirtualFolder>) {
        database.replaceFolders(folders)
    }

    private fun readAll(): MutableList<CloudFileRecord> = database.readFiles(includeTrash = true)

    private fun persist(records: List<CloudFileRecord>) {
        database.replaceFiles(records)
    }

    private fun parseLegacyFolders(raw: String): List<VirtualFolder> = runCatching {
        val array = JSONArray(raw)
        List(array.length()) { index ->
            val item = array.getJSONObject(index)
            VirtualFolder(item.getString("id"), item.getString("name"), item.optLong("created_at", 0L))
        }
    }.getOrElse {
        throw IllegalStateException("Indeks folder iOCLOUD rusak; data lama tidak dihapus otomatis.", it)
    }

    private fun parseLegacyRecords(raw: String): List<CloudFileRecord> = runCatching {
        val array = JSONArray(raw)
        List(array.length()) { index ->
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
        throw IllegalStateException("Indeks file iOCLOUD rusak; data lama tidak dihapus otomatis.", it)
    }

    companion object {
        const val TRASH_RETENTION_MILLIS = 30L * 24L * 60L * 60L * 1000L
        const val KEY_RECORDS = "cloud_file_records"
        const val KEY_FOLDERS = "virtual_folders"
        const val KEY_SQLITE_MIGRATED = "sqlite_migration_v1_done"
        private const val KEY_RECENT_UPLOAD_SLOTS = "home_recent_upload_slots_v1"
        private const val KEY_RECENT_UPLOAD_NEXT_SLOT = "home_recent_upload_next_slot_v1"
        private const val RECENT_UPLOAD_LIMIT = 4
        private val RECENT_UPLOAD_LOCK = Any()
    }
}