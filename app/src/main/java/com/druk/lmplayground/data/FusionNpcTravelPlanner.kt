package com.druk.lmplayground.data

/**
 * Finds a reachable, semantically relevant destination for an NPC intention.
 * Proposals are read-only; movement happens only after an explicit approval.
 */
data class FusionNpcTravelProposal(
    val proposalId: String,
    val campaignId: String,
    val baseRevision: Long,
    val npcId: String,
    val originLocationId: String,
    val destinationLocationId: String,
    val route: List<String>,
    val motive: String,
    val destinationName: String,
)

object FusionNpcTravelPlanner {
    fun build(state: FusionCampaignState, needThreshold: Int = FusionNpcDecisionEngine.DEFAULT_NEED_THRESHOLD): List<FusionNpcTravelProposal> {
        require(state.validate().isEmpty()) { state.validate().joinToString("; ") }
        return FusionNpcDecisionEngine.plan(state, needThreshold).mapNotNull { decision ->
            val origin = decision.locationId ?: return@mapNotNull null
            val terms = searchTerms(decision.motive, decision.intention)
            if (terms.isEmpty()) return@mapNotNull null
            val destination = state.locations.asSequence()
                .filter { it.id != origin }
                .mapNotNull { location ->
                    val route = FusionTravelResolver.shortestRoute(state, origin, location.id) ?: return@mapNotNull null
                    val searchable = (location.name + " " + location.description + " " + location.tags.joinToString(" ")).lowercase()
                    if (terms.none { term -> searchable.contains(term) }) return@mapNotNull null
                    location to route
                }
                .sortedWith(compareBy<Pair<LocationState, List<String>>> { it.second.size }
                    .thenBy { it.first.id })
                .firstOrNull() ?: return@mapNotNull null
            val location = destination.first
            FusionNpcTravelProposal(
                proposalId = "${state.campaignId}:${state.revision}:${decision.npcId}:travel:${location.id}",
                campaignId = state.campaignId,
                baseRevision = state.revision,
                npcId = decision.npcId,
                originLocationId = origin,
                destinationLocationId = location.id,
                route = destination.second,
                motive = decision.motive,
                destinationName = location.name,
            )
        }
    }

    /** Approval advances exactly one edge and rejects stale or altered route previews. */
    fun approveOneStep(
        current: FusionCampaignState,
        proposal: FusionNpcTravelProposal,
        timestamp: Long = System.currentTimeMillis(),
    ): FusionCampaignApplyResult {
        if (proposal.campaignId != current.campaignId) return FusionCampaignApplyResult.Rejected("Proposal belongs to another campaign")
        if (proposal.baseRevision != current.revision) return FusionCampaignApplyResult.Rejected("Campaign changed since this route was proposed")
        val npc = current.npcs.firstOrNull { it.id == proposal.npcId }
            ?: return FusionCampaignApplyResult.Rejected("NPC no longer exists")
        if (!npc.status.equals("alive", ignoreCase = true)) return FusionCampaignApplyResult.Rejected("NPC is no longer alive")
        if (npc.currentLocationId != proposal.originLocationId) return FusionCampaignApplyResult.Rejected("NPC has moved since this route was proposed")
        val actualRoute = FusionTravelResolver.shortestRoute(current, proposal.originLocationId, proposal.destinationLocationId)
            ?: return FusionCampaignApplyResult.Rejected("Destination is no longer reachable")
        if (proposal.route != actualRoute || actualRoute.size < 2 ||
            proposal.proposalId != "${current.campaignId}:${current.revision}:${proposal.npcId}:travel:${proposal.destinationLocationId}") {
            return FusionCampaignApplyResult.Rejected("Route proposal is invalid")
        }
        return FusionTravelResolver.moveNpcOneStep(current, proposal.npcId, proposal.destinationLocationId, timestamp)
    }

    private fun searchTerms(motive: String, intention: String): List<String> {
        val text = (motive + " " + intention).lowercase()
        return when {
            "hunger" in text || "food" in text || "faim" in text ->
                listOf("food", "restaurant", "market", "grocery", "kitchen", "food", "nourriture", "marché", "cuisine")
            "thirst" in text || "water" in text || "soif" in text ->
                listOf("water", "well", "river", "lake", "fountain", "eau", "puits", "rivière", "lac")
            "fatigue" in text || "sleep" in text || "rest" in text ->
                listOf("rest", "sleep", "bed", "inn", "home", "shelter", "repos", "auberge", "maison", "abri")
            "stress" in text || "fear" in text || "safety" in text || "peur" in text ->
                listOf("safe", "guard", "shelter", "home", "sanctuary", "sûr", "garde", "abri", "maison")
            else -> {
                val words = intention.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
                    .filter { it.length >= 4 }
                words.take(5)
            }
        }.distinct()
    }
}
