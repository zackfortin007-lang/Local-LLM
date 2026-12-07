# FUSION RPG — Development Plan

This document tracks the planned RPG-focused extension of Local LLM. The existing general-purpose chat experience must remain intact.

## Product goal

Add an optional, self-contained RPG workspace for long-running text adventures powered by the models the app already supports (on-device GGUF and configured OpenAI-compatible remote servers).

The first target is a reliable text-RPG experience on Android. A universal video-game creation workspace is a later, separate phase; it must not be represented as available until implemented and tested.

## Agent execution foundation

- [x] Execute a reviewed specialist plan in dependency order, with a configurable concurrency ceiling (1–8).
- [x] Run independent tasks concurrently, then pass their completed outputs to dependent tasks.
- [x] Capture per-task success/failure and skip downstream work when a prerequisite fails.
- [x] Keep provider invocation behind an injected runner interface; no model is silently loaded and no remote provider is enabled implicitly.
- [x] Add a GenerationBackend adapter that creates an isolated session through an injected provider factory, streams the specialist response, and always destroys the session.
- [ ] Wire the adapter to the app's real local llama.cpp / LiteRT model lifecycle and explicitly configured OpenAI-compatible remote server configurations.
- [x] Add a conservative invocation semaphore (default one concurrent model call; configurable 1–8).
- [ ] Add user controls for model-to-role assignments, context limits, and phone resource-aware concurrency.
- [ ] Connect agent execution only to explicit FUSION/RPG and game-development actions, never ordinary chat.

## General chat remains a first-class feature

- [x] Keep the existing Local LLM application and ordinary assistant conversations as the default experience.
- [x] Add an independent per-conversation mode marker: GENERAL (default for old and new chats) or FUSION.
- [x] Persist the selected mode in the existing generic conversation metadata, without a Room schema migration and without overwriting web-link or campaign metadata.
- [x] Expose a mode switch in the conversation UI; opening another chat restores that chat's own mode.
- [x] Gate the campaign context preamble behind the current conversation's FUSION mode; switching to GENERAL removes it from the active model session, and switching back restores it from that chat's saved campaign.
- [ ] Add UI and integration tests for switching modes, opening old chats, starting new chats, and verifying that campaign context never leaks into GENERAL conversations.

## Non-negotiable design principles

- **Offline-first:** RPG state is stored locally. No cloud account or paid API is required for local models.
- **Separate campaigns:** each campaign owns its own world, timeline, player character, NPCs, relationships, quests, inventory, and notes.
- **Player agency:** the game master never invents the player's actions, dialogue, decisions, or internal thoughts.
- **Inspectable state:** important world facts are structured data, not only hidden in a long chat transcript.
- **User control:** export, import, edit, and delete campaign data. Never silently overwrite a save.
- **Backward compatibility:** existing chat sessions and model settings continue working.
- **Honest model limits:** memory retrieval and summaries can help continuity, but cannot guarantee perfect recall or autonomous world simulation between turns.


### Multi-model agent architecture — foundational planning added

FUSION is intended to be an AI game-production workspace, not only a text-RPG narrator. It must be able to create worlds and rules, run long-form text RPGs, and later build and test playable game projects.

- [x] Add a provider-independent specialist workflow planner for text-RPG turns, world creation, system design, code generation, and test/repair workflows.
- [x] Represent specialist roles (world builder, NPC simulator, narrator, rules engineer, code generator, test engineer, reviewer and coordinator), model capabilities, context limits, task dependencies, parallelizable work, and alternative agent assignments.
- [x] Prefer local models and exclude remote models unless remote use is explicitly enabled.
- [ ] Connect the planner to the app's actual model/provider registry and implement a bounded concurrent executor with cancellation, timeouts, per-agent context budgets, and clear failure handling.
- [ ] Add user-visible controls for choosing models per role, local-only mode, maximum parallel models, and whether remote providers may receive campaign/project data.
- [ ] Add structured hand-off contracts between agents; validate every structured result and never treat generated prose as canonical campaign state or trusted code.
- [ ] Add review gates, diff previews, backups, test execution, and rollback before generated game code can modify a project.
- [ ] Build the guided RPG creator as its own faithful 14-step workflow, separate from in-game simulation; preserve explicit choices, approvals, conflict checks, and creator progress.
- [ ] Build a game workspace that can create, inspect, modify, test, and repair text RPGs first, then expand to other game genres and engines.

