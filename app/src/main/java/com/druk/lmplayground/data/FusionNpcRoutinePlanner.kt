package com.druk.lmplayground.data

/**
 * Selects each living NPC's authored activity for the current world clock.
 * Planning is read-only; an activity is never silently executed.
 */
data class FusionNpcRoutineProposal(
    val proposalId: String,
    val campaignId: String,
    val baseRevision: Long,
    val npcId: String,
    val activity: String,
    val scheduledLocationId: String?,
    val currentLocationId: String?,
    val startMinute: Int,
)

object FusionNpcRoutinePlanner {
    fun activeAt(state: FusionCampaignState, minuteOfDay: Int = parseMinute(state.world.currentTime)): List<FusionNpcRoutineProposal> {
        require(state.validate().isEmpty()) { state.validate().joinToString("; ") }
        require(minuteOfDay in 0..1439) { "Minute of day must be between 0 and 1439" }
        return state.npcs.asSequence()
            .filter { it.status.equals("alive", ignoreCase = true) }
            .mapNotNull { npc ->
                val active = npc.dailyRoutine
                    .filter { entry ->
                        val offset = (minuteOfDay - entry.startMinute + 1440) % 1440
                        offset < entry.durationMinutes
                    }
                    .sortedWith(compareBy<NpcRoutineEntry> { it.startMinute }.thenBy { it.activity })
                    .firstOrNull() ?: return@mapNotNull null
                FusionNpcRoutineProposal(
                    proposalId = "${state.campaignId}:${state.revision}:${npc.id}:routine:${active.startMinute}",
                    campaignId = state.campaignId,
                    baseRevision = state.revision,
                    npcId = npc.id,
                    activity = active.activity,
                    scheduledLocationId = active.locationId,
                    currentLocationId = npc.currentLocationId,
                    startMinute = active.startMinute,
                )
            }.toList()
    }

    private fun parseMinute(value: String): Int {
        val match = Regex("^([01]?[0-9]|2[0-3]):([0-5][0-9])$").matchEntire(value.trim())
            ?: throw IllegalArgumentException("World time must use HH:mm format to evaluate NPC routines")
        return match.groupValues[1].toInt() * 60 + match.groupValues[2].toInt()
    }
}
