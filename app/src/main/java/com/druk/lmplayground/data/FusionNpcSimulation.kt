package com.druk.lmplayground.data

/**
 * Deterministic, explicitly advanced NPC needs simulation.
 *
 * This is not a background process: the caller chooses when world time advances
 * and supplies the per-tick change for each need. Need values are normalized to
 * 0..100. A positive delta increases a need; a negative delta decreases it.
 * Unconfigured needs and non-living NPCs are left unchanged.
 */
object FusionNpcSimulation {
    fun advanceNeeds(
        state: FusionCampaignState,
        elapsedTicks: Int,
        deltaPerNeedPerTick: Map<String, Int>,
    ): FusionCampaignState {
        val errors = state.validate()
        require(errors.isEmpty()) { errors.joinToString("; ") }
        require(elapsedTicks in 1..MAX_ELAPSED_TICKS) { "Elapsed ticks must be between 1 and $MAX_ELAPSED_TICKS" }
        require(deltaPerNeedPerTick.keys.all { it.isNotBlank() }) { "Need names cannot be blank" }

        val updatedNpcs = state.npcs.map { npc ->
            if (!npc.status.equals("alive", ignoreCase = true)) return@map npc
            val updatedNeeds = npc.needs.mapValues { (need, current) ->
                val delta = deltaPerNeedPerTick[need] ?: 0
                (current.toLong() + delta.toLong() * elapsedTicks).coerceIn(0L, 100L).toInt()
            }
            if (updatedNeeds == npc.needs) npc else npc.copy(needs = updatedNeeds)
        }
        if (updatedNpcs == state.npcs) return state
        return state.copy(
            npcs = updatedNpcs,
            revision = state.revision + 1,
            updatedAt = System.currentTimeMillis(),
        )
    }

    private const val MAX_ELAPSED_TICKS = 10_000
}
