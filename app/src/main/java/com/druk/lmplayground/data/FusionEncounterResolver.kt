package com.druk.lmplayground.data

/**
 * Deterministic encounter detection and explicit encounter recording.
 * Detection is read-only; recording requires a caller-confirmed encounter.
 */
data class FusionEncounterProposal(
    val campaignId: String,
    val baseRevision: Long,
    val locationId: String,
    val actorIds: List<String>,
    val actorNames: List<String>,
)

object FusionEncounterResolver {
    fun findAtLocation(
        state: FusionCampaignState,
        locationId: String = state.world.currentLocationId.orEmpty(),
    ): List<FusionEncounterProposal> {
        require(state.validate().isEmpty()) { state.validate().joinToString("; ") }
        if (locationId.isBlank() || state.locations.none { it.id == locationId }) return emptyList()
        val present = state.npcs.filter {
            it.status.equals("alive", ignoreCase = true) && it.currentLocationId == locationId
        }.sortedBy { it.id }
        val proposals = mutableListOf<FusionEncounterProposal>()
        if (state.world.currentLocationId == locationId) {
            present.forEach { npc ->
                proposals += FusionEncounterProposal(
                    campaignId = state.campaignId,
                    baseRevision = state.revision,
                    locationId = locationId,
                    actorIds = listOf("player", npc.id),
                    actorNames = listOf(state.player.name.ifBlank { "Player" }, npc.name),
                )
            }
        }
        for (i in 0 until present.size) {
            for (j in i + 1 until present.size) {
                proposals += FusionEncounterProposal(
                    campaignId = state.campaignId,
                    baseRevision = state.revision,
                    locationId = locationId,
                    actorIds = listOf(present[i].id, present[j].id),
                    actorNames = listOf(present[i].name, present[j].name),
                )
            }
        }
        return proposals
    }

    fun record(
        current: FusionCampaignState,
        proposal: FusionEncounterProposal,
        timestamp: Long = System.currentTimeMillis(),
    ): FusionCampaignApplyResult {
        if (proposal.campaignId != current.campaignId) {
            return FusionCampaignApplyResult.Rejected("Encounter belongs to another campaign")
        }
        if (proposal.baseRevision != current.revision) {
            return FusionCampaignApplyResult.Rejected("Campaign changed since encounter was proposed")
        }
        if (proposal.actorIds.size < 2 || proposal.actorIds.distinct().size != proposal.actorIds.size) {
            return FusionCampaignApplyResult.Rejected("Encounter needs at least two distinct actors")
        }
        if (current.world.currentLocationId != proposal.locationId) {
            return FusionCampaignApplyResult.Rejected("Player is no longer at the encounter location")
        }
        val location = current.locations.firstOrNull { it.id == proposal.locationId }
            ?: return FusionCampaignApplyResult.Rejected("Encounter location no longer exists")
        val npcIds = proposal.actorIds.filterNot { it == "player" }
        val npcs = npcIds.map { id ->
            current.npcs.firstOrNull { it.id == id }
                ?: return FusionCampaignApplyResult.Rejected("Encounter NPC no longer exists")
        }
        if (npcs.any { !it.status.equals("alive", ignoreCase = true) || it.currentLocationId != proposal.locationId }) {
            return FusionCampaignApplyResult.Rejected("Encounter participants are no longer together")
        }
        if (proposal.actorIds.none { it == "player" } && npcs.size < 2) {
            return FusionCampaignApplyResult.Rejected("NPC encounter needs at least two NPCs")
        }
        val eventId = "encounter:${current.campaignId}:${current.revision}:${proposal.actorIds.sorted().joinToString("_")}"
        if (current.events.any { it.id == eventId }) {
            return FusionCampaignApplyResult.Rejected("Encounter was already recorded")
        }
        val actorNames = proposal.actorIds.map { id ->
            if (id == "player") current.player.name.ifBlank { "Player" }
            else current.npcs.first { it.id == id }.name
        }
        val changes = mutableListOf<FusionCampaignChange>()
        npcs.forEach { npc ->
            val others = actorNames.filterNot { it == npc.name }
            changes += FusionCampaignChange.UpsertNpc(
                npc.copy(memories = (npc.memories + "Encountered ${others.joinToString(" and ")} at ${location.name}").takeLast(100)),
            )
        }
        changes += FusionCampaignChange.RecordEvent(
            WorldEvent(
                id = eventId,
                timestamp = timestamp,
                type = "encounter_recorded",
                summary = "${actorNames.joinToString(" and ")} met at ${location.name}",
                actorIds = proposal.actorIds,
                locationId = proposal.locationId,
            ),
        )
        return FusionCampaignReducer.apply(current, current.revision, changes)
    }
}
