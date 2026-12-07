package com.druk.lmplayground.data

/**
 * Advances campaign time and configured NPC needs in one atomic, auditable step.
 * It does not execute NPC intentions or run while the app is closed.
 */
object FusionWorldTickResolver {
    const val MAX_ELAPSED_TICKS = 10_000

    fun advance(
        current: FusionCampaignState,
        elapsedTicks: Int,
        newWorldTime: String,
        deltaPerNeedPerTick: Map<String, Int>,
        timestamp: Long = System.currentTimeMillis(),
    ): FusionCampaignApplyResult {
        val errors = current.validate()
        if (errors.isNotEmpty()) return FusionCampaignApplyResult.Rejected(errors.joinToString("; "))
        if (elapsedTicks !in 1..MAX_ELAPSED_TICKS) {
            return FusionCampaignApplyResult.Rejected("Elapsed ticks must be between 1 and $MAX_ELAPSED_TICKS")
        }
        if (newWorldTime.isBlank()) return FusionCampaignApplyResult.Rejected("New world time is required")
        if (deltaPerNeedPerTick.keys.any { it.isBlank() }) return FusionCampaignApplyResult.Rejected("Need names cannot be blank")

        val eventId = "world_tick:${current.campaignId}:${current.revision}"
        if (current.events.any { it.id == eventId }) return FusionCampaignApplyResult.Rejected("World tick was already recorded")
        val updatedNpcs = current.npcs.map { npc ->
            if (!npc.status.equals("alive", ignoreCase = true)) npc
            else npc.copy(needs = npc.needs.mapValues { (need, value) ->
                val delta = deltaPerNeedPerTick[need] ?: 0
                (value.toLong() + delta.toLong() * elapsedTicks).coerceIn(0L, 100L).toInt()
            })
        }
        val event = WorldEvent(
            id = eventId,
            timestamp = timestamp,
            type = "world_time_advanced",
            summary = "World time advanced by $elapsedTicks tick(s): ${current.world.currentTime} -> $newWorldTime",
            actorIds = emptyList(),
            locationId = current.world.currentLocationId,
        )
        val next = current.copy(
            world = current.world.copy(currentTime = newWorldTime),
            npcs = updatedNpcs,
            events = (current.events + event).takeLast(FusionCampaignState.MAX_EVENTS),
            revision = current.revision + 1,
            updatedAt = timestamp,
        )
        val nextErrors = next.validate()
        return if (nextErrors.isEmpty()) FusionCampaignApplyResult.Applied(next)
        else FusionCampaignApplyResult.Rejected(nextErrors.joinToString("; "))
    }
}
