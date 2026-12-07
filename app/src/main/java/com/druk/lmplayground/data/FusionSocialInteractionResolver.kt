package com.druk.lmplayground.data

/**
 * A player-confirmed social outcome. No dialogue or relationship change is
 * inferred automatically: the caller supplies the outcome and bounded deltas.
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
        if (interaction.actorIds.size != 2 || interaction.actorIds.distinct().size != 2 || "player" !in interaction.actorIds) {
            return FusionCampaignApplyResult.Rejected("Social interaction must involve the player and exactly one NPC")
        }
        if (current.world.currentLocationId != interaction.locationId) return FusionCampaignApplyResult.Rejected("Player is no longer at the interaction location")
        if (current.locations.none { it.id == interaction.locationId }) return FusionCampaignApplyResult.Rejected("Interaction location no longer exists")
        val npcId = interaction.actorIds.single { it != "player" }
        val npc = current.npcs.firstOrNull { it.id == npcId } ?: return FusionCampaignApplyResult.Rejected("NPC no longer exists")
        if (!npc.status.equals("alive", ignoreCase = true) || npc.currentLocationId != interaction.locationId) {
            return FusionCampaignApplyResult.Rejected("NPC is no longer present and alive")
        }
        val eventId = "social:${current.campaignId}:${current.revision}:$npcId"
        if (current.events.any { it.id == eventId }) return FusionCampaignApplyResult.Rejected("Interaction was already recorded")
        val old = current.relationships.firstOrNull { it.characterId == "player" && it.targetId == npcId }
            ?: RelationshipState("player", npcId)
        val relationship = old.copy(
            trust = (old.trust + interaction.trustDelta).coerceIn(-100, 100),
            affinity = (old.affinity + interaction.affinityDelta).coerceIn(-100, 100),
            notes = listOf(old.notes, interaction.relationshipNotes).filter { it.isNotBlank() }.takeLast(5).joinToString(" | "),
        )
        val updatedNpc = npc.copy(memories = (npc.memories + "Social interaction with player: ${interaction.description}").takeLast(100))
        val event = WorldEvent(
            id = eventId, timestamp = timestamp, type = "social_interaction",
            summary = "Player and ${npc.name}: ${interaction.description}",
            actorIds = listOf("player", npcId), locationId = interaction.locationId,
        )
        return FusionCampaignReducer.apply(current, current.revision, listOf(
            FusionCampaignChange.UpsertRelationship(relationship),
            FusionCampaignChange.UpsertNpc(updatedNpc),
            FusionCampaignChange.RecordEvent(event),
        ))
    }
}
