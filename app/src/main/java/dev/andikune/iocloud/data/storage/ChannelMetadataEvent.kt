package dev.andikune.iocloud.data.storage

import org.json.JSONObject

/**
 * Small append-only metadata event stored as a text message in the verified iOCLOUD channel.
 * File bytes are never included. Telegram message history is the event journal.
 */
data class ChannelMetadataEvent(
    val kind: String,
    val entityId: String,
    val name: String? = null,
    val createdAt: Long = 0L,
    val telegramMessageId: Long = 0L,
    val folderId: String? = null,
    val deletedAt: Long? = null,
    val updatedAt: Long,
    val actorId: String
) {
    init {
        require(kind in setOf("folder_upsert", "folder_delete", "file_state", "file_delete"))
        require(entityId.isNotBlank())
        if (kind == "folder_upsert") require(!name.isNullOrBlank())
        if (kind == "file_state" && name != null) require(name.isNotBlank() && name.length <= 255)
        if (kind == "file_state" || kind == "file_delete") {
            require(telegramMessageId > 0L && entityId == telegramMessageId.toString())
        }
        require(updatedAt > 0L)
        require(actorId.isNotBlank())
    }

    fun toJson(): String = JSONObject().apply {
        put("version", VERSION)
        put("kind", kind)
        put("entity_id", entityId)
        put("name", name)
        put("created_at", createdAt)
        put("telegram_message_id", telegramMessageId)
        put("folder_id", folderId)
        put("deleted_at", deletedAt)
        put("updated_at", updatedAt)
        put("actor_id", actorId)
    }.toString()

    companion object {
        const val PREFIX = "iOCLOUD_META_V1:"
        private const val VERSION = 1

        fun parse(text: String): ChannelMetadataEvent? {
            if (!text.startsWith(PREFIX)) return null
            return runCatching {
                val json = JSONObject(text.removePrefix(PREFIX))
                require(json.optInt("version") == VERSION)
                ChannelMetadataEvent(
                    kind = json.getString("kind"),
                    entityId = json.getString("entity_id"),
                    name = json.optString("name").takeIf { it.isNotBlank() },
                    createdAt = json.optLong("created_at", 0L),
                    telegramMessageId = json.optLong("telegram_message_id", 0L),
                    folderId = json.optString("folder_id").takeIf { it.isNotBlank() },
                    deletedAt = if (json.isNull("deleted_at")) null else json.optLong("deleted_at"),
                    updatedAt = json.getLong("updated_at"),
                    actorId = json.getString("actor_id")
                )
            }.getOrNull()
        }
    }
}