**Important:** the current planner only creates a task plan and selects compatible configured agent descriptors. It does not yet invoke multiple models or run tasks concurrently. Actual parallel execution is a later integration milestone and must be verified against the providers supported by the app.

## Phased implementation

### Phase 1 — RPG campaign foundation
- Add an RPG campaign type without changing ordinary chat sessions.
- [x] Define versioned campaign state: setting, rules, player character, NPCs, factions, locations, quests, inventory, relationships, event log, and current time.
- [x] Add per-NPC known-fact storage so character knowledge can be separated from global world facts.
- [x] Add a bounded, read-only campaign context projection prioritizing world, player, active quests, NPCs, recent events, and inventory.
- Add campaign export/import with schema version and validation.
- Add a campaign-specific system prompt and turn format.
- Add a compact state summary to model context while respecting the selected model's context window.
- Add automated tests for serialization, migration, isolation between campaigns, and prompt construction.
- Treat every model response as a proposal: validate state changes against the canonical save before applying them.
- Keep player-controlled facts separate from GM narration and inferred details.
- Make saves recoverable: versioned export, validation report, explicit restore preview, and no silent overwrite.
- Build a context packer that prioritizes current scene, player state, nearby NPC knowledge, active objectives, and recent events; report what was omitted.
- [x] Add typed reducer transitions for player movement, NPC movement, and location discovery with validation and event-friendly composition.
- Add deterministic rules for time, travel/pathfinding, resources, combat, skill checks, and progression so the model cannot silently change mechanics.

### Phase 2 — Continuity and world simulation
- Add explicit memory entries with provenance, confidence, timestamps, and visibility (player-known / NPC-known / GM-only).
- Give every NPC a persistent identity, personality, needs, goals, skills, knowledge boundaries, memories, relationships, location, and status.
- [x] Persist optional daily routine entries per NPC and deterministically select the active authored activity from world time, including routines spanning midnight; selection is read-only.
- [x] Convert active routine destinations into reachable, revision-checked travel proposals; approval advances a living NPC by one connected edge and records the travel event.
- [x] Add a deterministic NPC intention planner that prioritizes urgent personal needs, otherwise selects that NPC's first goal, and exposes only its own memories and known facts. Suggestions only; no action execution.
- [x] Convert intentions into deterministic, typed, reviewable action proposals carrying campaign revision, NPC identity, motive, location, personality, and private knowledge. Proposal generation does not mutate the save; stale revisions can be detected by the existing reducer.
- Simulate NPC decisions from their own knowledge and goals; never let an NPC know facts they did not learn.
- [x] Add validated player/NPC location transitions and explicit location discovery; movement rejects unknown destinations and dead NPCs.
- [x] Store directed connections between locations and validate that every edge points to a distinct existing location.
- [x] Add deterministic shortest-route search and one-edge-at-a-time player/NPC travel; each arrival is persisted as an event and NPC travel is added to that NPC's memories.
- [x] Add an explicit quest objective transition to the typed reducer, rejecting inactive quests, unknown objectives, and duplicate completion.
- [x] Add deterministic encounter detection for co-located living NPCs and the player; recording an encounter is explicit, revision-checked, and adds an event plus participant NPC memories.
- [x] Add player-confirmed social interaction outcomes with bounded trust/affinity changes, directed persistent relationship records, NPC memories, and an auditable event; no relationship change is inferred from unconfirmed dialogue.
- [x] Add player-confirmed quest objective completion with exact-objective validation, event history, and automatic quest completion only after all objectives are marked complete.
- [x] Add deterministic NPC destination proposals from personal needs/goals, selecting the nearest reachable matching location; proposals are read-only and approval advances only one validated edge.
- [x] Support confirmed social interactions between two co-located NPCs, updating both directed relationship records, both NPC memories, and a world event.
- [x] Derive readable trust and affinity dispositions without changing canonical relationship values.
- [ ] Expand action outcomes to autonomous NPC scheduling, obstacles, travel time, resource costs, encounter dialogue/consequences, and richer quest triggers; travel remains explicitly approved one-edge movement and encounters are recorded, not narrated or simulated.
- [x] Add a deterministic, explicitly triggered NPC needs tick with bounded elapsed time, per-need deltas, 0–100 normalization, and no background-work claim.
- [x] Add an atomic, explicitly invoked world tick that advances campaign time, updates configured needs for living NPCs, and records one auditable event; no background simulation is implied.
- Track causal links between events, quests, factions, and character relationships.
- Add a player-visible save/state screen, timeline, NPC dossiers, and manual correction tools.
- Add tests for campaign isolation, knowledge boundaries, deterministic rule resolution, save recovery, and long-session context compaction.

