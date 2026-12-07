package com.druk.lmplayground.data

/**
 * Turns an authored routine's destination into an inspectable travel proposal.
 * Approval moves the NPC by one edge only; it never teleports or overrides a newer routine.
 */
data class FusionNpcRoutineTravelProposal(
    val proposalId: String,
    val campaignId: String,
    val baseRevision: Long,
    val npcId: String,
    val activity: String,
    val originLocationId: String,
    val destinationLocationId: String,
    val route: List<String>,
)

object FusionNpcRoutineTravelResolver {
    fun proposalsAt(
        state: FusionCampaignState,
        minuteOfDay: Int,
    ): List<FusionNpcRoutineTravelProposal> {
        require(state.validate().isEmpty()) { state.validate().joinToString("; ") }
        return FusionNpcRoutinePlanner.activeAt(state, minuteOfDay).mapNotNull { routine ->
            val destination = routine.scheduledLocationId ?: return@mapNotNull null
            val origin = routine.currentLocationId ?: return@mapNotNull null
            if (destination == origin) return@mapNotNull null
            val route = FusionTravelResolver.shortestRoute(state, origin, destination)
                ?: return@mapNotNull null
            if (route.size < 2) return@mapNotNull null
            FusionNpcRoutineTravelProposal(
                proposalId = "${state.campaignId}:${state.revision}:${routine.npcId}:routine-travel:${routine.startMinute}:$destination",
                campaignId = state.campaignId,
                baseRevision = state.revision,
                npcId = routine.npcId,
                activity = routine.activity,
                originLocationId = origin,
                destinationLocationId = destination,
                route = route,
            )
        }
    }

    fun approveOneStep(
        current: FusionCampaignState,
        proposal: FusionNpcRoutineTravelProposal,
        minuteOfDay: Int,
        timestamp: Long = System.currentTimeMillis(),
    ): FusionCampaignApplyResult {
        if (proposal.campaignId != current.campaignId) return FusionCampaignApplyResult.Rejected("Proposal belongs to another campaign")
        if (proposal.baseRevision != current.revision) return FusionCampaignApplyResult.Rejected("Campaign changed since this routine travel was proposed")
        val active = runCatching { FusionNpcRoutinePlanner.activeAt(current, minuteOfDay) }.getOrElse {
            return FusionCampaignApplyResult.Rejected(it.message ?: "Current routine cannot be evaluated")
        }.firstOrNull { it.npcId == proposal.npcId }
            ?: return FusionCampaignApplyResult.Rejected("NPC has no active routine at this time")
        if (active.activity != proposal.activity || active.startMinute != proposalStartMinute(proposal) ||
            active.scheduledLocationId != proposal.destinationLocationId) {
            return FusionCampaignApplyResult.Rejected("NPC's active routine no longer matches this proposal")
        }
        val npc = current.npcs.firstOrNull { it.id == proposal.npcId }
            ?: return FusionCampaignApplyResult.Rejected("NPC no longer exists")
        if (!npc.status.equals("alive", ignoreCase = true)) return FusionCampaignApplyResult.Rejected("NPC is no longer alive")
        if (npc.currentLocationId != proposal.originLocationId) return FusionCampaignApplyResult.Rejected("NPC has moved since this proposal")
        val actualRoute = FusionTravelResolver.shortestRoute(current, proposal.originLocationId, proposal.destinationLocationId)
            ?: return FusionCampaignApplyResult.Rejected("Routine destination is no longer reachable")
        if (actualRoute != proposal.route || actualRoute.size < 2 ||
            proposal.proposalId != "${current.campaignId}:${current.revision}:${proposal.npcId}:routine-travel:${active.startMinute}:${proposal.destinationLocationId}") {
            return FusionCampaignApplyResult.Rejected("Routine travel proposal is invalid")
        }
        return FusionTravelResolver.moveNpcOneStep(current, proposal.npcId, proposal.destinationLocationId, timestamp)
    }

    private fun proposalStartMinute(proposal: FusionNpcRoutineTravelProposal): Int =
        proposal.proposalId.substringAfter(":routine-travel:").substringBefore(":").toIntOrNull() ?: -1
}
