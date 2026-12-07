package com.druk.lmplayground.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Versioned, campaign-scoped RPG state. The model's prose is never the source
 * of truth: durable facts live here and can be inspected, exported and restored.
 *
 * Keep this payload compact. Detailed prose belongs in the event log or chat;
 * this object contains the current canonical state needed to continue play.
 */
data class FusionCampaignState(
    val campaignId: String = UUID.randomUUID().toString(),
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val revision: Long = 0,
    val updatedAt: Long = System.currentTimeMillis(),
    val world: WorldState = WorldState(),
    val player: PlayerState = PlayerState(),
    val npcs: List<NpcState> = emptyList(),
    val factions: List<FactionState> = emptyList(),
    val locations: List<LocationState> = emptyList(),
    val quests: List<QuestState> = emptyList(),
    val inventory: List<InventoryEntry> = emptyList(),
    val relationships: List<RelationshipState> = emptyList(),
    val events: List<WorldEvent> = emptyList(),
) {
    fun validate(): List<String> = buildList {
        if (campaignId.isBlank()) add("Campaign ID is required")
        if (schemaVersion !in 1..CURRENT_SCHEMA_VERSION) add("Unsupported campaign schema version")
        if (revision < 0) add("Revision cannot be negative")
        if (npcs.any { it.id.isBlank() || it.name.isBlank() }) add("Every NPC needs an ID and name")
        if (quests.any { it.id.isBlank() || it.title.isBlank() }) add("Every quest needs an ID and title")
        if (locations.any { it.id.isBlank() || it.name.isBlank() }) add("Every location needs an ID and name")
        if (factions.any { it.id.isBlank() || it.name.isBlank() }) add("Every faction needs an ID and name")
        if (npcs.map { it.id }.distinct().size != npcs.size) add("NPC IDs must be unique")
        if (quests.map { it.id }.distinct().size != quests.size) add("Quest IDs must be unique")
        if (locations.map { it.id }.distinct().size != locations.size) add("Location IDs must be unique")
        val locationIds = locations.map { it.id }.toSet()
        if (npcs.any { npc -> npc.dailyRoutine.any { it.startMinute !in 0..1439 || it.durationMinutes !in 1..1440 || it.activity.isBlank() || (it.locationId != null && it.locationId !in locationIds) } }) add("NPC routines need valid times, activities, and existing locations")
        if (locations.any { it.connectedLocationIds.any { target -> target !in locationIds || target == it.id } }) add("Location connections must reference other existing locations")
        if (locations.any { it.connectedLocationIds.distinct().size != it.connectedLocationIds.size }) add("Location connections must be unique")
        if (factions.map { it.id }.distinct().size != factions.size) add("Faction IDs must be unique")
        if (inventory.any { it.itemId.isBlank() || it.name.isBlank() }) add("Every inventory item needs an ID and name")
        if (inventory.any { it.quantity < 0 }) add("Inventory quantity cannot be negative")
        if (inventory.map { it.itemId }.distinct().size != inventory.size) add("Inventory item IDs must be unique")
        if (relationships.any { it.characterId.isBlank() || it.targetId.isBlank() }) add("Relationships need character and target IDs")
        if (relationships.any { it.characterId == it.targetId || it.trust !in -100..100 || it.affinity !in -100..100 }) add("Relationships must have distinct characters and values between -100 and 100")
        if (relationships.map { it.characterId to it.targetId }.distinct().size != relationships.size) add("Relationship pairs must be unique")
        if (events.map { it.id }.distinct().size != events.size) add("World event IDs must be unique")
        if (npcs.size > MAX_COLLECTION_SIZE || quests.size > MAX_COLLECTION_SIZE ||
            locations.size > MAX_COLLECTION_SIZE || factions.size > MAX_COLLECTION_SIZE ||
            inventory.size > MAX_COLLECTION_SIZE || relationships.size > MAX_COLLECTION_SIZE
        ) add("Campaign collection is too large")
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val MAX_EVENTS = 500
        const val MAX_COLLECTION_SIZE = 2_000

        fun decode(json: String): FusionCampaignState {
            val root = JSONObject(json)
            val version = root.optInt("schemaVersion", 1)
            require(version in 1..CURRENT_SCHEMA_VERSION) { "Unsupported campaign schema version: $version" }
            val state = FusionCampaignState(
                campaignId = root.optString("campaignId").takeIf { it.isNotBlank() }
                    ?: throw IllegalArgumentException("Missing campaign ID"),
                schemaVersion = version,
                revision = root.optLong("revision", 0),
                updatedAt = root.optLong("updatedAt", 0),
                world = root.optJSONObject("world")?.let(WorldState::fromJson) ?: WorldState(),
                player = root.optJSONObject("player")?.let(PlayerState::fromJson) ?: PlayerState(),
                npcs = root.array("npcs", NpcState::fromJson),
                factions = root.array("factions", FactionState::fromJson),
                locations = root.array("locations", LocationState::fromJson),
                quests = root.array("quests", QuestState::fromJson),
                inventory = root.array("inventory", InventoryEntry::fromJson),
                relationships = root.array("relationships", RelationshipState::fromJson),
                events = root.array("events", WorldEvent::fromJson).takeLast(MAX_EVENTS),
            )
            require(state.validate().isEmpty()) { state.validate().joinToString("; ") }
            return state
        }
    }
}

