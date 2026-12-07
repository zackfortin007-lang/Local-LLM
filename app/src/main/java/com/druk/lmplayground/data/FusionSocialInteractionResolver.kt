package com.druk.lmplayground.data

/**
 * A confirmed social outcome between two co-located actors. Relationships are
 * directional records; NPC-to-NPC interactions update both perspectives.
 */
data class FusionSocialInteraction(
    val campaignId: String,
    val baseRevision: Long,
    val locationId: String,
    val actorIds: List<String>,
    val description: String,
    val trustDelta: Int = 0,
    val affinityDelta: Int = 0,
    val relationshipNotes: String = "",
)

object FusionSocialInteractionResolver {
    fun apply(
        current: FusionCampaignState,
        interaction: FusionSocialInteraction,
        timestamp: Long = System.currentTimeMillis(),
    ): FusionCampaignApplyResult {
        if (interaction.campaignId != current.campaignId) return FusionCampaignApplyResult.Rejected("Interaction belongs to another campaign")
        if (interaction.baseRevision != current.revision) return FusionCampaignApplyResult.Rejected("Campaign changed since interaction was proposed")
        if (interaction.description.isBlank()) return FusionCampaignApplyResult.Rejected("Interaction description is required")
        if (interaction.trustDelta !in -25..25 || interaction.affinityDelta !in -25..25) {
            return FusionCampaignApplyResult.Rejected("A single interaction may change relationship values by at most 25 points")
        }
        if (interaction.actorIds.size != 2 || interaction.actorIds.distinct().size != 2 || interaction.actorIds.any { it.isBlank() }) {
            return FusionCampaignApplyResult.Rejected("Social interaction needs exactly two distinct actors")
        }
        if (current.locations.none { it.id == interaction.locationId }) return FusionCampaignApplyResult.Rejected("Interaction location no longer exists")
        val includesPlayer = "player" in interaction.actorIds
        if (includesPlayer && current.world.currentLocationId != interaction.locationId) {
            return FusionCampaignApplyResult.Rejected("Player is no longer at the interaction location")
        }
        val npcIds = interaction.actorIds.filterNot { it == "player" }
        val npcs = npcIds.map { id ->
            current.npcs.firstOrNull { it.id == id }
                ?: return FusionCampaignApplyResult.Rejected("NPC no longer exists: $id")
        }
        if (npcs.any { !it.status.equals("alive", ignoreCase = true) || it.currentLocationId != interaction.locationId }) {
            return FusionCampaignApplyResult.Rejected("All NPC participants must be alive and present at the interaction location")
        }
        if (!includesPlayer && npcs.size != 2) return FusionCampaignApplyResult.Rejected("NPC interaction needs two NPC participants")

        val orderedActors = interaction.actorIds.sorted()
        val eventId = "social:${current.campaignId}:${current.revision}:${orderedActors.joinToString("_")}"
        if (current.events.any { it.id == eventId }) return FusionCampaignApplyResult.Rejected("Interaction was already recorded")

        val relationshipPairs = if (includesPlayer) {
            listOf("player" to npcIds.single())
        } else {
            listOf(npcIds[0] to npcIds[1], npcIds[1] to npcIds[0])
        }
        val changes = mutableListOf<FusionCampaignChange>()
        relationshipPairs.forEach { (characterId, targetId) ->
            val old = current.relationships.firstOrNull { it.characterId == characterId && it.targetId == targetId }
                ?: RelationshipState(characterId, targetId)
            val notes = listOf(old.notes, interaction.relationshipNotes).filter { it.isNotBlank() }.takeLast(5).joinToString(" | ")
            changes += FusionCampaignChange.UpsertRelationship(old.copy(
                trust = (old.trust + interaction.trustDelta).coerceIn(-100, 100),
                affinity = (old.affinity + interaction.affinityDelta).coerceIn(-100, 100),
                notes = notes,
            ))
        }
        val names = interaction.actorIds.map { id ->
            if (id == "player") current.player.name.ifBlank { "Player" } else npcs.first { it.id == id }.name
        }
        npcs.forEach { npc ->
            val otherNames = names.filterIndexed { index, _ -> interaction.actorIds[index] != npc.id }
            changes += FusionCampaignChange.UpsertNpc(npc.copy(
                memories = (npc.memories + "Social interaction with ${otherNames.joinToString(" and ")}: ${interaction.description}").takeLast(100),
            ))
        }
        changes += FusionCampaignChange.RecordEvent(WorldEvent(
            id = eventId,
            timestamp = timestamp,
            type = if (includesPlayer) "social_interaction" else "npc_social_interaction",
            summary = "${names.joinToString(" and ")}: ${interaction.description}",
            actorIds = interaction.actorIds,
            locationId = interaction.locationId,
        ))
        return FusionCampaignReducer.apply(current, current.revision, changes)
    }
}
