package dev.andikune.iocloud.domain.repository

import dev.andikune.iocloud.domain.model.CloudFile
import dev.andikune.iocloud.domain.model.CloudFolder

/**
 * Cloud contract. Implementations must report success only after Telegram confirms
 * the corresponding operation and the cloud manifest is safely updated.
 */
interface CloudStorageRepository {
    suspend fun listFiles(folderId: String? = null): List<CloudFile>
    suspend fun listFolders(parentId: String? = null): List<CloudFolder>
    suspend fun uploadFile(localUri: String, folderId: String?): Result<CloudFile>
    suspend fun downloadFile(fileId: String, destinationUri: String): Result<Unit>
    suspend fun moveFile(fileId: String, destinationFolderId: String?): Result<Unit>
    suspend fun moveToTrash(fileId: String): Result<Unit>
    suspend fun restoreFromTrash(fileId: String): Result<Unit>
    suspend fun permanentlyDelete(fileId: String): Result<Unit>
}
