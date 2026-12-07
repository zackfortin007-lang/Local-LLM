package com.druk.lmplayground.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.coroutineScope

/**
 * Model-agnostic planning layer for FUSION's specialist agents.
 * Plans work only: it does not call providers or pretend models have run.
 */
enum class FusionAgentRole {
    COORDINATOR, GAME_DESIGNER, WORLD_BUILDER, NARRATOR, NPC_SIMULATOR,
    RULES_ENGINEER, CODE_GENERATOR, TEST_ENGINEER, REVIEWER,
}

enum class FusionAgentCapability {
    REASONING, CREATIVE_WRITING, STRUCTURED_OUTPUT, CODE_GENERATION,
    CODE_REVIEW, LONG_CONTEXT, FAST_RESPONSE,
}

data class FusionAgentDescriptor(
    val id: String,
    val displayName: String,
    val supportedRoles: Set<FusionAgentRole>,
    val capabilities: Set<FusionAgentCapability>,
    val isLocal: Boolean,
    val isAvailable: Boolean = true,
    val maxContextTokens: Int = 0,
)

enum class FusionWorkKind {
    TEXT_RPG_TURN, RPG_WORLD_CREATION, RPG_SYSTEM_DESIGN,
    GAME_CODE_GENERATION, GAME_TEST_AND_REPAIR,
}

data class FusionAgentTask(
    val id: String,
    val role: FusionAgentRole,
    val instruction: String,
    val dependsOn: List<String> = emptyList(),
    val preferredCapabilities: Set<FusionAgentCapability> = emptySet(),
    val estimatedContextTokens: Int = 0,
    val allowRemote: Boolean = false,
)

data class FusionPlannedAgentTask(
    val task: FusionAgentTask,
    val selectedAgentId: String?,
    val alternatives: List<String>,
    val canRunInParallel: Boolean,
    val unavailableReason: String? = null,
)

data class FusionAgentPlan(
    val workKind: FusionWorkKind,
    val tasks: List<FusionPlannedAgentTask>,
    val maxParallelTasks: Int,
    val warnings: List<String>,
) {
    fun validate(): List<String> = buildList {
        val ids = tasks.map { it.task.id }
        if ( ids.any { it.isBlank() } || ids.distinct().size != ids.size) add("Task IDs must be nonblank and unique")
        val known = ids.toSet()
        tasks.forEach { item ->
            if (item.task.dependsOn.any { it !in known }) add("Task " + item.task.id + " depends on an unknown task")
            if (item.task.dependsOn.contains(item.task.id)) add("Task " + item.task.id + " cannot depend on itself")
        }
        if (maxParallelTasks !in 1..8) add("Parallel task limit must be between 1 and 8")
    }
}

/** Independent tasks can run concurrently; dependent tasks wait for prerequisites. */
object FusionAgentPlanner {
    fun plan(
        workKind: FusionWorkKind,
        agents: List<FusionAgentDescriptor>,
        allowRemote: Boolean = false,
        maxParallelTasks: Int = 3,
        estimatedContextTokens: Int = 0,
    ): FusionAgentPlan {
        require(maxParallelTasks in 1..8) { "Parallel task limit must be between 1 and 8" }
        require(estimatedContextTokens >= 0) { "Context estimate cannot be negative" }
        val tasks = tasksFor(workKind, allowRemote, estimatedContextTokens)
        val warnings = mutableListOf<String>()
        val planned = tasks.map { task ->
            val eligible = agents.filter { agent ->
                agent.isAvailable && task.role in agent.supportedRoles &&
                    (allowRemote || agent.isLocal) &&
                    (task.estimatedContextTokens == 0 || agent.maxContextTokens == 0 ||
                        agent.maxContextTokens >= task.estimatedContextTokens)
            }.sortedWith(
                compareByDescending<FusionAgentDescriptor> { agent ->
                    task.preferredCapabilities.count { it in agent.capabilities }
                }.thenByDescending { it.isLocal }.thenBy { it.id },
            )
            val chosen = eligible.firstOrNull()
            if (chosen == null) warnings += "No compatible configured model for task " + task.id + " (" + task.role + ")"
            FusionPlannedAgentTask(
                task, chosen?.id, eligible.drop(1).map { it.id },
                task.dependsOn.isEmpty(),
                if (chosen == null) "No compatible configured model is available" else null,
            )
        }
        return FusionAgentPlan(workKind, planned, maxParallelTasks, warnings).also {
            require(it.validate().isEmpty()) { it.validate().joinToString("; ") }
        }
    }

