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
    val campaignId: String,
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
                campaignId = state.campaignId,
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


/**
 * Resolves one explicitly approved proposal into an auditable "action started"
 * event. It deliberately does not invent success, move an NPC, or consume resources.
 */
object FusionNpcActionResolver {
    fun approveAndStart(
        current: FusionCampaignState,
        proposal: FusionNpcActionProposal,
        timestamp: Long = System.currentTimeMillis(),
    ): FusionCampaignApplyResult {
        if (proposal.campaignId != current.campaignId) {
            return FusionCampaignApplyResult.Rejected("Proposal belongs to another campaign")
        }
        if (proposal.baseRevision != current.revision) {
            return FusionCampaignApplyResult.Rejected("Campaign changed since this proposal was created")
        }
        if (proposal.proposalId.isBlank() || proposal.npcId.isBlank() || proposal.description.isBlank()) {
            return FusionCampaignApplyResult.Rejected("Proposal is incomplete")
        }
        val npc = current.npcs.firstOrNull { it.id == proposal.npcId }
            ?: return FusionCampaignApplyResult.Rejected("NPC no longer exists")
        if (!npc.status.equals("alive", ignoreCase = true)) {
            return FusionCampaignApplyResult.Rejected("NPC is no longer alive")
        }
        if (current.events.any { it.id == proposal.proposalId }) {
            return FusionCampaignApplyResult.Rejected("Proposal was already resolved")
        }

        val memory = "Started action: ${proposal.description}"
        val updatedNpc = npc.copy(memories = (npc.memories + memory).takeLast(MAX_NPC_MEMORIES))
        val event = WorldEvent(
            id = proposal.proposalId,
            timestamp = timestamp,
            type = "npc_action_started:${proposal.actionType.name}",
            summary = "${npc.name}: ${proposal.description}",
            actorIds = listOf(npc.id),
            locationId = npc.currentLocationId,
        )
        return FusionCampaignReducer.apply(
            current = current,
            expectedRevision = proposal.baseRevision,
            changes = listOf(
                FusionCampaignChange.UpsertNpc(updatedNpc),
                FusionCampaignChange.RecordEvent(event),
            ),
        )
    }

    private const val MAX_NPC_MEMORIES = 100
}

object FusionNpcActionCompletionResolver {
    fun complete(current: FusionCampaignState, startedEventId: String, timestamp: Long = System.currentTimeMillis()): FusionCampaignApplyResult {
        val started = current.events.firstOrNull { it.id == startedEventId }
            ?: return FusionCampaignApplyResult.Rejected("Started action was not found")
        if (!started.type.startsWith("npc_action_started:")) return FusionCampaignApplyResult.Rejected("Event is not a supported started NPC action")
        val actionType = runCatching { FusionNpcActionType.valueOf(started.type.substringAfter("npc_action_started:")) }.getOrNull()
            ?: return FusionCampaignApplyResult.Rejected("Unknown NPC action type")
        if (current.events.any { it.id == startedEventId + ":completed" }) return FusionCampaignApplyResult.Rejected("Action was already completed")
        val npcId = started.actorIds.singleOrNull() ?: return FusionCampaignApplyResult.Rejected("Started action has no unique NPC actor")
        val npc = current.npcs.firstOrNull { it.id == npcId } ?: return FusionCampaignApplyResult.Rejected("NPC no longer exists")
        if (!npc.status.equals("alive", ignoreCase = true)) return FusionCampaignApplyResult.Rejected("NPC is no longer alive")
        val keys = when (actionType) {
            FusionNpcActionType.SEEK_FOOD -> setOf("hunger", "food", "faim")
            FusionNpcActionType.SEEK_WATER -> setOf("thirst", "water", "soif")
            FusionNpcActionType.REST -> setOf("fatigue", "tiredness", "sleep", "fatigue/sommeil")
            FusionNpcActionType.SEEK_SAFETY -> setOf("stress", "fear", "peur")
            FusionNpcActionType.ADDRESS_NEED -> setOf(started.summary.substringAfter("Address need: ", "").lowercase())
            FusionNpcActionType.PURSUE_GOAL -> emptySet()
        }
        val updated = npc.copy(
            needs = npc.needs.mapValues { (key, value) -> if (key.lowercase() in keys) 0 else value },
            memories = (npc.memories + "Completed action: " + started.summary.substringAfter(": ")).takeLast(100),
        )
        val event = WorldEvent(
            id = "$" + "startedEventId:completed", timestamp = timestamp, type = "npc_action_completed",
            summary = started.summary, actorIds = listOf(npc.id), locationId = npc.currentLocationId,
        )
        return FusionCampaignReducer.apply(current, current.revision, listOf(
            FusionCampaignChange.UpsertNpc(updated), FusionCampaignChange.RecordEvent(event),
        ))
    }
}
