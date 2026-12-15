package dev.andikune.iocloud.domain.model

/**
 * Logical file record. Telegram message/file identifiers are assigned only after
 * TDLib confirms the upload; local placeholders must never masquerade as cloud files.
 */
data class CloudFile(
    val id: String,
    val telegramChatId: Long,
    val telegramMessageId: Long,
    val telegramFileId: Int?,
    val name: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val folderId: String?,
    val uploadedAtEpochSeconds: Long,
    val isTrashed: Boolean = false,
    val trashedAtEpochSeconds: Long? = null,
    val remoteUniqueId: String? = null
)
