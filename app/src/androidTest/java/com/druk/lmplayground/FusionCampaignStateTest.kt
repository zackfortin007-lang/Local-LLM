package com.druk.lmplayground

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.druk.lmplayground.data.FactionState
import com.druk.lmplayground.data.FusionCampaignCodec
import com.druk.lmplayground.data.FusionCampaignContextBuilder
import com.druk.lmplayground.data.FusionCampaignState
import com.druk.lmplayground.data.FusionNpcSimulation
import com.druk.lmplayground.data.FusionWorldTickResolver
import com.druk.lmplayground.data.FusionNpcDecisionEngine
import com.druk.lmplayground.data.FusionNpcActionProposalBuilder
import com.druk.lmplayground.data.FusionNpcActionType
import com.druk.lmplayground.data.FusionNpcActionResolver
import com.druk.lmplayground.data.FusionNpcActionCompletionResolver
import com.druk.lmplayground.data.FusionCampaignReducer
import com.druk.lmplayground.data.FusionTravelResolver
import com.druk.lmplayground.data.FusionNpcTravelPlanner
import com.druk.lmplayground.data.FusionSocialInteraction
import com.druk.lmplayground.data.FusionSocialInteractionResolver
import com.druk.lmplayground.data.RelationshipState
import com.druk.lmplayground.data.FusionRelationshipViewBuilder
import com.druk.lmplayground.data.FusionTrustLevel
import com.druk.lmplayground.data.FusionAffinityLevel
import com.druk.lmplayground.data.FusionEncounterResolver
import com.druk.lmplayground.data.FusionQuestResolver
import com.druk.lmplayground.data.FusionCampaignApplyResult
import com.druk.lmplayground.data.FusionCampaignChange
import com.druk.lmplayground.data.InventoryEntry
import com.druk.lmplayground.data.LocationState
import com.druk.lmplayground.data.NpcState
import com.druk.lmplayground.data.NpcRoutineEntry
import com.druk.lmplayground.data.FusionAgentCapability
import com.druk.lmplayground.data.FusionAgentDescriptor
import com.druk.lmplayground.data.FusionAgentPlanner
import com.druk.lmplayground.data.FusionAgentRole
import com.druk.lmplayground.data.FusionWorkKind
import com.druk.lmplayground.data.FusionNpcRoutinePlanner
import com.druk.lmplayground.data.FusionNpcRoutineTravelResolver
import com.druk.lmplayground.data.PlayerState
import com.druk.lmplayground.data.QuestState
import com.druk.lmplayground.data.WorldEvent
import com.druk.lmplayground.data.WorldState
import com.druk.lmplayground.data.FusionAgentExecutor
import com.druk.lmplayground.data.FusionAgentRunner
import com.druk.lmplayground.data.FusionAgentTaskStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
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
    fun npcNeedsAdvanceDeterministicallyWithoutLeakingAcrossNpcs() {
        val state = FusionCampaignState(
            campaignId = "needs",
            revision = 2,
            npcs = listOf(
                NpcState("alive", "Ari", needs = mapOf("hunger" to 20, "fatigue" to 90)),
                NpcState("dead", "Bram", needs = mapOf("hunger" to 20), status = "dead"),
                NpcState("other", "Cira", needs = mapOf("thirst" to 30)),
            ),
        )

        val updated = FusionNpcSimulation.advanceNeeds(
            state, elapsedTicks = 3,
            deltaPerNeedPerTick = mapOf("hunger" to 10, "fatigue" to 5),
        )

        assertEquals(3L, updated.revision)
        assertEquals(mapOf("hunger" to 50, "fatigue" to 100), updated.npcs[0].needs)
        assertEquals(mapOf("hunger" to 20), updated.npcs[1].needs)
        assertEquals(mapOf("thirst" to 30), updated.npcs[2].needs)
        assertEquals(2L, state.revision)
    }

    @Test
    fun npcNeedsSimulationRejectsInvalidElapsedTime() {
        try {
            FusionNpcSimulation.advanceNeeds(
                FusionCampaignState(), elapsedTicks = 0,
                deltaPerNeedPerTick = mapOf("hunger" to -1),
            )
            throw AssertionError("Expected invalid elapsed time to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("Elapsed ticks"))
        }
    }

    @Test
    fun npcDecisionPlannerPrioritizesNeedsAndKeepsKnowledgePrivate() {
        val state = FusionCampaignState(
            npcs = listOf(
                NpcState(
                    id = "npc-a", name = "Ari", personality = "Cautious",
                    needs = mapOf("hunger" to 80, "fatigue" to 90),
                    goals = listOf("Find my sister"),
                    knownFacts = listOf("The north gate is locked"),
                    memories = listOf("A stranger helped me"),
                    currentLocationId = "inn",
                ),
                NpcState(
                    id = "npc-b", name = "Bram",
                    goals = listOf("Repair the cart"),
                    knownFacts = listOf("The bridge is broken"),
                ),
                NpcState(id = "npc-dead", name = "Dead", goals = listOf("Return home"), status = "dead"),
                NpcState(id = "npc-idle", name = "Idle"),
            ),
        )

        val decisions = FusionNpcDecisionEngine.plan(state)

        assertEquals(2, decisions.size)
        assertEquals("npc-a", decisions[0].npcId)
        assertEquals("Find a safe place to rest", decisions[0].intention)
        assertEquals(listOf("The north gate is locked"), decisions[0].privateKnownFacts)
        assertEquals(listOf("A stranger helped me"), decisions[0].privateMemories)
        assertEquals("inn", decisions[0].locationId)
        assertEquals("npc-b", decisions[1].npcId)
        assertEquals("Repair the cart", decisions[1].intention)
        assertTrue(decisions[0].privateKnownFacts.none { it == "The bridge is broken" })
    }

    @Test
    fun npcDecisionPlannerUsesStableTieBreakAndValidatesThreshold() {
        val state = FusionCampaignState(
            npcs = listOf(NpcState("npc", "Ari", needs = mapOf("thirst" to 80, "hunger" to 80))),
        )
        assertEquals("Find food", FusionNpcDecisionEngine.plan(state).single().intention)
        try {
            FusionNpcDecisionEngine.plan(state, needThreshold = 0)
            throw AssertionError("Expected invalid threshold to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("threshold"))
        }
    }

    @Test
    fun npcActionProposalsAreTypedReviewableAndDoNotMutateCampaign() {
        val state = FusionCampaignState(
            campaignId = "proposal-campaign",
            revision = 12,
            npcs = listOf(
                NpcState("hungry", "Ari", needs = mapOf("hunger" to 90)),
                NpcState("goal", "Bram", goals = listOf("Repair the cart")),
            ),
        )

        val proposals = FusionNpcActionProposalBuilder.build(state)

        assertEquals(2, proposals.size)
        assertEquals(FusionNpcActionType.SEEK_FOOD, proposals[0].actionType)
        assertEquals(FusionNpcActionType.PURSUE_GOAL, proposals[1].actionType)
        assertEquals(12L, proposals[0].baseRevision)
        assertEquals("proposal-campaign:12:hungry:SEEK_FOOD", proposals[0].proposalId)
        assertEquals("Find food", proposals[0].description)
        assertEquals(12L, state.revision)
        assertTrue(state.events.isEmpty())
        assertEquals(proposals, FusionNpcActionProposalBuilder.build(state))
    }

    @Test
    fun npcActionProposalsPreservePerNpcKnowledgeAndRevisionForStaleCheck() {
        val state = FusionCampaignState(
            revision = 4,
            npcs = listOf(
                NpcState("one", "One", needs = mapOf("thirst" to 80),
                    knownFacts = listOf("I saw the river")),
                NpcState("two", "Two", goals = listOf("Find shelter"),
                    knownFacts = listOf("The cave is nearby")),
            ),
        )

        val proposals = FusionNpcActionProposalBuilder.build(state)

        assertEquals(listOf("I saw the river"), proposals[0].privateKnownFacts)
        assertEquals(listOf("The cave is nearby"), proposals[1].privateKnownFacts)
        assertEquals(4L, proposals[0].baseRevision)
        assertTrue(proposals[0].privateKnownFacts.none { it == "The cave is nearby" })
    }

    @Test
    fun approvingNpcActionRecordsStartedEventAndNpcMemoryOnlyOnce() {
        val state = FusionCampaignState(
            campaignId = "approve",
            revision = 5,
            npcs = listOf(NpcState("npc", "Ari", needs = mapOf("hunger" to 90),
                currentLocationId = "market", memories = listOf("Old memory"))),
        )
        val proposal = FusionNpcActionProposalBuilder.build(state).single()

        val result = FusionNpcActionResolver.approveAndStart(state, proposal, timestamp = 123L)

        assertTrue(result is FusionCampaignApplyResult.Applied)
        val updated = (result as FusionCampaignApplyResult.Applied).state
        assertEquals(6L, updated.revision)
        assertEquals("npc_action_started:SEEK_FOOD", updated.events.single().type)
        assertEquals("Ari: Find food", updated.events.single().summary)
        assertEquals("market", updated.events.single().locationId)
        assertEquals(listOf("Old memory", "Started action: Find food"), updated.npcs.single().memories)
        assertEquals(90, updated.npcs.single().needs["hunger"])
        assertTrue(FusionNpcActionResolver.approveAndStart(updated, proposal) is FusionCampaignApplyResult.Rejected)
        assertEquals(5L, state.revision)
        assertTrue(state.events.isEmpty())
    }


    @Test
    fun completingNpcActionAppliesOnlyPlayerConfirmedNeedAndRecordsHistory() {
        val initial = FusionCampaignState(
            campaignId = "complete",
            npcs = listOf(NpcState("npc", "Ari", needs = mapOf("hunger" to 90, "thirst" to 40))),
        )
        val proposal = FusionNpcActionProposalBuilder.build(initial).single()
        val started = FusionNpcActionResolver.approveAndStart(initial, proposal, timestamp = 10L)
            as FusionCampaignApplyResult.Applied
        val eventId = started.state.events.single().id

        val completed = FusionNpcActionCompletionResolver.complete(started.state, eventId, timestamp = 20L)
            as FusionCampaignApplyResult.Applied

        assertEquals(0, completed.state.npcs.single().needs["hunger"])
        assertEquals(40, completed.state.npcs.single().needs["thirst"])
        assertEquals("npc_action_completed", completed.state.events.last().type)
        assertTrue(completed.state.npcs.single().memories.last().startsWith("Completed action:"))
        assertTrue(FusionNpcActionCompletionResolver.complete(completed.state, eventId) is FusionCampaignApplyResult.Rejected)
        assertEquals(90, initial.npcs.single().needs["hunger"])
    }

    @Test
    fun approvingNpcActionRejectsWrongCampaignStaleAndDeadNpc() {
        val state = FusionCampaignState(
            campaignId = "approve",
            revision = 2,
            npcs = listOf(NpcState("npc", "Ari", needs = mapOf("thirst" to 90))),
        )
        val proposal = FusionNpcActionProposalBuilder.build(state).single()
        val wrongCampaign = FusionNpcActionResolver.approveAndStart(
            state, proposal.copy(campaignId = "other")
        )
        assertTrue(wrongCampaign is FusionCampaignApplyResult.Rejected)

        val staleState = state.copy(revision = 3)
        assertTrue(FusionNpcActionResolver.approveAndStart(staleState, proposal) is FusionCampaignApplyResult.Rejected)

        val deadState = state.copy(npcs = listOf(state.npcs.single().copy(status = "dead")))
        assertTrue(FusionNpcActionResolver.approveAndStart(deadState, proposal) is FusionCampaignApplyResult.Rejected)
    }


    @Test
    fun locationTransitionsMovePlayerAndNpcOnlyToExistingLocations() {
        val state = FusionCampaignState(
            campaignId = "travel",
            revision = 3,
            world = WorldState(currentLocationId = "square"),
            locations = listOf(
                LocationState("square", "Town square", discovered = true),
                LocationState("inn", "Inn", discovered = false),
            ),
            npcs = listOf(NpcState("npc", "Ari", currentLocationId = "square")),
        )

        val moved = FusionCampaignReducer.apply(state, 3, listOf(
            FusionCampaignChange.MovePlayerToLocation("inn"),
            FusionCampaignChange.MoveNpcToLocation("npc", "inn"),
            FusionCampaignChange.DiscoverLocation("inn"),
            FusionCampaignChange.RecordEvent(WorldEvent("travel-event", 50L, "travel", "Ari and player arrive at the inn")),
        )) as FusionCampaignApplyResult.Applied

        assertEquals("inn", moved.state.world.currentLocationId)
        assertEquals("inn", moved.state.npcs.single().currentLocationId)
        assertTrue(moved.state.locations.single { it.id == "inn" }.discovered)
        assertEquals(4L, moved.state.revision)
        assertEquals("travel-event", moved.state.events.single().id)

        val invalid = FusionCampaignReducer.apply(moved.state, 4, listOf(
            FusionCampaignChange.MoveNpcToLocation("npc", "missing"),
        ))
        assertTrue(invalid is FusionCampaignApplyResult.Rejected)
        assertEquals("inn", moved.state.npcs.single().currentLocationId)
    }

    @Test
    fun deadNpcCannotBeMovedByLocationTransition() {
        val state = FusionCampaignState(
            locations = listOf(LocationState("home", "Home")),
            npcs = listOf(NpcState("dead", "Bram", status = "dead")),
        )
        val result = FusionCampaignReducer.apply(state, state.revision, listOf(
            FusionCampaignChange.MoveNpcToLocation("dead", "home"),
        ))
        assertTrue(result is FusionCampaignApplyResult.Rejected)
        assertEquals(null, state.npcs.single().currentLocationId)
    }


    @Test
    fun travelUsesShortestConnectedRouteAndAdvancesOnlyOneEdge() {
        val state = FusionCampaignState(
            campaignId = "route",
            revision = 2,
            world = WorldState(currentLocationId = "square"),
            locations = listOf(
                LocationState("square", "Square", discovered = true, connectedLocationIds = listOf("market", "park")),
                LocationState("market", "Market", connectedLocationIds = listOf("inn")),
                LocationState("park", "Park", connectedLocationIds = listOf("inn")),
                LocationState("inn", "Inn"),
            ),
        )
        assertEquals(listOf("square", "market", "inn"),
            FusionTravelResolver.shortestRoute(state, "square", "inn"))

        val moved = FusionTravelResolver.movePlayerOneStep(state, "inn", timestamp = 77L)
            as FusionCampaignApplyResult.Applied
        assertEquals("market", moved.state.world.currentLocationId)
        assertEquals("player_travelled", moved.state.events.single().type)
        assertEquals("market", moved.state.events.single().locationId)
        assertTrue(moved.state.locations.single { it.id == "market" }.discovered)
        assertEquals("square", state.world.currentLocationId)
    }

    @Test
    fun travelRejectsDisconnectedLocationsAndMovesNpcAlongOneEdge() {
        val state = FusionCampaignState(
            campaignId = "npc-route",
            world = WorldState(currentLocationId = "home"),
            locations = listOf(
                LocationState("home", "Home", discovered = true, connectedLocationIds = listOf("road")),
                LocationState("road", "Road", connectedLocationIds = listOf("village")),
                LocationState("village", "Village"),
                LocationState("island", "Island"),
            ),
            npcs = listOf(NpcState("npc", "Ari", currentLocationId = "home")),
        )
        assertTrue(FusionTravelResolver.movePlayerOneStep(state, "island") is FusionCampaignApplyResult.Rejected)
        val moved = FusionTravelResolver.moveNpcOneStep(state, "npc", "village", timestamp = 88L)
            as FusionCampaignApplyResult.Applied
        assertEquals("road", moved.state.npcs.single().currentLocationId)
        assertEquals("npc_travelled", moved.state.events.single().type)
        assertTrue(moved.state.npcs.single().memories.last().contains("home to road"))
    }

    @Test
    fun campaignRejectsUnknownOrDuplicateLocationConnections() {
        val unknown = FusionCampaignState(locations = listOf(
            LocationState("home", "Home", connectedLocationIds = listOf("missing")),
        ))
        assertTrue(unknown.validate().any { it.contains("connections") })

        val duplicate = FusionCampaignState(locations = listOf(
            LocationState("home", "Home", connectedLocationIds = listOf("road", "road")),
            LocationState("road", "Road"),
        ))
        assertTrue(duplicate.validate().any { it.contains("unique") })
    }


    @Test
    fun encounterDetectionFindsCoLocatedPlayerAndNpcWithoutMutatingState() {
        val state = FusionCampaignState(
            campaignId = "encounter",
            world = WorldState(currentLocationId = "market"),
            player = PlayerState(name = "Mira"),
            locations = listOf(LocationState("market", "Market")),
            npcs = listOf(
                NpcState("a", "Ari", currentLocationId = "market"),
                NpcState("b", "Bram", currentLocationId = "market"),
                NpcState("c", "Cira", currentLocationId = "home"),
                NpcState("dead", "Dax", currentLocationId = "market", status = "dead"),
            ),
        )
        val proposals = FusionEncounterResolver.findAtLocation(state)
        assertEquals(3, proposals.size)
        assertTrue(proposals.any { it.actorIds == listOf("player", "a") })
        assertTrue(proposals.any { it.actorIds == listOf("player", "b") })
        assertTrue(proposals.any { it.actorIds == listOf("a", "b") })
        assertTrue(proposals.none { "dead" in it.actorIds || "c" in it.actorIds })
        assertTrue(state.events.isEmpty())
        assertTrue(state.npcs.all { it.memories.isEmpty() })
    }

    @Test
    fun encounterRecordingPersistsMemoryAndRejectsStaleOrSeparatedActors() {
        val state = FusionCampaignState(
            campaignId = "meet",
            revision = 4,
            world = WorldState(currentLocationId = "square"),
            player = PlayerState(name = "Mira"),
            locations = listOf(LocationState("square", "Town square")),
            npcs = listOf(NpcState("npc", "Ari", currentLocationId = "square")),
        )
        val proposal = FusionEncounterResolver.findAtLocation(state).single()
        val recorded = FusionEncounterResolver.record(state, proposal, timestamp = 100L)
            as FusionCampaignApplyResult.Applied
        assertEquals("encounter_recorded", recorded.state.events.single().type)
        assertEquals(listOf("player", "npc"), recorded.state.events.single().actorIds)
        assertTrue(recorded.state.npcs.single().memories.single().contains("Mira"))
        assertTrue(FusionEncounterResolver.record(recorded.state, proposal) is FusionCampaignApplyResult.Rejected)
        val stale = state.copy(revision = 5)
        assertTrue(FusionEncounterResolver.record(stale, proposal) is FusionCampaignApplyResult.Rejected)
        val separated = state.copy(npcs = listOf(state.npcs.single().copy(currentLocationId = "elsewhere")))
        assertTrue(FusionEncounterResolver.record(separated, proposal) is FusionCampaignApplyResult.Rejected)
        assertTrue(state.events.isEmpty())
    }


    @Test
    fun questObjectiveCompletionIsExplicitAndCompletesQuestOnlyAfterAllObjectives() {
        val state = FusionCampaignState(
            campaignId = "quest",
            revision = 1,
            world = WorldState(currentLocationId = "ruins"),
            quests = listOf(QuestState(
                id = "q1",
                title = "Find the lost map",
                objectives = listOf("Reach the ruins", "Recover the map"),
            )),
        )
        val first = FusionQuestResolver.completeObjective(state, "q1", "Reach the ruins", timestamp = 10L)
            as FusionCampaignApplyResult.Applied
        assertEquals("[x] Reach the ruins", first.state.quests.single().objectives[0])
        assertEquals("active", first.state.quests.single().status)
        assertEquals("quest_objective_completed", first.state.events.single().type)

        val second = FusionQuestResolver.completeObjective(first.state, "q1", "Recover the map", timestamp = 20L)
            as FusionCampaignApplyResult.Applied
        assertEquals("completed", second.state.quests.single().status)
        assertTrue(second.state.quests.single().objectives.all { it.startsWith("[x] ") })
        assertTrue(FusionQuestResolver.completeObjective(second.state, "q1", "Recover the map") is FusionCampaignApplyResult.Rejected)
        assertEquals("active", state.quests.single().status)
        assertTrue(state.events.isEmpty())
    }

    @Test
    fun questObjectiveCompletionRejectsUnknownQuestAndObjective() {
        val state = FusionCampaignState(quests = listOf(
            QuestState("q1", "Quest", objectives = listOf("Do the thing")),
        ))
        assertTrue(FusionQuestResolver.completeObjective(state, "missing", "Do the thing") is FusionCampaignApplyResult.Rejected)
        assertTrue(FusionQuestResolver.completeObjective(state, "q1", "Other thing") is FusionCampaignApplyResult.Rejected)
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

    @Test
    fun socialInteractionUpdatesPersistentRelationshipAndNpcMemory() {
        val state = FusionCampaignState(
            campaignId = "social",
            revision = 2,
            world = WorldState(currentLocationId = "inn"),
            locations = listOf(LocationState("inn", "Inn")),
            npcs = listOf(NpcState("ari", "Ari", currentLocationId = "inn")),
        )
        val interaction = FusionSocialInteraction(
            campaignId = "social",
            baseRevision = 2,
            locationId = "inn",
            actorIds = listOf("player", "ari"),
            description = "Shared a meal and discussed the missing caravan",
            trustDelta = 8,
            affinityDelta = 4,
            relationshipNotes = "Ari appreciated the help",
        )
        val result = FusionSocialInteractionResolver.apply(state, interaction, timestamp = 99L)
            as FusionCampaignApplyResult.Applied
        assertEquals(RelationshipState("player", "ari", 8, 4, "Ari appreciated the help"), result.state.relationships.single())
        assertTrue(result.state.npcs.single().memories.last().contains("Shared a meal"))
        assertEquals("social_interaction", result.state.events.single().type)
        assertEquals(2L, state.revision)
        assertTrue(FusionSocialInteractionResolver.apply(result.state, interaction) is FusionCampaignApplyResult.Rejected)
    }

    @Test
    fun socialInteractionRejectsStaleAbsentNpcAndUnboundedChanges() {
        val state = FusionCampaignState(
            campaignId = "social-check",
            world = WorldState(currentLocationId = "square"),
            locations = listOf(LocationState("square", "Square")),
            npcs = listOf(NpcState("ari", "Ari", currentLocationId = "square")),
        )
        val base = FusionSocialInteraction("social-check", 0, "square", listOf("player", "ari"), "Talked")
        assertTrue(FusionSocialInteractionResolver.apply(state.copy(revision = 1), base) is FusionCampaignApplyResult.Rejected)
        assertTrue(FusionSocialInteractionResolver.apply(state, base.copy(trustDelta = 26)) is FusionCampaignApplyResult.Rejected)
        assertTrue(FusionSocialInteractionResolver.apply(state, base.copy(locationId = "elsewhere")) is FusionCampaignApplyResult.Rejected)
        assertTrue(FusionSocialInteractionResolver.apply(state, base.copy(actorIds = listOf("player", "missing"))) is FusionCampaignApplyResult.Rejected)
        assertTrue(state.relationships.isEmpty())
        assertTrue(state.events.isEmpty())
    }

    @Test
    fun relationshipReducerValidatesAndUpsertsDirectedPairs() {
        val state = FusionCampaignState()
        val first = FusionCampaignReducer.apply(state, 0, listOf(
            FusionCampaignChange.UpsertRelationship(RelationshipState("player", "ari", trust = 10)),
        )) as FusionCampaignApplyResult.Applied
        val second = FusionCampaignReducer.apply(first.state, 1, listOf(
            FusionCampaignChange.UpsertRelationship(RelationshipState("player", "ari", trust = 20, affinity = -5)),
        )) as FusionCampaignApplyResult.Applied
        assertEquals(1, second.state.relationships.size)
        assertEquals(20, second.state.relationships.single().trust)
        assertEquals(-5, second.state.relationships.single().affinity)
        assertTrue(FusionCampaignReducer.apply(second.state, 2, listOf(
            FusionCampaignChange.UpsertRelationship(RelationshipState("ari", "ari")),
        )) is FusionCampaignApplyResult.Rejected)
        assertTrue(FusionCampaignReducer.apply(second.state, 2, listOf(
            FusionCampaignChange.UpsertRelationship(RelationshipState("player", "ari", trust = 101)),
        )) is FusionCampaignApplyResult.Rejected)
    }


    @Test
    fun npcToNpcSocialInteractionUpdatesBothPerspectivesAndBothMemories() {
        val state = FusionCampaignState(
            campaignId = "npc-friendship",
            revision = 6,
            locations = listOf(LocationState("inn", "Inn")),
            npcs = listOf(
                NpcState("ari", "Ari", currentLocationId = "inn"),
                NpcState("bex", "Bex", currentLocationId = "inn"),
                NpcState("elsewhere", "Cato", currentLocationId = "road"),
            ),
        )
        val interaction = FusionSocialInteraction(
            campaignId = "npc-friendship",
            baseRevision = 6,
            locationId = "inn",
            actorIds = listOf("ari", "bex"),
            description = "Ari shared a useful map with Bex",
            trustDelta = 7,
            affinityDelta = 3,
            relationshipNotes = "Shared map",
        )
        val result = FusionSocialInteractionResolver.apply(state, interaction, timestamp = 123L)
            as FusionCampaignApplyResult.Applied
        assertEquals(2, result.state.relationships.size)
        assertEquals(setOf("ari" to "bex", "bex" to "ari"),
            result.state.relationships.map { it.characterId to it.targetId }.toSet())
        assertTrue(result.state.relationships.all { it.trust == 7 && it.affinity == 3 })
        assertTrue(result.state.npcs.first { it.id == "ari" }.memories.last().contains("Bex"))
        assertTrue(result.state.npcs.first { it.id == "bex" }.memories.last().contains("Ari"))
        assertEquals("npc_social_interaction", result.state.events.single().type)
        assertTrue(state.relationships.isEmpty())
        assertTrue(state.events.isEmpty())
    }

    @Test
    fun npcSocialInteractionRejectsSeparatedDeadOrStaleParticipants() {
        val state = FusionCampaignState(
            campaignId = "npc-social-validation",
            revision = 1,
            locations = listOf(LocationState("inn", "Inn"), LocationState("road", "Road")),
            npcs = listOf(
                NpcState("ari", "Ari", currentLocationId = "inn"),
                NpcState("bex", "Bex", currentLocationId = "road"),
                NpcState("dead", "Dax", currentLocationId = "inn", status = "dead"),
            ),
        )
        val base = FusionSocialInteraction("npc-social-validation", 1, "inn", listOf("ari", "bex"), "Talked")
        assertTrue(FusionSocialInteractionResolver.apply(state, base) is FusionCampaignApplyResult.Rejected)
        assertTrue(FusionSocialInteractionResolver.apply(state, base.copy(actorIds = listOf("ari", "dead"))) is FusionCampaignApplyResult.Rejected)
        assertTrue(FusionSocialInteractionResolver.apply(state, base.copy(baseRevision = 0)) is FusionCampaignApplyResult.Rejected)
        assertTrue(state.relationships.isEmpty())
        assertTrue(state.events.isEmpty())
    }


    @Test
    fun relationshipViewDerivesDispositionWithoutMutatingSave() {
        val state = FusionCampaignState(
            relationships = listOf(
                RelationshipState("player", "ari", trust = 75, affinity = -30, notes = "Kept a promise"),
                RelationshipState("ari", "bex", trust = -70, affinity = 65),
            ),
        )
        val playerView = FusionRelationshipViewBuilder.build(state, "player", "ari")
        assertEquals(FusionTrustLevel.TRUSTED, playerView.trustLevel)
        assertEquals(FusionAffinityLevel.DISTANT, playerView.affinityLevel)
        assertEquals("Kept a promise", playerView.notes)

        val npcView = FusionRelationshipViewBuilder.build(state, "ari", "bex")
        assertEquals(FusionTrustLevel.HOSTILE, npcView.trustLevel)
        assertEquals(FusionAffinityLevel.CLOSE, npcView.affinityLevel)

        val unknown = FusionRelationshipViewBuilder.build(state, "bex", "ari")
        assertEquals(FusionTrustLevel.UNKNOWN, unknown.trustLevel)
        assertEquals(FusionAffinityLevel.UNKNOWN, unknown.affinityLevel)
        assertEquals(2, state.relationships.size)
    }


    @Test
    fun worldTickAdvancesTimeNeedsAndRecordsOneAtomicEvent() {
        val state = FusionCampaignState(
            campaignId = "world-tick",
            revision = 4,
            world = com.druk.lmplayground.data.WorldState(currentTime = "08:00", currentLocationId = "square"),
            locations = listOf(LocationState("square", "Town square")),
            npcs = listOf(
                NpcState("ari", "Ari", needs = mapOf("hunger" to 20, "thirst" to 95), currentLocationId = "square"),
                NpcState("dead", "Dax", needs = mapOf("hunger" to 50), status = "dead"),
            ),
        )
        val result = FusionWorldTickResolver.advance(
            state, elapsedTicks = 2, newWorldTime = "10:00",
            deltaPerNeedPerTick = mapOf("hunger" to 5, "thirst" to 4),
            timestamp = 777L,
        ) as FusionCampaignApplyResult.Applied
        assertEquals(5, result.state.revision)
        assertEquals("10:00", result.state.world.currentTime)
        assertEquals(30, result.state.npcs.first { it.id == "ari" }.needs["hunger"])
        assertEquals(100, result.state.npcs.first { it.id == "ari" }.needs["thirst"])
        assertEquals(50, result.state.npcs.first { it.id == "dead" }.needs["hunger"])
        assertEquals("world_time_advanced", result.state.events.single().type)
        assertEquals(777L, result.state.events.single().timestamp)
        assertEquals("08:00", state.world.currentTime)
        assertTrue(state.events.isEmpty())
    }

    @Test
    fun worldTickRejectsInvalidInputsWithoutChangingCampaign() {
        val state = FusionCampaignState(campaignId = "invalid-tick", revision = 2)
        assertTrue(FusionWorldTickResolver.advance(state, 0, "09:00", emptyMap()) is FusionCampaignApplyResult.Rejected)
        assertTrue(FusionWorldTickResolver.advance(state, 1, " ", emptyMap()) is FusionCampaignApplyResult.Rejected)
        assertTrue(FusionWorldTickResolver.advance(state, 1, "09:00", mapOf("" to 1)) is FusionCampaignApplyResult.Rejected)
        assertEquals(2, state.revision)
        assertTrue(state.events.isEmpty())
    }


    @Test
    fun npcRoutinePlannerSelectsCurrentActivityIncludingAcrossMidnight() {
        val state = FusionCampaignState(
            campaignId = "daily-routine",
            revision = 3,
            world = com.druk.lmplayground.data.WorldState(currentTime = "23:30"),
            locations = listOf(LocationState("home", "Home"), LocationState("inn", "Inn")),
            npcs = listOf(
                NpcState(
                    "ari", "Ari", currentLocationId = "home",
                    dailyRoutine = listOf(
                        NpcRoutineEntry(8 * 60, 60, "Open the shop", "inn"),
                        NpcRoutineEntry(23 * 60, 120, "Sleep", "home"),
                    ),
                ),
                NpcState("dead", "Dax", status = "dead",
                    dailyRoutine = listOf(NpcRoutineEntry(23 * 60, 120, "Sleep"))),
            ),
        )
        val active = FusionNpcRoutinePlanner.activeAt(state)
        assertEquals(1, active.size)
        assertEquals("ari", active.single().npcId)
        assertEquals("Sleep", active.single().activity)
        assertEquals("home", active.single().scheduledLocationId)
        assertEquals(3, active.single().baseRevision)
        assertTrue(state.events.isEmpty())
    }

    @Test
    fun npcRoutineDataRoundTripsAndRejectsInvalidSchedule() {
        val state = FusionCampaignState(
            campaignId = "routine-codec",
            locations = listOf(LocationState("home", "Home")),
            npcs = listOf(NpcState("ari", "Ari",
                dailyRoutine = listOf(NpcRoutineEntry(420, 90, "Prepare breakfast", "home")))),
        )
        val decoded = FusionCampaignCodec.decode(FusionCampaignCodec.encode(state))
        assertEquals(state.npcs.single().dailyRoutine, decoded.npcs.single().dailyRoutine)
        val invalid = state.copy(npcs = listOf(NpcState("ari", "Ari",
            dailyRoutine = listOf(NpcRoutineEntry(1440, 0, " " , "missing")))))
        assertTrue(invalid.validate().isNotEmpty())
    }


    @Test
    fun routineTravelProposalMovesNpcOneConnectedStepOnly() {
        val state = FusionCampaignState(
            campaignId = "routine-travel",
            revision = 8,
            world = com.druk.lmplayground.data.WorldState(currentTime = "08:00"),
            locations = listOf(
                LocationState("home", "Home", connectedLocationIds = listOf("street")),
                LocationState("street", "Street", connectedLocationIds = listOf("home", "market")),
                LocationState("market", "Market", connectedLocationIds = listOf("street")),
            ),
            npcs = listOf(NpcState("ari", "Ari", currentLocationId = "home",
                dailyRoutine = listOf(NpcRoutineEntry(7 * 60, 180, "Open the market", "market")))),
        )
        val proposal = FusionNpcRoutineTravelResolver.proposalsAt(state, 8 * 60).single()
        assertEquals(listOf("home", "street", "market"), proposal.route)
        assertEquals(7 * 60, proposal.startMinute)
        val result = FusionNpcRoutineTravelResolver.approveOneStep(state, proposal, 8 * 60, 999L)
            as FusionCampaignApplyResult.Applied
        assertEquals("street", result.state.npcs.single().currentLocationId)
        assertEquals("home", state.npcs.single().currentLocationId)
        assertEquals("npc_travelled", result.state.events.single().type)
        assertEquals(999L, result.state.events.single().timestamp)
    }

    @Test
    fun routineTravelRejectsStaleProposalAndUnreachableRoutineDestination() {
        val state = FusionCampaignState(
            campaignId = "routine-travel-validation",
            revision = 2,
            world = com.druk.lmplayground.data.WorldState(currentTime = "08:00"),
            locations = listOf(
                LocationState("home", "Home", connectedLocationIds = listOf("street")),
                LocationState("street", "Street", connectedLocationIds = listOf("home")),
                LocationState("island", "Island"),
            ),
            npcs = listOf(NpcState("ari", "Ari", currentLocationId = "home",
                dailyRoutine = listOf(NpcRoutineEntry(7 * 60, 180, "Visit island", "island")))),
        )
        assertTrue(FusionNpcRoutineTravelResolver.proposalsAt(state, 8 * 60).isEmpty())
        val reachableState = state.copy(
            locations = state.locations.map { if (it.id == "home") it.copy(connectedLocationIds = listOf("street", "island")) else it },
        )
        val proposal = FusionNpcRoutineTravelResolver.proposalsAt(reachableState, 8 * 60).single()
        val stale = FusionNpcRoutineTravelResolver.approveOneStep(reachableState.copy(revision = 3), proposal, 8 * 60)
        assertTrue(stale is FusionCampaignApplyResult.Rejected)
        assertEquals("home", reachableState.npcs.single().currentLocationId)
    }


    @Test
    fun multiAgentRpgPlanAssignsIndependentSpecialistsAndThenNarrator() {
        val agents = listOf(
            FusionAgentDescriptor("local-world", "World model", setOf(FusionAgentRole.WORLD_BUILDER), setOf(FusionAgentCapability.REASONING), true, maxContextTokens = 8192),
            FusionAgentDescriptor("local-npc", "NPC model", setOf(FusionAgentRole.NPC_SIMULATOR), setOf(FusionAgentCapability.STRUCTURED_OUTPUT), true, maxContextTokens = 8192),
            FusionAgentDescriptor("local-writer", "Writer", setOf(FusionAgentRole.NARRATOR), setOf(FusionAgentCapability.CREATIVE_WRITING, FusionAgentCapability.LONG_CONTEXT), true, maxContextTokens = 8192),
            FusionAgentDescriptor("local-review", "Reviewer", setOf(FusionAgentRole.REVIEWER), setOf(FusionAgentCapability.REASONING), true, maxContextTokens = 8192),
        )
        val plan = FusionAgentPlanner.plan(FusionWorkKind.TEXT_RPG_TURN, agents, estimatedContextTokens = 4096)
        assertTrue(plan.validate().isEmpty())
        val world = plan.tasks.single { it.task.id == "world_facts" }
        val npc = plan.tasks.single { it.task.id == "npc_intentions" }
        val scene = plan.tasks.single { it.task.id == "scene" }
        assertTrue(world.canRunInParallel)
        assertTrue(npc.canRunInParallel)
        assertEquals(listOf("world_facts", "npc_intentions"), scene.task.dependsOn)
        assertEquals("local-writer", scene.selectedAgentId)
        assertEquals("local-review", plan.tasks.single { it.task.id == "continuity_review" }.selectedAgentId)
        assertTrue(plan.warnings.isEmpty())
    }

    @Test
    fun multiAgentPlannerPrefersLocalAndDoesNotSelectRemoteUnlessAllowed() {
        val agents = listOf(
            FusionAgentDescriptor("remote", "Remote", setOf(FusionAgentRole.CODE_GENERATOR), setOf(FusionAgentCapability.CODE_GENERATION), false),
            FusionAgentDescriptor("local", "Local", setOf(FusionAgentRole.CODE_GENERATOR), setOf(FusionAgentCapability.CODE_GENERATION), true),
        )
        val localPlan = FusionAgentPlanner.plan(FusionWorkKind.GAME_CODE_GENERATION, agents)
        assertEquals("local", localPlan.tasks.single { it.task.id == "implementation" }.selectedAgentId)
        val remoteOnlyPlan = FusionAgentPlanner.plan(FusionWorkKind.GAME_CODE_GENERATION, listOf(agents.first()))
        assertEquals(null, remoteOnlyPlan.tasks.single { it.task.id == "implementation" }.selectedAgentId)
        assertTrue(remoteOnlyPlan.warnings.isNotEmpty())
        val remoteAllowed = FusionAgentPlanner.plan(FusionWorkKind.GAME_CODE_GENERATION, listOf(agents.first()), allowRemote = true)
        assertEquals("remote", remoteAllowed.tasks.single { it.task.id == "implementation" }.selectedAgentId)
    }


    @Test
    fun agentExecutorRunsPrerequisitesBeforeNarrationAndReturnsOutputs() = runBlocking {
        val agents = listOf(
            FusionAgentDescriptor("world", "World", setOf(FusionAgentRole.WORLD_BUILDER), setOf(FusionAgentCapability.REASONING), true),
            FusionAgentDescriptor("npc", "NPC", setOf(FusionAgentRole.NPC_SIMULATOR), setOf(FusionAgentCapability.STRUCTURED_OUTPUT), true),
            FusionAgentDescriptor("writer", "Writer", setOf(FusionAgentRole.NARRATOR), setOf(FusionAgentCapability.CREATIVE_WRITING, FusionAgentCapability.LONG_CONTEXT), true),
            FusionAgentDescriptor("review", "Review", setOf(FusionAgentRole.REVIEWER), setOf(FusionAgentCapability.REASONING), true),
        )
        val plan = FusionAgentPlanner.plan(FusionWorkKind.TEXT_RPG_TURN, agents)
        val calls = mutableListOf<String>()
        val result = FusionAgentExecutor.execute(plan, agents, FusionAgentRunner { agent, task, outputs ->
            calls += task.id
            if (task.id == "scene") {
                check("world_facts" in outputs && "npc_intentions" in outputs)
            }
            task.id + " output"
        })
        assertTrue(result.isSuccessful)
        assertEquals(4, result.taskResults.size)
        assertEquals("scene output", result.outputs["scene"])
        assertTrue(calls.indexOf("scene") > calls.indexOf("world_facts"))
        assertTrue(calls.indexOf("scene") > calls.indexOf("npc_intentions"))
        assertTrue(calls.indexOf("continuity_review") > calls.indexOf("scene"))
    }

    @Test
    fun agentExecutorSkipsDependentTasksAfterFailure() = runBlocking {
        val agents = listOf(
            FusionAgentDescriptor("world", "World", setOf(FusionAgentRole.WORLD_BUILDER), setOf(FusionAgentCapability.REASONING), true),
            FusionAgentDescriptor("npc", "NPC", setOf(FusionAgentRole.NPC_SIMULATOR), setOf(FusionAgentCapability.STRUCTURED_OUTPUT), true),
            FusionAgentDescriptor("writer", "Writer", setOf(FusionAgentRole.NARRATOR), setOf(FusionAgentCapability.CREATIVE_WRITING, FusionAgentCapability.LONG_CONTEXT), true),
            FusionAgentDescriptor("review", "Review", setOf(FusionAgentRole.REVIEWER), setOf(FusionAgentCapability.REASONING), true),
        )
        val plan = FusionAgentPlanner.plan(FusionWorkKind.TEXT_RPG_TURN, agents)
        val result = FusionAgentExecutor.execute(plan, agents, FusionAgentRunner { _, task, _ ->
            if (task.id == "world_facts") error("provider unavailable")
            task.id
        })
        assertFalse(result.isSuccessful)
        assertEquals(FusionAgentTaskStatus.FAILED, result.taskResults.single { it.taskId == "world_facts" }.status)
        assertEquals(FusionAgentTaskStatus.SKIPPED, result.taskResults.single { it.taskId == "scene" }.status)
        assertEquals(FusionAgentTaskStatus.SKIPPED, result.taskResults.single { it.taskId == "continuity_review" }.status)
        assertEquals(FusionAgentTaskStatus.COMPLETED, result.taskResults.single { it.taskId == "npc_intentions" }.status)
    }


}
