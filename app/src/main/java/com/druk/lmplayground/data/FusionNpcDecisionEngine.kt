package com.druk.lmplayground.data

/**
 * Produces a bounded, inspectable intention for each living NPC.
 *
 * This is a deterministic planner, not an LLM and not an action executor.
 * Need values at/above the threshold take priority over personal goals. When
 * no need is urgent, the NPC's first recorded goal is selected. Only that
 * NPC's own memories and known facts are included in the resulting context.
 */
data class FusionNpcDecision(
    val npcId: String,
    val npcName: String,
    val motive: String,
    val intention: String,
    val locationId: String?,
    val personality: String,
    val privateKnownFacts: List<String>,
    val privateMemories: List<String>,
)

object FusionNpcDecisionEngine {
    const val DEFAULT_NEED_THRESHOLD = 75

    fun plan(
        state: FusionCampaignState,
        needThreshold: Int = DEFAULT_NEED_THRESHOLD,
    ): List<FusionNpcDecision> {
        val errors = state.validate()
        require(errors.isEmpty()) { errors.joinToString("; ") }
        require(needThreshold in 1..100) { "Need threshold must be between 1 and 100" }

        return state.npcs.asSequence()
            .filter { it.status.equals("alive", ignoreCase = true) }
            .mapNotNull { npc ->
                val urgentNeed = npc.needs.entries
                    .filter { it.value >= needThreshold }
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }
                        .thenBy { it.key.lowercase() })
                    .firstOrNull()

                val motive: String
                val intention: String
                if (urgentNeed != null) {
                    motive = "need:${urgentNeed.key}"
                    intention = needIntention(urgentNeed.key)
                } else {
                    val goal = npc.goals.firstOrNull { it.isNotBlank() } ?: return@mapNotNull null
                    motive = "goal"
                    intention = goal.trim()
                }

                FusionNpcDecision(
                    npcId = npc.id,
                    npcName = npc.name,
                    motive = motive,
                    intention = intention,
                    locationId = npc.currentLocationId,
                    personality = npc.personality,
                    privateKnownFacts = npc.knownFacts.toList(),
                    privateMemories = npc.memories.toList(),
                )
            }.toList()
    }

    private fun needIntention(need: String): String = when (need.trim().lowercase()) {
        "hunger", "food", "faim" -> "Find food"
        "thirst", "water", "soif" -> "Find water"
        "fatigue", "tiredness", "sleep", "fatigue/sommeil" -> "Find a safe place to rest"
        "stress", "fear", "peur" -> "Seek safety or reduce stress"
        else -> "Address need: ${need.trim()}"
    }
}