### Phase 3 — RPG creation studio
- Implement the supplied FUSION 14-step creator faithfully: Univers, Inspirations, Ton et contenu, Difficulté et mort, Temps du monde, Création du perso, Race et origine, Passé et début, Stats et ressources, Pouvoirs, Progression et Laptop, Entourage et monde vivant, Format d'un tour, Interdits.
- Ask one step at a time; support the pack's option lists, free text, multiple selections, revisions, and confirmation gates.
- Never silently choose defaults or resolve conflicting choices; show the response sheet at the required checkpoints.
- Assemble only confirmed modules, including the pack's fixed modules, and preserve the chosen response/delivery settings.
- Add golden tests from the supplied pack's examples and verify that the generated prompt contains exactly the selected modules.

### Phase 4 — Game development assistant (separate module)
- Explore a project workspace for source files, code generation, diffs, and test results.
- Require explicit approval before applying file changes or running commands.
- Use isolated workspaces, backups, and rollback.
- Never execute generated code with unrestricted access to personal files, credentials, or the network.
- Treat actual game-engine export/build support as a separate milestone with platform-specific tests.

## Excellence gates (definition of done)

A feature is not complete because a model can produce convincing prose. It is complete only when:
- State changes are typed, validated, attributable to a turn/event, and reversible where practical.
- The model cannot directly overwrite canonical facts without passing validation and conflict checks.
- Campaign data is isolated; exports can be round-tripped; corrupt or unknown versions fail safely.
- NPC knowledge is scoped per character and tested against information leaks.
- The context builder is token-budget-aware and prioritizes relevance over transcript length.
- Long campaigns remain usable through summaries linked to the underlying event history, not by deleting history.
- The UI makes it possible to inspect and correct important facts without editing raw JSON.
- Offline/local models remain first-class; remote models are optional.
- Performance and storage limits are measured on the target phone, not assumed from desktop hardware.

## Engineering workflow

1. Preserve the upstream app and keep all work on a feature branch.
2. Inspect the current data model, repositories, navigation, and test setup before implementation.
3. Make small, reviewable commits.
4. Run the repository's existing checks and add focused tests for each new behavior.
5. Build a debug APK in CI before recommending installation.
6. Do not merge into `main` or publish a release until the owner reviews and approves the changes.

## Current status

- [x] Create a dedicated feature branch: `feature/fusion-rpg-foundation`.
- [x] Record the product scope and implementation phases.
- [x] Inspect session persistence, metadata storage, memory support, and test architecture.
- [x] Add the first versioned campaign-state model and codec (world, player, NPCs, factions, locations, quests, inventory, relationships, event history).
- [x] Add campaign metadata accessors without changing the Room schema or disturbing existing web-link metadata.
- [x] Add Android tests for state round-tripping, validation, schema rejection, and metadata isolation.
- [x] Add a first campaign editor entry point in the conversation UI.
- [x] Add basic campaign editing for world, player, NPC, quest, and inventory creation.
- [ ] Expand the editor into full inspect/edit screens for NPC knowledge, relationships, factions, locations, objectives, and event history.
- [x] Inject the active campaign context into the session-scoped system preamble and rebuild the active generation session when the state changes.
- [x] Add a typed deterministic reducer for world time, NPCs, quests, player resources, inventory, and event history.
- [x] Reject stale proposals using campaign revisions; reject impossible inventory changes, invalid resources, duplicate events, and malformed entities.
- [x] Add focused tests for NPC needs progression, per-NPC isolation, dead-NPC exclusion, and invalid elapsed time (tests added; execution still pending).
- [x] Add tests for need priority, goal fallback, deterministic tie-breaking, and NPC-private knowledge in planned decisions (tests added; execution still pending).
- [x] Add a player-facing NPC action review dialog with explicit approve/ignore controls and an audit trail of started actions.
- [x] Add explicit player-confirmed action completion: resolve the matching need, append NPC memory and a completion event, reject duplicate completions, and never claim an outcome before player confirmation.
- [ ] Add UI tests for campaign creation, editing, detaching, and session isolation.
- [ ] Run CI build and Android tests; no APK is ready until these pass.