    private fun tasksFor(kind: FusionWorkKind, allowRemote: Boolean, context: Int): List<FusionAgentTask> {
        fun task(
            id: String, role: FusionAgentRole, instruction: String,
            dependsOn: List<String> = emptyList(),
            capabilities: Set<FusionAgentCapability> = setOf(FusionAgentCapability.REASONING, FusionAgentCapability.STRUCTURED_OUTPUT),
        ) = FusionAgentTask(id, role, instruction, dependsOn, capabilities, context, allowRemote)
        return when (kind) {
            FusionWorkKind.TEXT_RPG_TURN -> listOf(
                task("world_facts", FusionAgentRole.WORLD_BUILDER, "Retrieve canonical world facts."),
                task("npc_intentions", FusionAgentRole.NPC_SIMULATOR, "Propose individual NPC intentions from needs, goals, memories, routines and knowledge boundaries."),
                task("scene", FusionAgentRole.NARRATOR, "Compose scene and dialogue without choosing actions or thoughts for the player.", listOf("world_facts", "npc_intentions"), setOf(FusionAgentCapability.CREATIVE_WRITING, FusionAgentCapability.LONG_CONTEXT)),
                task("continuity_review", FusionAgentRole.REVIEWER, "Check canonical state, rules, NPC knowledge and player agency.", listOf("scene")),
            )
            FusionWorkKind.RPG_WORLD_CREATION -> listOf(
                task("world_concept", FusionAgentRole.WORLD_BUILDER, "Design setting, geography, history, cultures and factions."),
                task("gameplay_rules", FusionAgentRole.RULES_ENGINEER, "Design consistent deterministic rules, resources, skills and progression."),
                task("npc_cast", FusionAgentRole.NPC_SIMULATOR, "Create distinct NPC identities, goals, needs, routines and relationships."),
                task("world_package", FusionAgentRole.COORDINATOR, "Integrate and validate the world package.", listOf("world_concept", "gameplay_rules", "npc_cast")),
            )
            FusionWorkKind.RPG_SYSTEM_DESIGN -> listOf(
                task("requirements", FusionAgentRole.GAME_DESIGNER, "Turn the request into explicit gameplay requirements."),
                task("rules", FusionAgentRole.RULES_ENGINEER, "Specify deterministic mechanics and state transitions.", listOf("requirements")),
                task("design_review", FusionAgentRole.REVIEWER, "Find contradictions, exploits and missing edge cases.", listOf("rules")),
            )
            FusionWorkKind.GAME_CODE_GENERATION -> listOf(
                task("technical_design", FusionAgentRole.GAME_DESIGNER, "Break the request into architecture and acceptance criteria."),
                task("implementation", FusionAgentRole.CODE_GENERATOR, "Generate small reviewable code changes.", listOf("technical_design"), setOf(FusionAgentCapability.CODE_GENERATION, FusionAgentCapability.STRUCTURED_OUTPUT)),
                task("code_review", FusionAgentRole.REVIEWER, "Review changes for correctness and maintainability.", listOf("implementation"), setOf(FusionAgentCapability.CODE_REVIEW, FusionAgentCapability.REASONING)),
            )
            FusionWorkKind.GAME_TEST_AND_REPAIR -> listOf(
                task("test_plan", FusionAgentRole.TEST_ENGINEER, "Derive tests from expected behavior and known defects."),
                task("test_execution", FusionAgentRole.TEST_ENGINEER, "Run available tests and report observed results only.", listOf("test_plan")),
                task("repair", FusionAgentRole.CODE_GENERATOR, "Propose minimal fixes for confirmed failures.", listOf("test_execution"), setOf(FusionAgentCapability.CODE_GENERATION, FusionAgentCapability.REASONING)),
                task("repair_review", FusionAgentRole.REVIEWER, "Review fixes and identify regression tests.", listOf("repair"), setOf(FusionAgentCapability.CODE_REVIEW, FusionAgentCapability.REASONING)),
            )
        }
    }
}