data class WorldState(
    val name: String = "",
    val setting: String = "",
    val currentTime: String = "",
    val currentLocationId: String? = null,
    val rulesSummary: String = "",
) {
    internal fun toJson() = JSONObject().put("name", name).put("setting", setting)
        .put("currentTime", currentTime).put("currentLocationId", currentLocationId)
        .put("rulesSummary", rulesSummary)
    companion object {
        internal fun fromJson(j: JSONObject) = WorldState(j.optString("name"), j.optString("setting"),
            j.optString("currentTime"), j.optString("currentLocationId").takeIf { it.isNotBlank() },
            j.optString("rulesSummary"))
    }
}

data class PlayerState(
    val name: String = "",
    val identity: String = "",
    val background: String = "",
    val attributes: Map<String, Int> = emptyMap(),
    val resources: Map<String, Int> = emptyMap(),
    val status: List<String> = emptyList(),
) {
    internal fun toJson() = JSONObject().put("name", name).put("identity", identity)
        .put("background", background).put("attributes", intMap(attributes))
        .put("resources", intMap(resources)).put("status", JSONArray(status))
    companion object {
        internal fun fromJson(j: JSONObject) = PlayerState(j.optString("name"), j.optString("identity"),
            j.optString("background"), j.intMap("attributes"), j.intMap("resources"), j.stringList("status"))
    }
}

data class NpcRoutineEntry(
    val startMinute: Int,
    val durationMinutes: Int,
    val activity: String,
    val locationId: String? = null,
) {
    internal fun toJson() = JSONObject().put("startMinute", startMinute)
        .put("durationMinutes", durationMinutes).put("activity", activity).put("locationId", locationId)
    companion object {
        internal fun fromJson(j: JSONObject) = NpcRoutineEntry(
            j.optInt("startMinute"), j.optInt("durationMinutes"), j.optString("activity"),
            j.optString("locationId").takeIf { it.isNotBlank() },
        )
    }
}

data class NpcState(
    val id: String, val name: String, val identity: String = "", val appearance: String = "",
    val personality: String = "", val background: String = "", val skills: Map<String, Int> = emptyMap(),
    val needs: Map<String, Int> = emptyMap(), val goals: List<String> = emptyList(),
    /** Facts this NPC has personally learned; never treat GM-only facts as NPC knowledge. */
    val knownFacts: List<String> = emptyList(),
    val memories: List<String> = emptyList(), val relationshipToPlayer: String = "",
    val currentLocationId: String? = null, val status: String = "alive",
    val dailyRoutine: List<NpcRoutineEntry> = emptyList(),
) {
    internal fun toJson() = JSONObject().put("id", id).put("name", name).put("identity", identity)
        .put("appearance", appearance).put("personality", personality).put("background", background)
        .put("skills", intMap(skills)).put("needs", intMap(needs)).put("goals", JSONArray(goals))
        .put("knownFacts", JSONArray(knownFacts)).put("memories", JSONArray(memories)).put("relationshipToPlayer", relationshipToPlayer)
        .put("currentLocationId", currentLocationId).put("status", status)
        .put("dailyRoutine", JSONArray().apply { dailyRoutine.forEach { put(it.toJson()) } })
    companion object {
        internal fun fromJson(j: JSONObject) = NpcState(j.required("id"), j.required("name"),
            j.optString("identity"), j.optString("appearance"), j.optString("personality"),
            j.optString("background"), j.intMap("skills"), j.intMap("needs"), j.stringList("goals"),
            j.stringList("knownFacts"), j.stringList("memories"), j.optString("relationshipToPlayer"),
            j.optString("currentLocationId").takeIf { it.isNotBlank() }, j.optString("status", "alive"),
            j.array("dailyRoutine", NpcRoutineEntry::fromJson))
    }
}

data class FactionState(val id: String, val name: String, val purpose: String = "",
    val influence: Int = 0, val stance: String = "", val resources: Map<String, Int> = emptyMap()) {
    internal fun toJson() = JSONObject().put("id", id).put("name", name).put("purpose", purpose)
        .put("influence", influence).put("stance", stance).put("resources", intMap(resources))
    companion object {
        internal fun fromJson(j: JSONObject) = FactionState(j.required("id"), j.required("name"),
            j.optString("purpose"), j.optInt("influence"), j.optString("stance"), j.intMap("resources"))
    }
}

data class LocationState(val id: String, val name: String, val description: String = "",
    val discovered: Boolean = false, val tags: List<String> = emptyList(),
    val connectedLocationIds: List<String> = emptyList()) {
    internal fun toJson() = JSONObject().put("id", id).put("name", name).put("description", description)
        .put("discovered", discovered).put("tags", JSONArray(tags))
        .put("connectedLocationIds", JSONArray(connectedLocationIds))
    companion object {
        internal fun fromJson(j: JSONObject) = LocationState(j.required("id"), j.required("name"),
            j.optString("description"), j.optBoolean("discovered"), j.stringList("tags"),
            j.stringList("connectedLocationIds"))
    }
}

