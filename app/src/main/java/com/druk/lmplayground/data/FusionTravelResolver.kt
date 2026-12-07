package com.druk.lmplayground.data

import java.util.ArrayDeque

/**
 * One-edge-at-a-time travel over the campaign's authored location graph.
 * The caller explicitly chooses the final destination; this resolver only
 * advances one validated edge and records the resulting arrival.
 */
object FusionTravelResolver {
    fun shortestRoute(state: FusionCampaignState, fromLocationId: String, destinationId: String): List<String>? {
        require(state.validate().isEmpty()) { state.validate().joinToString("; ") }
        if (state.locations.none { it.id == fromLocationId } ||
            state.locations.none { it.id == destinationId }) return null
        if (fromLocationId == destinationId) return listOf(fromLocationId)

        val queue = ArrayDeque<List<String>>()
        val visited = mutableSetOf(fromLocationId)
        queue.add(listOf(fromLocationId))
        while (queue.isNotEmpty()) {
            val path = queue.removeFirst()
            val current = state.locations.first { it.id == path.last() }
            current.connectedLocationIds.forEach { next ->
                if (visited.add(next)) {
                    val candidate = path + next
                    if (next == destinationId) return candidate
                    queue.add(candidate)
                }
            }
        }
        return null
    }

    fun movePlayerOneStep(
        current: FusionCampaignState,
        destinationId: String,
        timestamp: Long = System.currentTimeMillis(),
    ): FusionCampaignApplyResult {
        val origin = current.world.currentLocationId
            ?: return FusionCampaignApplyResult.Rejected("Player location is not set")
        return advance(current, origin, destinationId, "player", timestamp)
    }

    fun moveNpcOneStep(
        current: FusionCampaignState,
        npcId: String,
        destinationId: String,
        timestamp: Long = System.currentTimeMillis(),
    ): FusionCampaignApplyResult {
        val npc = current.npcs.firstOrNull { it.id == npcId }
            ?: return FusionCampaignApplyResult.Rejected("NPC not found")
        if (!npc.status.equals("alive", ignoreCase = true)) {
            return FusionCampaignApplyResult.Rejected("Dead NPC cannot travel")
        }
        val origin = npc.currentLocationId
            ?: return FusionCampaignApplyResult.Rejected("NPC location is not set")
        return advance(current, origin, destinationId, npcId, timestamp)
    }

    private fun advance(
        current: FusionCampaignState,
        origin: String,
        destinationId: String,
        actorId: String,
        timestamp: Long,
    ): FusionCampaignApplyResult {
        val route = runCatching { shortestRoute(current, origin, destinationId) }.getOrNull()
            ?: return FusionCampaignApplyResult.Rejected("No valid route to destination")
        if (route.size < 2) return FusionCampaignApplyResult.Rejected("Actor is already at destination")
        val nextLocationId = route[1]
        val location = current.locations.first { it.id == nextLocationId }
        val isPlayer = actorId == "player"
        val eventId = "travel:${current.campaignId}:${current.revision}:$actorId:$nextLocationId"
        val changes = mutableListOf<FusionCampaignChange>()
        if (isPlayer) {
            changes += FusionCampaignChange.MovePlayerToLocation(nextLocationId)
        } else {
            val npc = current.npcs.first { it.id == actorId }
            changes += FusionCampaignChange.UpsertNpc(
                npc.copy(
                    currentLocationId = nextLocationId,
                    memories = (npc.memories + "Travelled from $origin to $nextLocationId").takeLast(100),
                ),
            )
        }
        if (!location.discovered) changes += FusionCampaignChange.DiscoverLocation(nextLocationId)
        changes += FusionCampaignChange.RecordEvent(
            WorldEvent(
                id = eventId,
                timestamp = timestamp,
                type = if (isPlayer) "player_travelled" else "npc_travelled",
                summary = "${if (isPlayer) "Player" else current.npcs.first { it.id == actorId }.name} travelled to ${location.name}",
                actorIds = if (isPlayer) emptyList() else listOf(actorId),
                locationId = nextLocationId,
            ),
        )
        return FusionCampaignReducer.apply(current, current.revision, changes)
    }
}
