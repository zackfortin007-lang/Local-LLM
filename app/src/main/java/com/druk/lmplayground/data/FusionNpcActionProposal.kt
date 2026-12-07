package com.druk.lmplayground.data

/**
 * A reviewable NPC action suggestion. Building proposals never mutates campaign state.
 * The base revision makes stale previews detectable before a future approval flow.
 */
enum class FusionNpcActionType {
    SEEK_FOOD,
    SEEK_WATER,
    REST,
    SEEK_SAFETY,
    ADDRESS_NEED,
    PURSUE_GOAL,
}

data class FusionNpcActionProposal(
    val proposalId: String,
    val baseRevision: Long,
    val npcId: String,
    val npcName: String,
    val actionType: FusionNpcActionType,
    val motive: String,
    val description: String,
    val locationId: String?,
    val personality: String,
    val privateKnownFacts: List<String>,
    val privateMemories: List<String>,
)

object FusionNpcActionProposalBuilder {
    fun build(
        state: FusionCampaignState,
        needThreshold: Int = FusionNpcDecisionEngine.DEFAULT_NEED_THRESHOLD,
    ): List<FusionNpcActionProposal> {
        return FusionNpcDecisionEngine.plan(state, needThreshold).map { decision ->
            val actionType = actionTypeFor(decision)
            FusionNpcActionProposal(
                proposalId = "${state.campaignId}:${state.revision}:${decision.npcId}:${actionType.name}",
                baseRevision = state.revision,
                npcId = decision.npcId,
                npcName = decision.npcName,
                actionType = actionType,
                motive = decision.motive,
                description = decision.intention,
                locationId = decision.locationId,
                personality = decision.personality,
                privateKnownFacts = decision.privateKnownFacts.toList(),
                privateMemories = decision.privateMemories.toList(),
            )
        }
    }

    private fun actionTypeFor(decision: FusionNpcDecision): FusionNpcActionType {
        if (decision.motive == "goal") return FusionNpcActionType.PURSUE_GOAL
        return when (decision.intention) {
            "Find food" -> FusionNpcActionType.SEEK_FOOD
            "Find water" -> FusionNpcActionType.SEEK_WATER
            "Find a safe place to rest" -> FusionNpcActionType.REST
            "Seek safety or reduce stress" -> FusionNpcActionType.SEEK_SAFETY
            else -> FusionNpcActionType.ADDRESS_NEED
        }
    }
}
