# FUSION RPG — Development Plan

This document tracks the planned RPG-focused extension of Local LLM. The existing general-purpose chat experience must remain intact.

## Product goal

Add an optional, self-contained RPG workspace for long-running text adventures powered by the models the app already supports (on-device GGUF and configured OpenAI-compatible remote servers).

The first target is a reliable text-RPG experience on Android. A universal video-game creation workspace is a later, separate phase; it must not be represented as available until implemented and tested.

## Non-negotiable design principles

- **Offline-first:** RPG state is stored locally. No cloud account or paid API is required for local models.
- **Separate campaigns:** each campaign owns its own world, timeline, player character, NPCs, relationships, quests, inventory, and notes.
- **Player agency:** the game master never invents the player's actions, dialogue, decisions, or internal thoughts.
- **Inspectable state:** important world facts are structured data, not only hidden in a long chat transcript.
- **User control:** export, import, edit, and delete campaign data. Never silently overwrite a save.
- **Backward compatibility:** existing chat sessions and model settings continue working.
- **Honest model limits:** memory retrieval and summaries can help continuity, but cannot guarantee perfect recall or autonomous world simulation between turns.

## Phased implementation

### Phase 1 — RPG campaign foundation
- Add an RPG campaign type without changing ordinary chat sessions.
- Define versioned campaign state: setting, rules, player character, NPCs, factions, locations, quests, inventory, relationships, event log, and current time.
- Add campaign export/import with schema version and validation.
- Add a campaign-specific system prompt and turn format.
- Add a compact state summary to model context while respecting the selected model's context window.
- Add unit tests for serialization, migration, isolation between campaigns, and prompt construction.

### Phase 2 — Continuity and world simulation
- Add explicit memory entries with provenance and timestamps.
- Add NPC records (identity, traits, goals, knowledge, relationships, current status).
- Add a world-event log and controlled time advancement.
- Add a player-visible save/state screen and manual correction tools.
- Add tests that prove one campaign cannot read or mutate another campaign's data.

### Phase 3 — RPG creation studio
- Add a guided campaign creator inspired by FUSION's step-by-step workflow.
- Ask one configuration step at a time; allow free-text answers and revisions.
- Detect conflicting settings and ask before resolving them.
- Generate a campaign configuration and starting state only after user confirmation.

### Phase 4 — Game development assistant (separate module)
- Explore a project workspace for source files, code generation, diffs, and test results.
- Require explicit approval before applying file changes or running commands.
- Use isolated workspaces, backups, and rollback.
- Never execute generated code with unrestricted access to personal files, credentials, or the network.
- Treat actual game-engine export/build support as a separate milestone with platform-specific tests.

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
- [ ] Inspect current session persistence, prompt assembly, navigation, and test architecture.
- [ ] Implement Phase 1 in small, tested changes.
