package com.druk.lmplayground.data

/**
 * Typed, deterministic state transitions. Model output should be translated
 * into one of these proposals by a caller; never deserialize arbitrary model
 * prose directly into the canonical save.
 */
sealed interface FusionCampaignChange {
    data class SetWorldTime(val value: String) : FusionCampaignChange
    data class MovePlayerToLocation(val locationId: String) : FusionCampaignChange
    data class MoveNpcToLocation(val npcId: String, val locationId: String) : FusionCampaignChange
    data class DiscoverLocation(val locationId: String) : FusionCampaignChange
    data class UpsertNpc(val npc: NpcState) : FusionCampaignChange
    data class UpsertQuest(val quest: QuestState) : FusionCampaignChange
    data class UpsertRelationship(val relationship: RelationshipState) : FusionCampaignChange
    data class CompleteQuestObjective(val questId: String, val objective: String) : FusionCampaignChange
    data class SetPlayerResources(val resources: Map<String, Int>) : FusionCampaignChange
    data class AddInventory(val item: InventoryEntry) : FusionCampaignChange
    data class RemoveInventory(val itemId: String, val quantity: Int) : FusionCampaignChange
    data class RecordEvent(val event: WorldEvent) : FusionCampaignChange
}

sealed interface FusionCampaignApplyResult {
    data class Applied(val state: FusionCampaignState) : FusionCampaignApplyResult
    data class Rejected(val reason: String) : FusionCampaignApplyResult
}

/**
 * Applies a proposal only if it was created against the current revision.
 * Every accepted change creates a new revision and a bounded event history.
 */
