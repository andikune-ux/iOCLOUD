package dev.andikune.iocloud.domain.model

/** Soft-delete record. The Telegram message remains until permanent deletion succeeds. */
data class TrashEntry(
    val fileId: String,
    val trashedAtEpochSeconds: Long,
    val originalFolderId: String?
)
