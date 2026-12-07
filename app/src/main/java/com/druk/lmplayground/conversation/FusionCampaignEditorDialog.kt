package com.druk.lmplayground.conversation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.druk.lmplayground.data.FusionCampaignState
import com.druk.lmplayground.data.WorldState
import com.druk.lmplayground.data.PlayerState
import com.druk.lmplayground.data.NpcState
import com.druk.lmplayground.data.QuestState
import com.druk.lmplayground.data.InventoryEntry
import java.util.UUID

@Composable
internal fun FusionCampaignEditorDialog(
    initial: FusionCampaignState?,
    onDismiss: () -> Unit,
    onSave: (FusionCampaignState) -> Unit,
    onRemove: () -> Unit,
) {
    val base = remember(initial?.campaignId) { initial ?: FusionCampaignState() }
    var worldName by remember(base.campaignId) { mutableStateOf(base.world.name) }
    var setting by remember(base.campaignId) { mutableStateOf(base.world.setting) }
    var worldTime by remember(base.campaignId) { mutableStateOf(base.world.currentTime) }
    var playerName by remember(base.campaignId) { mutableStateOf(base.player.name) }
    var playerIdentity by remember(base.campaignId) { mutableStateOf(base.player.identity) }
    var npcName by remember(base.campaignId) { mutableStateOf("") }
    var questTitle by remember(base.campaignId) { mutableStateOf("") }
    var itemName by remember(base.campaignId) { mutableStateOf("") }
    var itemQuantity by remember(base.campaignId) { mutableStateOf("1") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Nouvelle campagne FUSION" else "Campagne FUSION") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text("MONDE", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(worldName, { worldName = it }, label = { Text("Nom du monde") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(setting, { setting = it }, label = { Text("Univers / contexte") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(worldTime, { worldTime = it }, label = { Text("Temps actuel") }, modifier = Modifier.fillMaxWidth(), singleLine = true)

                Text("JOUEUR", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(playerName, { playerName = it }, label = { Text("Nom du personnage") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(playerIdentity, { playerIdentity = it }, label = { Text("Identité / rôle") }, modifier = Modifier.fillMaxWidth())

                Text("ÉTAT DE LA CAMPAGNE", style = MaterialTheme.typography.titleSmall)
                Text("PNJ : ${base.npcs.size} • Quêtes : ${base.quests.size} • Objets : ${base.inventory.size}")
                base.npcs.take(8).forEach { Text("• PNJ : ${it.name} — ${it.status}", style = MaterialTheme.typography.bodySmall) }
                base.quests.take(8).forEach { Text("• Quête : ${it.title} — ${it.status}", style = MaterialTheme.typography.bodySmall) }
                base.inventory.take(8).forEach { Text("• ${it.name} ×${it.quantity}", style = MaterialTheme.typography.bodySmall) }

                Text("AJOUTER AU MONDE", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(npcName, { npcName = it }, label = { Text("Nouveau PNJ (facultatif)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(questTitle, { questTitle = it }, label = { Text("Nouvelle quête (facultatif)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(itemName, { itemName = it }, label = { Text("Nouvel objet (facultatif)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(itemQuantity, { itemQuantity = it.filter(Char::isDigit).take(5) }, label = { Text("Quantité") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val npcs = if (npcName.isBlank()) base.npcs else base.npcs + NpcState(
                    id = UUID.randomUUID().toString(), name = npcName.trim()
                )
                val quests = if (questTitle.isBlank()) base.quests else base.quests + QuestState(
                    id = UUID.randomUUID().toString(), title = questTitle.trim()
                )
                val quantity = itemQuantity.toIntOrNull()?.coerceAtLeast(1) ?: 1
                val inventory = if (itemName.isBlank()) base.inventory else base.inventory + InventoryEntry(
                    itemId = UUID.randomUUID().toString(), name = itemName.trim(), quantity = quantity
                )
                onSave(base.copy(
                    world = WorldState(
                        name = worldName.trim(),
                        setting = setting.trim(),
                        currentTime = worldTime.trim(),
                        currentLocationId = base.world.currentLocationId,
                        rulesSummary = base.world.rulesSummary,
                    ),
                    player = base.player.copy(name = playerName.trim(), identity = playerIdentity.trim()),
                    npcs = npcs,
                    quests = quests,
                    inventory = inventory,
                    revision = base.revision + 1,
                ))
            }) { Text("Enregistrer") }
        },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                if (initial != null) TextButton(onClick = onRemove) { Text("Détacher") }
                TextButton(onClick = onDismiss) { Text("Annuler") }
            }
        }
    )
}
