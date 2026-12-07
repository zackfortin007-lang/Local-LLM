package com.druk.lmplayground.data

/**
 * Applies only a player-confirmed objective completion. The reducer validates
 * the active quest and exact objective text before changing canonical state.
 */
object FusionQuestResolver {
    fun completeObjective(
        current: FusionCampaignState,
        questId: String,
        objective: String,
        timestamp: Long = System.currentTimeMillis(),
    ): FusionCampaignApplyResult {
        if (questId.isBlank() || objective.isBlank()) {
            return FusionCampaignApplyResult.Rejected("Quest and objective are required")
        }
        val quest = current.quests.firstOrNull { it.id == questId }
            ?: return FusionCampaignApplyResult.Rejected("Quest not found")
        val eventId = "quest-objective:${current.campaignId}:${current.revision}:$questId:${objective.hashCode()}"
        return FusionCampaignReducer.apply(
            current,
            current.revision,
            listOf(
                FusionCampaignChange.CompleteQuestObjective(questId, objective),
                FusionCampaignChange.RecordEvent(
                    WorldEvent(
                        id = eventId,
                        timestamp = timestamp,
                        type = "quest_objective_completed",
                        summary = "${quest.title}: $objective",
                        locationId = current.world.currentLocationId,
                    ),
                ),
            ),
        )
    }
}
