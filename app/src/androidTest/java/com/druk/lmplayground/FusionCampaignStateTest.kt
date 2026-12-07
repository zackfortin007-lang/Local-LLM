package com.druk.lmplayground

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.druk.lmplayground.data.FactionState
import com.druk.lmplayground.data.FusionCampaignCodec
import com.druk.lmplayground.data.FusionCampaignContextBuilder
import com.druk.lmplayground.data.FusionCampaignState
import com.druk.lmplayground.data.FusionCampaignReducer
import com.druk.lmplayground.data.FusionCampaignApplyResult
import com.druk.lmplayground.data.FusionCampaignChange
import com.druk.lmplayground.data.InventoryEntry
import com.druk.lmplayground.data.NpcState
import com.druk.lmplayground.data.PlayerState
import com.druk.lmplayground.data.QuestState
import com.druk.lmplayground.data.WorldEvent
import com.druk.lmplayground.data.WorldState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FusionCampaignStateTest {

    @Test
    fun roundTripPreservesCanonicalCampaignState() {
        val original = FusionCampaignState(
            campaignId = "campaign-1",
            revision = 4,
            world = WorldState("Ashfall", "Dark fantasy", "Day 3, dusk", "village", "No resurrection"),
            player = PlayerState("Mira", "Ranger", "Exile", mapOf("agility" to 7), mapOf("health" to 12)),
            npcs = listOf(NpcState("npc-1", "Tarin", personality = "Cautious",
                goals = listOf("Find his sister"), knownFacts = listOf("Player saved him"), memories = listOf("Player saved him"))),
            factions = listOf(FactionState("faction-1", "The Wardens", influence = 3)),
            quests = listOf(QuestState("quest-1", "Missing", status = "active")),
            inventory = listOf(InventoryEntry("item-1", "Rope", 2)),
            events = listOf(WorldEvent("event-1", 123L, "discovery", "Found the old road")),
        )

        val restored = FusionCampaignCodec.decode(FusionCampaignCodec.encode(original))

        assertEquals(original.campaignId, restored.campaignId)
        assertEquals(original.world, restored.world)
        assertEquals(original.player, restored.player)
        assertEquals(original.npcs, restored.npcs)
        assertEquals(original.factions, restored.factions)
        assertEquals(original.quests, restored.quests)
        assertEquals(original.inventory, restored.inventory)
        assertEquals(original.events, restored.events)
        assertEquals(5L, restored.revision)
    }

    @Test
    fun contextBuilderPrioritizesWorldPlayerAndActiveQuestWithinBudget() {
        val state = FusionCampaignState(
            world = WorldState(name = "Ashfall", currentTime = "Dusk"),
            player = PlayerState(name = "Mira"),
            quests = listOf(QuestState("q1", "Find the healer", status = "active")),
            events = (1..20).map { WorldEvent("e$it", it.toLong(), "event", "Event number $it") },
        )
        val context = FusionCampaignContextBuilder.build(state, 700)
        assertTrue(context.contains("Ashfall"))
        assertTrue(context.contains("Mira"))
        assertTrue(context.contains("Find the healer"))
        assertTrue(context.length <= 700)
    }

    @Test
    fun npcKnowledgeSurvivesSerialization() {
        val npc = NpcState("npc", "Tarin", knownFacts = listOf("The gate is locked"))
        val restored = FusionCampaignCodec.decode(
            FusionCampaignCodec.encode(FusionCampaignState(npcs = listOf(npc)))
        )
        assertEquals(listOf("The gate is locked"), restored.npcs.single().knownFacts)
    }

    @Test
    fun reducerAppliesInventoryAndRecordsNewRevision() {
        val initial = FusionCampaignState(campaignId = "reduce", revision = 7)
        val result = FusionCampaignReducer.apply(initial, 7, listOf(
            FusionCampaignChange.AddInventory(InventoryEntry("potion", "Potion", 2)),
            FusionCampaignChange.RemoveInventory("potion", 1),
            FusionCampaignChange.RecordEvent(WorldEvent("event-1", 456L, "loot", "Found a potion")),
        ))
        assertTrue(result is FusionCampaignApplyResult.Applied)
        val updated = (result as FusionCampaignApplyResult.Applied).state
        assertEquals(8L, updated.revision)
        assertEquals(1, updated.inventory.single().quantity)
        assertEquals("Found a potion", updated.events.single().summary)
    }

    @Test
    fun reducerRejectsStaleProposalsAndImpossibleInventoryChanges() {
        val initial = FusionCampaignState(campaignId = "reduce", revision = 3)
        val stale = FusionCampaignReducer.apply(initial, 2, listOf(
            FusionCampaignChange.SetWorldTime("Midnight")
        ))
        assertTrue(stale is FusionCampaignApplyResult.Rejected)

        val impossible = FusionCampaignReducer.apply(initial, 3, listOf(
            FusionCampaignChange.RemoveInventory("missing", 1)
        ))
        assertTrue(impossible is FusionCampaignApplyResult.Rejected)
        assertEquals(3L, initial.revision)
        assertTrue(initial.inventory.isEmpty())
    }

    @Test
    fun duplicateNpcIdsAreRejected() {
        val state = FusionCampaignState(npcs = listOf(
            NpcState("same", "One"), NpcState("same", "Two")
        ))
        assertTrue(state.validate().any { it.contains("NPC IDs") })
    }

    @Test
    fun unsupportedSchemaIsRejected() {
        try {
            FusionCampaignCodec.decode("""{"schemaVersion":999,"campaignId":"x"}""")
            throw AssertionError("Expected unsupported schema to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("Unsupported"))
        }
    }
}
