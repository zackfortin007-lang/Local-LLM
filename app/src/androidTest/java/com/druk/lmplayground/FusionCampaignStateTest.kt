package com.druk.lmplayground

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.druk.lmplayground.data.FactionState
import com.druk.lmplayground.data.FusionCampaignCodec
import com.druk.lmplayground.data.FusionCampaignState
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
                goals = listOf("Find his sister"), memories = listOf("Player saved him"))),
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
