package com.druk.lmplayground.conversation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.druk.lmplayground.data.FusionCampaignState
import com.druk.lmplayground.data.FusionNpcActionProposal
import com.druk.lmplayground.data.FusionNpcActionProposalBuilder

/**
 * Human review surface for deterministic NPC intentions. Nothing is applied
 * until the player explicitly approves a proposal.
 */
@Composable
fun FusionNpcActionsDialog(
    state: FusionCampaignState,
    onDismiss: () -> Unit,
    onApprove: (FusionNpcActionProposal) -> Unit,\n    onComplete: (String) -> Unit,
) {
    var ignoredIds by remember(state.campaignId, state.revision) { mutableStateOf(emptySet<String>()) }
    val proposals = FusionNpcActionProposalBuilder.build(state).filterNot { it.proposalId in ignoredIds }
    val recentActions = state.events.asReversed()
        .filter { it.type.startsWith("npc_action_started:") && state.events.none { done -> done.id == it.id + ":completed" } }
        .take(8)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Actions autonomes des PNJ") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Les PNJ proposent une intention selon leurs besoins, objectifs et souvenirs. " +
                        "Aucune action ne se produit sans ton approbation.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (proposals.isEmpty()) {
                    Text("Aucune action urgente ou aucun objectif personnel à poursuivre pour le moment.")
                } else {
                    proposals.forEach { proposal ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(proposal.npcName, style = MaterialTheme.typography.titleSmall)
                            Text(proposal.description, style = MaterialTheme.typography.bodyMedium)
                            Text("Motif : ${proposal.motive}", style = MaterialTheme.typography.bodySmall)
                            if (proposal.personality.isNotBlank()) {
                                Text("Personnalité : ${proposal.personality}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (proposal.locationId != null) {
                                Text("Lieu : ${proposal.locationId}", style = MaterialTheme.typography.bodySmall)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { onApprove(proposal) }) { Text("Approuver") }
                                OutlinedButton(onClick = { ignoredIds = ignoredIds + proposal.proposalId }) {
                                    Text("Ignorer")
                                }
                            }
                        }
                    }
                }
                if (recentActions.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Actions commencées", style = MaterialTheme.typography.titleSmall)
                    recentActions.forEach { event ->
                        Text("• ${event.summary}", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { onComplete(event.id) }) { Text("Confirmer la fin") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Fermer") }
        },
    )
}