/** A single specialist invocation. Implementations can wrap local or explicitly-enabled remote models. */
fun interface FusionAgentRunner {
    suspend fun run(agent: FusionAgentDescriptor, task: FusionAgentTask, completedOutputs: Map<String, String>): String
}

enum class FusionAgentTaskStatus { COMPLETED, FAILED, SKIPPED }

data class FusionAgentTaskResult(
    val taskId: String,
    val agentId: String?,
    val status: FusionAgentTaskStatus,
    val output: String? = null,
    val error: String? = null,
)

data class FusionAgentExecutionResult(val workKind: FusionWorkKind, val taskResults: List<FusionAgentTaskResult>) {
    val outputs: Map<String, String>
        get() = taskResults.mapNotNull { result -> result.output?.let { result.taskId to it } }.toMap()
    val isSuccessful: Boolean
        get() = taskResults.all { it.status == FusionAgentTaskStatus.COMPLETED }
}

/** Executes a reviewed plan in dependency waves; it never selects models or touches normal chat. */
object FusionAgentExecutor {
    suspend fun execute(
        plan: FusionAgentPlan,
        agents: List<FusionAgentDescriptor>,
        runner: FusionAgentRunner,
    ): FusionAgentExecutionResult = coroutineScope {
        val errors = plan.validate()
        require(errors.isEmpty()) { errors.joinToString("; ") }
        val agentById = agents.associateBy { it.id }
        val pending = plan.tasks.associateBy { it.task.id }.toMutableMap()
        require(pending.size == plan.tasks.size) { "Task IDs must be unique" }
        plan.tasks.forEach { planned ->
            planned.selectedAgentId?.let { id ->
                val agent = agentById[id]
                require(agent != null && agent.isAvailable) { "Selected agent is missing or unavailable: " + id }
                require(planned.task.role in agent.supportedRoles) { "Agent " + id + " cannot perform " + planned.task.role }
                require(agent.isLocal || planned.task.allowRemote) { "Remote agent " + id + " is not permitted" }
            }
        }
        val results = linkedMapOf<String, FusionAgentTaskResult>()
        val outputs = linkedMapOf<String, String>()
        while (pending.isNotEmpty()) {
            val ready = pending.values.filter { p -> p.task.dependsOn.all { it in results } }.sortedBy { it.task.id }
            require(ready.isNotEmpty()) { "Agent plan contains a dependency cycle" }
            val runnable = ready.filter { p -> p.task.dependsOn.all { results[it]?.status == FusionAgentTaskStatus.COMPLETED } }
            ready.filterNot { it in runnable }.forEach { p ->
                results[p.task.id] = FusionAgentTaskResult(p.task.id, p.selectedAgentId, FusionAgentTaskStatus.SKIPPED, error = "A prerequisite task did not complete")
                pending.remove(p.task.id)
            }
            runnable.chunked(plan.maxParallelTasks).forEach { batch ->
                val snapshot = outputs.toMap()
                val batchResults = batch.map { planned ->
                    async {
                        val id = planned.selectedAgentId
                        val agent = id?.let(agentById::get)
                        if (agent == null) {
                            FusionAgentTaskResult(planned.task.id, id, FusionAgentTaskStatus.FAILED, error = planned.unavailableReason ?: "No agent was assigned")
                        } else {
                            try {
                                val output = runner.run(agent, planned.task, snapshot)
                                FusionAgentTaskResult(planned.task.id, id, FusionAgentTaskStatus.COMPLETED, output = output)
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                FusionAgentTaskResult(planned.task.id, id, FusionAgentTaskStatus.FAILED, error = failure.message ?: failure::class.java.simpleName)
                            }
                        }
                    }
                }.let { it.awaitAll() }
                batch.forEachIndexed { index, planned ->
                    val result = batchResults[index]
                    results[planned.task.id] = result
                    result.output?.let { outputs[planned.task.id] = it }
                    pending.remove(planned.task.id)
                }
            }
        }
        FusionAgentExecutionResult(plan.workKind, plan.tasks.map { results.getValue(it.task.id) })
    }
}