data class QuestState(val id: String, val title: String, val description: String = "",
    val status: String = "active", val objectives: List<String> = emptyList(),
    val relatedNpcIds: List<String> = emptyList()) {
    internal fun toJson() = JSONObject().put("id", id).put("title", title).put("description", description)
        .put("status", status).put("objectives", JSONArray(objectives)).put("relatedNpcIds", JSONArray(relatedNpcIds))
    companion object {
        internal fun fromJson(j: JSONObject) = QuestState(j.required("id"), j.required("title"),
            j.optString("description"), j.optString("status", "active"), j.stringList("objectives"),
            j.stringList("relatedNpcIds"))
    }
}

data class InventoryEntry(val itemId: String, val name: String, val quantity: Int = 1,
    val details: String = "", val equipped: Boolean = false) {
    internal fun toJson() = JSONObject().put("itemId", itemId).put("name", name).put("quantity", quantity)
        .put("details", details).put("equipped", equipped)
    companion object {
        internal fun fromJson(j: JSONObject) = InventoryEntry(j.required("itemId"), j.required("name"),
            j.optInt("quantity", 1), j.optString("details"), j.optBoolean("equipped"))
    }
}

data class RelationshipState(val characterId: String, val targetId: String,
    val trust: Int = 0, val affinity: Int = 0, val notes: String = "") {
    internal fun toJson() = JSONObject().put("characterId", characterId).put("targetId", targetId)
        .put("trust", trust).put("affinity", affinity).put("notes", notes)
    companion object {
        internal fun fromJson(j: JSONObject) = RelationshipState(j.required("characterId"),
            j.required("targetId"), j.optInt("trust"), j.optInt("affinity"), j.optString("notes"))
    }
}

data class WorldEvent(val id: String, val timestamp: Long, val type: String,
    val summary: String, val actorIds: List<String> = emptyList(), val locationId: String? = null) {
    internal fun toJson() = JSONObject().put("id", id).put("timestamp", timestamp).put("type", type)
        .put("summary", summary).put("actorIds", JSONArray(actorIds)).put("locationId", locationId)
    companion object {
        internal fun fromJson(j: JSONObject) = WorldEvent(j.required("id"), j.optLong("timestamp"),
            j.optString("type"), j.optString("summary"), j.stringList("actorIds"),
            j.optString("locationId").takeIf { it.isNotBlank() })
    }
}

/** Deterministic JSON format for backups, metadata persistence and future migrations. */
object FusionCampaignCodec {
    fun encode(state: FusionCampaignState): String {
        val errors = state.validate()
        require(errors.isEmpty()) { errors.joinToString("; ") }
        return JSONObject().put("schemaVersion", FusionCampaignState.CURRENT_SCHEMA_VERSION)
            .put("campaignId", state.campaignId).put("revision", state.revision + 1)
            .put("updatedAt", System.currentTimeMillis()).put("world", state.world.toJson())
            .put("player", state.player.toJson()).put("npcs", JSONArray().apply { state.npcs.forEach { put(it.toJson()) } })
            .put("factions", JSONArray().apply { state.factions.forEach { put(it.toJson()) } })
            .put("locations", JSONArray().apply { state.locations.forEach { put(it.toJson()) } })
            .put("quests", JSONArray().apply { state.quests.forEach { put(it.toJson()) } })
            .put("inventory", JSONArray().apply { state.inventory.forEach { put(it.toJson()) } })
            .put("relationships", JSONArray().apply { state.relationships.forEach { put(it.toJson()) } })
            .put("events", JSONArray().apply { state.events.takeLast(FusionCampaignState.MAX_EVENTS).forEach { put(it.toJson()) } })
            .toString()
    }

    fun decode(json: String): FusionCampaignState = FusionCampaignState.decode(json)
}

private fun JSONObject.required(key: String): String =
    optString(key).takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("Missing $key")

private inline fun <reified T> JSONObject.array(key: String, crossinline decode: (JSONObject) -> T): List<T> {
    val a = optJSONArray(key) ?: return emptyList()
    require(a.length() <= FusionCampaignState.MAX_COLLECTION_SIZE) { "$key is too large" }
    return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { obj -> decode(obj) } }
}

private fun JSONObject.intMap(key: String): Map<String, Int> {
    val obj = optJSONObject(key) ?: return emptyMap()
    val out = linkedMapOf<String, Int>()
    val keys = obj.keys()
    while (keys.hasNext()) { val k = keys.next(); out[k] = obj.optInt(k) }
    return out
}
private fun JSONObject.stringList(key: String): List<String> {
    val a = optJSONArray(key) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }
}
private fun intMap(values: Map<String, Int>) = JSONObject().apply { values.forEach { (k, v) -> put(k, v) } }
