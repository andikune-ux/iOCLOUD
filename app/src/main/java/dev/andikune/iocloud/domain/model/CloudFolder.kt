package dev.andikune.iocloud.domain.model

/** Folder virtual stored in the iOCLOUD cloud manifest, not a Telegram folder. */
data class CloudFolder(
    val id: String,
    val name: String,
    val parentId: String?,
    val createdAtEpochSeconds: Long,
    val updatedAtEpochSeconds: Long
)
