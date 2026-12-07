package com.druk.lmplayground.data

import org.json.JSONObject

/**
 * Generic per-conversation metadata: a small string-keyed store persisted as a
 * JSON object in [ChatSessionEntity.metadata]. Lets features attach data to a
 * conversation (first use: the web_search link map) without adding a column per
 * feature. Parse from the stored string, read/modify, then write [toJson] back.
 */
enum class ConversationMode { GENERAL, FUSION }

class ConversationMetadata private constructor(private val obj: JSONObject) {

    fun getString(key: String): String? =
        if (obj.has(key) && !obj.isNull(key)) obj.optString(key) else null

    fun putString(key: String, value: String?): ConversationMetadata {
        if (value == null) obj.remove(key) else obj.put(key, value)
        return this
    }

    /** Read a nested string -> string map stored under [key] (empty if absent). */
    fun getStringMap(key: String): Map<String, String> {
        val nested = obj.optJSONObject(key) ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        val keys = nested.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out[k] = nested.optString(k)
        }
        return out
    }

    /** Store a nested string -> string map under [key] (removes the key when empty). */
    fun putStringMap(key: String, map: Map<String, String>): ConversationMetadata {
        if (map.isEmpty()) {
            obj.remove(key)
        } else {
            val nested = JSONObject()
            for ((k, v) in map) nested.put(k, v)
            obj.put(key, nested)
        }
        return this
    }

    /** Conversation purpose is scoped to one chat; ordinary chats remain GENERAL by default. */
    fun getConversationMode(): ConversationMode =
        getString(KEY_CONVERSATION_MODE)?.let { value ->
            runCatching { ConversationMode.valueOf(value) }.getOrNull()
        } ?: ConversationMode.GENERAL

    fun putConversationMode(mode: ConversationMode): ConversationMetadata =
        putString(KEY_CONVERSATION_MODE, mode.name)

    /** Read the campaign snapshot without disturbing metadata owned by other features. */
    fun getFusionCampaignState(): FusionCampaignState? {
        val payload = getString(KEY_FUSION_CAMPAIGN) ?: return null
        return try { FusionCampaignCodec.decode(payload) } catch (_: Exception) { null }
    }

    /** Store the canonical campaign snapshot under its own namespaced metadata key. */
    fun putFusionCampaignState(state: FusionCampaignState?): ConversationMetadata =
        putString(KEY_FUSION_CAMPAIGN, state?.let(FusionCampaignCodec::encode))

    fun toJson(): String = obj.toString()

    companion object {
        /** Key for the web_search reference -> URL map. */
        const val KEY_WEB_LINKS = "webLinks"
        const val KEY_FUSION_CAMPAIGN = "fusionCampaignV1"
        const val KEY_CONVERSATION_MODE = "conversationModeV1"

        fun parse(json: String?): ConversationMetadata {
            if (json.isNullOrBlank()) return ConversationMetadata(JSONObject())
            return try {
                ConversationMetadata(JSONObject(json))
            } catch (_: Exception) {
                ConversationMetadata(JSONObject())
            }
        }
    }
}