object FusionCampaignReducer {
    fun apply(
        current: FusionCampaignState,
        expectedRevision: Long,
        changes: List<FusionCampaignChange>,
    ): FusionCampaignApplyResult {
        val existingErrors = current.validate()
        if (existingErrors.isNotEmpty()) {
            return FusionCampaignApplyResult.Rejected(existingErrors.joinToString("; "))
        }
        if (expectedRevision != current.revision) {
            return FusionCampaignApplyResult.Rejected("Campaign changed since this proposal was created")
        }
        if (changes.isEmpty()) return FusionCampaignApplyResult.Rejected("Proposal contains no changes")
        if (changes.size > MAX_CHANGES) return FusionCampaignApplyResult.Rejected("Proposal contains too many changes")

        var next = current
        try {
            changes.forEach { change ->
                next = when (change) {
                    is FusionCampaignChange.SetWorldTime -> {
                        require(change.value.isNotBlank()) { "World time cannot be blank" }
                        next.copy(world = next.world.copy(currentTime = change.value))
                    }
                    is FusionCampaignChange.MovePlayerToLocation -> {
                        require(next.locations.any { it.id == change.locationId }) { "Destination location not found" }
                        next.copy(world = next.world.copy(currentLocationId = change.locationId))
                    }
                    is FusionCampaignChange.MoveNpcToLocation -> {
                        val npc = next.npcs.firstOrNull { it.id == change.npcId }
                            ?: throw IllegalArgumentException("NPC not found: ${change.npcId}")
                        require(npc.status.equals("alive", ignoreCase = true)) { "Dead NPC cannot move" }
                        require(next.locations.any { it.id == change.locationId }) { "Destination location not found" }
                        next.copy(npcs = next.npcs.map { if (it.id == npc.id) it.copy(currentLocationId = change.locationId) else it })
                    }
                    is FusionCampaignChange.DiscoverLocation -> {
                        require(next.locations.any { it.id == change.locationId }) { "Location not found" }
                        next.copy(locations = next.locations.map { if (it.id == change.locationId) it.copy(discovered = true) else it })
                    }
                    is FusionCampaignChange.UpsertNpc -> {
                        require(change.npc.id.isNotBlank() && change.npc.name.isNotBlank()) { "NPC needs an ID and name" }
                        next.copy(npcs = next.npcs.filterNot { it.id == change.npc.id } + change.npc)
                    }
                    is FusionCampaignChange.UpsertRelationship -> {
                        val relationship = change.relationship
                        require(relationship.characterId.isNotBlank() && relationship.targetId.isNotBlank()) { "Relationship needs two character IDs" }
                        require(relationship.characterId != relationship.targetId) { "A character cannot have a relationship with itself" }
                        require(relationship.trust in -100..100 && relationship.affinity in -100..100) { "Relationship values must be between -100 and 100" }
                        next.copy(relationships = next.relationships.filterNot { it.characterId == relationship.characterId && it.targetId == relationship.targetId } + relationship)
                    }
                    is FusionCampaignChange.UpsertQuest -> {
                        require(change.quest.id.isNotBlank() && change.quest.title.isNotBlank()) { "Quest needs an ID and title" }
                        next.copy(quests = next.quests.filterNot { it.id == change.quest.id } + change.quest)
                    }
                    is FusionCampaignChange.CompleteQuestObjective -> {
                        val quest = next.quests.firstOrNull { it.id == change.questId }
                            ?: throw IllegalArgumentException("Quest not found: ${change.questId}")
                        require(quest.status.equals("active", ignoreCase = true)) { "Quest is not active" }
                        val index = quest.objectives.indexOf(change.objective)
                        require(index >= 0) { "Quest objective not found" }
                        require(!change.objective.startsWith("[x] ", ignoreCase = true)) { "Quest objective is already complete" }
                        val objectives = quest.objectives.toMutableList().apply { this[index] = "[x] ${change.objective}" }
                        val completed = objectives.isNotEmpty() && objectives.all { it.startsWith("[x] ", ignoreCase = true) }
                        val updatedQuest = quest.copy(objectives = objectives, status = if (completed) "completed" else quest.status)
                        next.copy(quests = next.quests.map { if (it.id == quest.id) updatedQuest else it })
                    }
                    is FusionCampaignChange.SetPlayerResources -> {
                        require(change.resources.values.all { it >= 0 }) { "Player resources cannot be negative" }
                        next.copy(player = next.player.copy(resources = change.resources))
                    }
                    is FusionCampaignChange.AddInventory -> {
                        require(change.item.itemId.isNotBlank() && change.item.name.isNotBlank()) { "Item needs an ID and name" }
                        require(change.item.quantity > 0) { "Added item quantity must be positive" }
                        val existing = next.inventory.firstOrNull { it.itemId == change.item.itemId }
                        val updated = if (existing == null) next.inventory + change.item
                        else next.inventory.map {
                            if (it.itemId == change.item.itemId) it.copy(quantity = it.quantity + change.item.quantity) else it
                        }
                        next.copy(inventory = updated)
                    }
                    is FusionCampaignChange.RemoveInventory -> {
                        require(change.quantity > 0) { "Removal quantity must be positive" }
                        val existing = next.inventory.firstOrNull { it.itemId == change.itemId }
                            ?: throw IllegalArgumentException("Item not found: ${change.itemId}")
                        require(existing.quantity >= change.quantity) { "Not enough inventory: ${existing.name}" }
                        val remaining = existing.quantity - change.quantity
                        next.copy(inventory = if (remaining == 0) next.inventory.filterNot { it.itemId == change.itemId }
                            else next.inventory.map { if (it.itemId == change.itemId) it.copy(quantity = remaining) else it })
                    }
                    is FusionCampaignChange.RecordEvent -> {
                        require(change.event.id.isNotBlank()) { "Event needs an ID" }
                        require(next.events.none { it.id == change.event.id }) { "Duplicate event ID: ${change.event.id}" }
                        next.copy(events = (next.events + change.event).takeLast(FusionCampaignState.MAX_EVENTS))
                    }
                }
                val errors = next.validate()
                require(errors.isEmpty()) { errors.joinToString("; ") }
            }
        } catch (e: IllegalArgumentException) {
            return FusionCampaignApplyResult.Rejected(e.message ?: "Invalid campaign change")
        }

        return FusionCampaignApplyResult.Applied(
            next.copy(revision = current.revision + 1, updatedAt = System.currentTimeMillis())
        )
    }

    private const val MAX_CHANGES = 50
}
