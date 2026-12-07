package com.druk.lmplayground.data

enum class FusionTrustLevel { UNKNOWN, HOSTILE, WARY, NEUTRAL, FRIENDLY, TRUSTED }
enum class FusionAffinityLevel { UNKNOWN, DISLIKES, DISTANT, NEUTRAL, LIKES, CLOSE }

data class FusionRelationshipView(
    val characterId: String,
    val targetId: String,
    val trust: Int?,
    val affinity: Int?,
    val trustLevel: FusionTrustLevel,
    val affinityLevel: FusionAffinityLevel,
    val notes: String,
)

object FusionRelationshipViewBuilder {
    /** A presentation-only projection; it never creates or mutates relationship records. */
    fun build(state: FusionCampaignState, characterId: String, targetId: String): FusionRelationshipView {
        require(characterId.isNotBlank() && targetId.isNotBlank() && characterId != targetId)
        val relationship = state.relationships.firstOrNull {
            it.characterId == characterId && it.targetId == targetId
        }
        return FusionRelationshipView(
            characterId = characterId,
            targetId = targetId,
            trust = relationship?.trust,
            affinity = relationship?.affinity,
            trustLevel = relationship?.trust?.let(::trustLevel) ?: FusionTrustLevel.UNKNOWN,
            affinityLevel = relationship?.affinity?.let(::affinityLevel) ?: FusionAffinityLevel.UNKNOWN,
            notes = relationship?.notes.orEmpty(),
        )
    }

    private fun trustLevel(value: Int) = when {
        value <= -60 -> FusionTrustLevel.HOSTILE
        value <= -21 -> FusionTrustLevel.WARY
        value < 20 -> FusionTrustLevel.NEUTRAL
        value < 60 -> FusionTrustLevel.FRIENDLY
        else -> FusionTrustLevel.TRUSTED
    }

    private fun affinityLevel(value: Int) = when {
        value <= -60 -> FusionAffinityLevel.DISLIKES
        value <= -21 -> FusionAffinityLevel.DISTANT
        value < 20 -> FusionAffinityLevel.NEUTRAL
        value < 60 -> FusionAffinityLevel.LIKES
        else -> FusionAffinityLevel.CLOSE
    }
}