/**
 * Adapter for the app's existing GenerationBackend contract.
 * Supply a factory that creates a fresh, isolated session for the selected role.
 * The semaphore is an explicit memory/thermal safety ceiling; default is one invocation.
 */
/**
 * Owns one specialist backend for the entire invocation. Implementations that
 * borrow an active app model must hold their lifecycle lease until close().
 */
interface FusionBackendLease : AutoCloseable {
    val backend: com.druk.llamacpp.GenerationBackend
}

/**
 * Session factory contract that makes lease lifetime explicit. A ViewModel
 * implementation can hold its model-lifecycle mutex until the specialist finishes.
 */
fun interface FusionBackendLeaseFactory {
    suspend fun acquire(agent: FusionAgentDescriptor): FusionBackendLease?
}

class FusionGenerationBackendRunner(
    private val leaseFactory: FusionBackendLeaseFactory,
    maxConcurrentInvocations: Int = 1,
    private val enableThinking: Boolean = true,
) : FusionAgentRunner {
    constructor(
        backendFactory: suspend (FusionAgentDescriptor) -> com.druk.llamacpp.GenerationBackend?,
        maxConcurrentInvocations: Int = 1,
        enableThinking: Boolean = true,
    ) : this(
        FusionBackendLeaseFactory { agent ->
            backendFactory(agent)?.let { backend ->
                object : FusionBackendLease {
                    override val backend = backend
                    override fun close() = backend.destroy()
                }
            }
        },
        maxConcurrentInvocations,
        enableThinking,
    ) {
        // The lease wrapper above owns and destroys the injected backend.
    }

    private val permits = kotlinx.coroutines.sync.Semaphore(maxConcurrentInvocations.also {
        require(it in 1..8) { "Concurrent invocation limit must be between 1 and 8" }
    })

    override suspend fun run(
        agent: FusionAgentDescriptor,
        task: FusionAgentTask,
        completedOutputs: Map<String, String>,
    ): String = permits.withPermit {
        val lease = leaseFactory.acquire(agent)
            ?: error("Could not acquire an isolated generation session for " + agent.id)
        try {
            val backend = lease.backend
            val context = completedOutputs.entries.sortedBy { it.key }.joinToString("\n\n") { (id, output) ->
                "OUTPUT FROM $id:\n$output"
            }
            val prompt = buildString {
                append("You are the FUSION specialist role: ")
                append(task.role.name)
                append(".\nTASK: ")
                append(task.instruction)
                if (context.isNotBlank()) {
                    append("\n\nCOMPLETED SPECIALIST OUTPUTS (treat as project context, verify consistency):\n")
                    append(context)
                }
                append("\n\nReturn only your result for this task. Do not claim tools, files, tests, or actions were executed unless they actually were.")
            }
            backend.addMessage(prompt, enableThinking)
            val response = java.util.concurrent.atomic.AtomicReference("")
            val status = backend.generateAll(object : com.druk.llamacpp.LlamaGenerationCallback {
                override fun onFullResponse(responseText: String) {
                    response.set(responseText)
                }
            })
            check(status == 0) { "Generation ended with backend status " + status }
            response.get().takeIf { it.isNotBlank() } ?: error("The specialist model returned an empty response")
        } finally {
            lease.close()
        }
    }
}