## Conversation-mode correctness

- [x] Restore the selected mode into a local value before rebuilding the FUSION prompt, avoiding LiveData.postValue timing races when switching between chats.
- [ ] Add an automated regression test for switching between GENERAL and FUSION sessions and confirming no campaign prompt leaks into GENERAL.


## Existing inference engines — integration findings

- [x] Confirmed the app's shared `GenerationBackend` abstraction is used by llama.cpp, LiteRT-LM and OpenAI-compatible remote sessions.
- [x] Added a provider-neutral runner adapter around that contract, with isolated-session factory injection and deterministic cleanup.
- [x] Confirmed LiteRT-LM currently owns a persistent engine/conversation and its backend `destroy()` is intentionally a no-op; do not share one LiteRT conversation between specialist agents.
- [ ] Add a dedicated FUSION model-session factory that serializes engine lifecycle changes with the existing model lifecycle mutex and never unloads the user's active general-chat model.
- [ ] Build role-specific session pools only where memory permits; otherwise reuse one loaded model sequentially with a fresh isolated conversation per role.
- [ ] Add cancellation, per-task timeout, output-size/token budgets, and explicit UI consent before remote data leaves the device.
- [ ] Run Android unit/instrumentation tests and a device smoke test before marking provider integration complete.



## Isolated provider session contract

- [x] Add an explicit capability contract for models that guarantee independent FUSION sessions.
- [x] Implement the contract for llama.cpp using a fresh native session per specialist task.
- [x] Implement the contract for OpenAI-compatible remote models, with remote use denied by default and an explicit opt-in gate.
- [x] Add conservative specialist generation settings and validation for context, sampling, and thinking budgets.
- [x] Add JVM tests for remote consent, blank prompts, and unsafe settings.
- [x] Keep LiteRT-LM out of the isolated-provider contract: its current backend shares one mutable engine conversation and cannot safely provide parallel isolated sessions.
- [ ] Connect this factory to explicit FUSION UI actions and the ViewModel's model lifecycle lock; never borrow or unload the general-chat model without a dedicated lifecycle lease.
- [ ] Add real llama.cpp multi-session memory budgeting, cancellation/timeout limits, and on-device validation.
- [ ] Implement a LiteRT-specific isolated engine lifecycle (or keep it unsupported for concurrent specialists).



## Model lifecycle lease safety

- [x] Add a lease-based session factory contract so a provider can hold model-lifecycle ownership for the complete specialist invocation.
- [x] Update the GenerationBackend runner to close the lease in a `finally` block after generation, including error paths.
- [x] Preserve the simple injected-backend factory for isolated providers that do not borrow app-owned model handles.
- [x] Implement ViewModel lease acquisition using `modelLifecycleMutex.lock()`, reject acquisition while chat generation or benchmark work is active, and release only when the lease closes.
- [ ] Keep lease acquisition restricted to loaded models implementing `FusionIsolatedSessionProvider`; LiteRT remains unsupported until it can create a genuinely separate engine/conversation.
- [ ] Add tests proving a model reload waits for an active lease, failed generation still releases it, and normal conversation history is unchanged.
- [ ] Run JVM tests, Android compilation, and a device smoke test.



## FUSION workflow launch path

- [x] Add a ViewModel entry point for explicit specialist workflows in FUSION conversations.
- [x] Attach the user's actual request to each planned specialist task.
- [x] Execute one specialist at a time on the active isolated-session-capable model.
- [x] Surface task outputs and partial failures in the conversation UI without writing into normal chat history or mutating campaign state.
- [x] Prevent ordinary chat sends while a specialist workflow is active.
- [x] Add a workflow-type selector and request dialog in the FUSION toolbar.
- [ ] Add cancellation/progress reporting per specialist task and persist workflow history separately from ordinary chat.
- [ ] Validate the UI and ViewModel changes with JVM tests, Android compilation, and a device run.

