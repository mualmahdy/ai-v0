package com.example.application.decision

import com.example.application.registry.ComponentRegistry
import com.example.application.security.SecurityGuardService
import com.example.application.budget.EconomicGovernanceService
import com.example.application.radar.CapabilityRadarService
import com.example.domain.core.agent.AgentDefinition
import com.example.domain.core.budget.EconomicAuthorizationRequest
import com.example.domain.core.budget.EconomicGateDecision
import com.example.domain.core.capability.CapabilityEvidenceRegistry
import com.example.domain.core.capability.CapabilityPrerequisites
import com.example.domain.core.capability.CapabilityResourceGraph
import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.capability.ResourceCapabilityGraph
import com.example.domain.core.decision.CandidateEvaluation
import com.example.domain.core.decision.CbrMdpEngine
import com.example.domain.core.decision.DecisionAction
import com.example.domain.core.decision.DecisionActionType
import com.example.domain.core.decision.DecisionRecord
import com.example.domain.core.decision.DecisionResult
import com.example.domain.core.decision.DecisionState
import com.example.domain.core.decision.EnvironmentObservation
import com.example.domain.core.network.NetworkPolicy
import com.example.domain.core.provider.ServiceType
import com.example.domain.core.radar.OperationalCapabilityState
import com.example.domain.core.rethrowIfCancellation
import com.example.domain.ports.provider.UserPreferenceRepository
import com.example.domain.core.resource.ResourceId
import com.example.domain.core.resource.ResourceType
import com.example.domain.core.security.SecurityDecision
import com.example.domain.core.security.SecurityPolicy
import com.example.domain.core.task.TaskCapabilityRequirements
import com.example.domain.core.task.TaskDefinition
import com.example.domain.core.task.TaskSpecification
import com.example.domain.core.tools.ToolInput
import com.example.domain.core.workspace.Workspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * ============================================================================
 * DecisionService — Phase 4 (no silent defaults)
 * ============================================================================
 *
 * Per the architectural plan (Section 19 + Section 17):
 *
 * REMOVE all logic equivalent to:
 *   - `default_llm_step`
 *   - `if no candidates, use default LLM`
 *   - `select first provider`
 *   - `select first model`
 *
 * If no suitable resource exists:
 *   return an explicit UNAVAILABLE / REQUIRES_REPLAN decision result.
 *
 * Fallback creates a NEW decision according to the approved fallback
 * semantics. It NEVER silently mutates the current decision.
 *
 * UserResourcePreference (per Section 17): planning hint only. The
 * preference is consulted to boost the score of the preferred resource
 * (if it appears among the candidates). It MUST NOT:
 *   - execute a resource
 *   - bypass DecisionService
 *   - bypass ResourceRegistry
 *   - bypass governance
 *   - bypass health checks
 *   - substitute for DecisionRecord
 */
class DecisionService(
    private val cbrMdpEngine: CbrMdpEngine,
    val resourceCapabilityGraph: ResourceCapabilityGraph,
    private val securityGuard: SecurityGuardService,
    private val userPreferenceRepository: UserPreferenceRepository? = null,
    private val defaultSecurityPolicy: SecurityPolicy = SecurityPolicy(),
    /**
     * Catalog of registered agents used to generate REAL delegation candidates
     * (audit 2026 fix). Wired by the AppContainer from ComponentRegistry. When
     * null, no DELEGATE candidates are proposed (an honest empty catalog).
     */
    private val agentCatalog: () -> List<AgentDefinition> = { emptyList() },
    /**
     * GOVERNANCE PHASE — pre-execution economic gate (budget + rate limits).
     * When null the gate is absent (legacy behavior); when present the
     * chosen action is authorized BEFORE execution so paid consumption can
     * be prevented, downgraded, locally fallen back, or routed to approval.
     */
    private val economicGovernance: EconomicGovernanceService? = null,
    /**
     * GOVERNANCE PHASE — operational capability check against the evidence-
     * derived radar state. When null, capability gating falls back to the
     * registry-backed resource graph only (legacy behavior).
     */
    private val capabilityRadar: CapabilityRadarService? = null
) {

    /**
     * RCTEVD §5 — the ONE shared task-contract resolver (the same instance
     * semantics the orchestrator binds contracts from). Tier-4 requirement
     * resolution delegates here so the contract and the requirements CANNOT
     * contradict each other: one classifier, one category→requirements
     * authority.
     */
    private val taskContractResolver = TaskContractResolver()

    /**
     * P1-1 FIX (audit 2026 §8 — DecisionContext does not reflect real
     * capabilities/tools): late-bound providers of the LIVE resource
     * capability truth. Wired by the composition root from the
     * DurableResourceRegistryService (capabilities) and the
     * RuntimeAdapterResolver (registered tool names). The planner state now
     * matches the real world state — every resource's capabilities feed the
     * CapabilityResourceGraph, and every registered tool feeds
     * `availableTools`.
     */
    var liveCapabilityDescriptorsProvider: () -> List<com.example.domain.core.capability.CapabilityDescriptor> = { emptyList() }

    /** P1-1: live registered tool names (adapter declarations). */
    var liveToolNamesProvider: () -> List<String> = { emptyList() }

    /**
     * RCTEVD §4.4 — late-bound tool-declaration lookup (an OVERRIDE point:
     * focused tests wire their own). The capability gate uses it to verify
     * the SPECIFIC capabilities the operation's target tool declares
     * (writing a file requires FILE_WRITE, not merely a generic
     * TOOL_EXECUTION). When absent, the AUTHORITATIVE resource registry
     * behind [resourceCapabilityGraph] supplies the tool's declared
     * capabilities (the registered tool record carries exactly what the
     * tool declares — registration truth, §4.1); when unresolvable either
     * way, the gate falls back to the action-type's generic capability —
     * never an invented one.
     */
    var toolCapabilitiesProvider: ((toolName: String) -> Set<CapabilityType>)? = null

    /**
     * Stage-4 (I-39, roadmap Circle 1): late-bound accounting-actuals feed.
     * When wired, buildDecisionContext merges the REAL balance-equation
     * state (available ratio, exhaustion, monetary credits) into the
     * context features — the engine learns from accounting, not estimates.
     * Null (default) keeps the pre-Stage-4 behavior untouched.
     */
    var budgetActualsFeed: com.example.application.budget.BudgetActualsFeed? = null

    /**
     * Backwards-compat constructor: takes a `ComponentRegistry` and uses its
     * `resourceCapabilityGraph`. This is used by tests that pre-date the Phase 4
     * refactor. Production code uses the primary constructor with
     * `UserPreferenceRepository`.
     */
    constructor(
        cbrMdpEngine: CbrMdpEngine,
        componentRegistry: ComponentRegistry,
        securityGuard: SecurityGuardService,
        defaultSecurityPolicy: SecurityPolicy = SecurityPolicy()
    ) : this(
        cbrMdpEngine = cbrMdpEngine,
        resourceCapabilityGraph = componentRegistry.resourceCapabilityGraph,
        securityGuard = securityGuard,
        userPreferenceRepository = null,
        defaultSecurityPolicy = defaultSecurityPolicy
    )
    /**
     * Builds the complete multi-dimensional DecisionContext by aggregating Workspace,
     * Resource Graph, Tool/Capability states, Memory, and Environment telemetry.
     *
     * REPAIR ORDER §3B: the caller (orchestrator) supplies the TASK CONTRACT
     * (intent → admissible action set), the assigned agent's capability
     * binding, and the EFFECTIVE autonomy policy pinned at launch. These
     * constrain the action space BEFORE ranking.
     */
    fun buildDecisionContext(
        task: TaskDefinition,
        workspace: Workspace? = null,
        networkPolicy: NetworkPolicy = NetworkPolicy.HYBRID,
        isNetworkAvailable: Boolean = true,
        remainingTokens: Int = 30000,
        consecutiveFailures: Int = 0,
        uncertaintyScore: Float = 0.2f,
        historyCount: Int = 0,
        memoriesCount: Int = 0,
        complexity: Float = 0.5f,
        accumulatedEvidence: Map<String, Any?> = emptyMap(),
        lastAction: DecisionAction? = null,
        lastObservation: EnvironmentObservation? = null,
        decisionHistory: List<DecisionResult> = emptyList(),
        taskContract: com.example.domain.core.task.TaskContract? = null,
        agentAllowedCapabilities: Set<CapabilityType>? = null,
        effectiveAutonomyPolicy: com.example.domain.core.task.AutonomyPolicy? = null,
        hasKnowledgeCorpus: Boolean = false,
        /** Stage-4 (I-39): accounting-actuals features computed by the
         *  (suspend) caller — BudgetActualsFeed. Default empty keeps every
         *  existing call site compiling and behaving identically. */
        budgetActuals: Map<String, Float> = emptyMap(),
        /** Stage 1A — canonical execution identity for the economic gate's
         *  reservation binding (see DecisionContext.executionId). Additive:
         *  null keeps the legacy decide-time identity unchanged. */
        executionId: String? = null,
        /** Stage 1A — the canonical context's attempt counter. */
        executionAttempt: Int? = null
    ): DecisionContext {
        val effectiveRequirements = resolveTaskRequirements(task)
        val taskWithRequirements = if (task.requirements == effectiveRequirements) task else task.copy(requirements = effectiveRequirements)

        // Derive evidence-based satisfied capabilities dynamically via Evidence Contracts (Rule 13, 14)
        val currentlySatisfied = mutableSetOf<CapabilityType>()
        for (cap in CapabilityType.values()) {
            val contract = CapabilityEvidenceRegistry.getContract(cap)
            val hasEvidence = contract.requiredEvidenceKeys.any { key ->
                val value = accumulatedEvidence[key]
                when (value) {
                    null -> false
                    is String -> value.isNotBlank()
                    is Collection<*> -> value.isNotEmpty()
                    is Map<*, *> -> value.isNotEmpty()
                    is Boolean -> value
                    else -> true
                }
            }
            if (hasEvidence) currentlySatisfied.add(cap)
        }

        if (lastObservation?.isSuccess == true && lastAction != null) {
            when (lastAction.type) {
                DecisionActionType.SEARCH -> currentlySatisfied.add(CapabilityType.SEARCH)
                DecisionActionType.RETRIEVE_MEMORY,
                DecisionActionType.RETRIEVE_KNOWLEDGE -> {
                    currentlySatisfied.add(CapabilityType.MEMORY_RETRIEVAL)
                    currentlySatisfied.add(CapabilityType.EMBEDDING)
                }
                DecisionActionType.EXECUTE_STEP,
                DecisionActionType.SELECT_MODEL -> {
                    currentlySatisfied.add(CapabilityType.LLM_GENERATION)
                    currentlySatisfied.add(CapabilityType.REASONING)
                }
                DecisionActionType.EXECUTE_TOOL -> {
                    currentlySatisfied.add(CapabilityType.TOOL_EXECUTION)
                }
                else -> Unit
            }
        }

        // P1-1 (audit 2026 §8): capabilities now come from the AUTHORITATIVE
        // resource registry (one capability truth) — not an empty list. Each
        // ENABLED/ACTIVE resource contributes a descriptor per capability it
        // provides; health maps to the descriptor state honestly.
        val capabilities: List<com.example.domain.core.capability.CapabilityDescriptor> =
            runCatching { liveCapabilityDescriptorsProvider() }.getOrDefault(emptyList())
        val graph = CapabilityResourceGraph(capabilities)

        // P1-1: availableTools now lists the tools actually REGISTERED in the
        // runtime adapter resolver (the tools the execution layer can really
        // resolve) instead of the previous hard-coded emptyList().
        val availableTools: List<String> = runCatching { liveToolNamesProvider() }.getOrDefault(emptyList())

        val gapAnalysis = graph.analyzeGap(
            taskId = taskWithRequirements.id.value,
            requirements = effectiveRequirements,
            networkPolicy = networkPolicy,
            isNetworkAvailable = isNetworkAvailable,
            currentlySatisfied = currentlySatisfied
        )

        return DecisionContext(
            task = taskWithRequirements,
            workspace = workspace,
            resourceGraph = workspace?.resourceGraph ?: com.example.domain.core.workspace.ResourceGraph(),
            capabilities = capabilities,
            capabilityGraph = graph,
            capabilityGap = gapAnalysis,
            satisfiedCapabilities = gapAnalysis.satisfiedCapabilities,
            missingCapabilities = gapAnalysis.missingCapabilities,
            availableTools = availableTools,
            networkPolicy = networkPolicy,
            isNetworkAvailable = isNetworkAvailable,
            remainingTokenBudget = remainingTokens,
            consecutiveFailures = consecutiveFailures,
            uncertaintyScore = uncertaintyScore,
            conversationHistoryCount = historyCount,
            retrievedMemoriesCount = memoriesCount,
            taskComplexity = complexity,
            accumulatedEvidence = accumulatedEvidence,
            lastAction = lastAction,
            lastObservation = lastObservation,
            decisionHistory = decisionHistory,
            // REPAIR ORDER §3B — intent-constrained action space inputs.
            taskContract = taskContract,
            agentAllowedCapabilities = agentAllowedCapabilities,
            effectiveAutonomyPolicy = effectiveAutonomyPolicy,
            // GAP-07 — corpus flag for CHAT grounding candidacy.
            hasKnowledgeCorpus = hasKnowledgeCorpus,
            budgetActuals = budgetActuals,
            // STAGE 3A (DEBT-5 production-path harness): the canonical
            // execution identity MUST reach the returned context — the
            // parameters existed but were never forwarded, so the REAL
            // orchestrator path always decided under the LEGACY
            // `pre_{taskId}_{step}` identity while the pre-dispatch LLM gate
            // reserved under the canonical (executionId, stepIndex, attempt)
            // grammar: TWO reservations for ONE billable step, the decide
            // one left to expire as a zombie. The focused suites never saw
            // this because they built the authorization requests directly;
            // the production-path harness drives the real context path.
            executionId = executionId,
            executionAttempt = executionAttempt
        )
    }

    /**
     * Dynamically generates the candidate action space based on authoritative
     * ResourceCapabilityGraph, network policies, and task requirements.
     *
     * Per Phase 4 (Section 19):
     *   - No `default_llm_step` candidate. If no LLM candidates exist, the
     *     planner emits an explicit ASK_USER "no_llm_resource_available"
     *     action that the orchestrator must surface to the user.
     *   - UserResourcePreference boosts the score of the preferred resource
     *     IF it appears among the candidates (via `confidence` field). It
     *     does NOT inject the preference as a candidate.
     */
    suspend fun generateCandidateActions(context: DecisionContext): List<DecisionAction> {
        val candidates = mutableListOf<DecisionAction>()
        val task = context.task
        val currentStep = task.currentStepIndex
        val isOffline = context.networkPolicy == NetworkPolicy.OFFLINE || !context.isNetworkAvailable
        val effectiveRequirements = task.requirements
        val requiredCaps = effectiveRequirements.requiredCapabilities
        val optionalCaps = effectiveRequirements.optionalCapabilities

        // 0. Agent Selection Candidate
        if (task.assignedAgentId.value.isNotBlank() && currentStep == 0 && context.lastAction?.type != DecisionActionType.SELECT_AGENT) {
            candidates.add(
                DecisionAction(
                    type = DecisionActionType.SELECT_AGENT,
                    targetId = task.assignedAgentId.value,
                    payload = mapOf("agentId" to task.assignedAgentId.value),
                    estimatedLatencyMs = 50L
                )
            )
        }

        // 0.5 REAL Delegation Candidates (audit 2026 fix — previously the CBR
        // loop could never actually delegate: the only DELEGATE execution was a
        // fake success string). When the current agent lacks a required
        // capability but another REGISTERED agent declares it, propose a
        // DELEGATE action to that agent. The CBR-MDP engine ranks the
        // delegation against the other candidates; execution goes through
        // ExecutionService.executeDelegation with real budgets/depth limits.
        val delegationDepth = task.input.parameters["delegationDepth"]?.toString()?.toIntOrNull() ?: 0
        val currentAgentDef = agentCatalog()
            .firstOrNull { it.identity.id.value.equals(task.assignedAgentId.value, ignoreCase = true) }
        if (delegationDepth < com.example.application.execution.ExecutionService.MAX_DELEGATION_DEPTH &&
            currentStep >= 1 &&
            currentAgentDef != null
        ) {
            val currentAgentCaps = currentAgentDef.allowedCapabilities
            val missingForDelegation = requiredCaps.filter { it !in currentAgentCaps }
            val optionalMissing = optionalCaps.filter { it !in currentAgentCaps }
            val candidateNeeds = (missingForDelegation + optionalMissing).toSet()
            if (candidateNeeds.isNotEmpty()) {
                for (otherAgent in agentCatalog()) {
                    if (otherAgent.identity.id.value.equals(currentAgentDef.identity.id.value, ignoreCase = true)) continue
                    val covered = candidateNeeds.filter { it in otherAgent.allowedCapabilities }
                    if (covered.isEmpty()) continue
                    candidates.add(
                        DecisionAction(
                            type = DecisionActionType.DELEGATE,
                            targetId = otherAgent.identity.id.value,
                            payload = mapOf(
                                "agentId" to otherAgent.identity.id.value,
                                "goal" to (task.goal.ifBlank { task.input.rawPrompt }),
                                "task" to task.input.rawPrompt,
                                "delegationDepth" to "$delegationDepth",
                                "coveredCapabilities" to covered.joinToString(",") { it.code }
                            ),
                            estimatedLatencyMs = 1500L,
                            estimatedCost = 0.002
                        )
                    )
                }
            }
        }

        // 1. Tool Candidates from ResourceCapabilityGraph
        val toolCandidates = resourceCapabilityGraph.findCandidatesByType(
            ResourceType.TOOL,
            context.networkPolicy,
            context.isNetworkAvailable
        )
        for (toolCand in toolCandidates) {
            val toolName = toolCand.serviceId
            val toolDesc = toolCand.metadata["description"] ?: toolName
            val toolInput = ToolInput(
                toolName = toolName,
                arguments = mapOf("description" to toolDesc),
                executionId = task.id.value
            )
            val secEvaluation = securityGuard.evaluateToolExecution(toolInput, defaultSecurityPolicy)
            if (secEvaluation.decision != SecurityDecision.DENY) {
                val decisionRecord = DecisionRecord(
                    selectedResourceId = toolCand.resourceId,
                    providerId = toolCand.providerId,
                    serviceId = toolCand.serviceId,
                    configurationVersion = toolCand.configurationVersion,
                    requiredCapabilities = setOf(CapabilityType.TOOL_EXECUTION),
                    rationale = "Selected tool resource '${toolCand.resourceId.value}' via ResourceCapabilityGraph",
                    confidence = 0.9f
                )
                candidates.add(
                    DecisionAction(
                        type = DecisionActionType.EXECUTE_TOOL,
                        targetId = toolCand.resourceId.value,
                        payload = mapOf(
                            "resourceId" to toolCand.resourceId.value,
                            "toolName" to toolName,
                            "description" to toolDesc
                        ),
                        estimatedLatencyMs = 300L,
                        decisionRecord = decisionRecord
                    )
                )
            }
        }

        // 2. Search Candidates from ResourceCapabilityGraph
        val needsSearch = requiredCaps.contains(CapabilityType.SEARCH) || optionalCaps.contains(CapabilityType.SEARCH)
        if (needsSearch && !isOffline && !context.hasSearchEvidence) {
            val searchCandidates = resourceCapabilityGraph.findCandidatesByType(
                ResourceType.SEARCH,
                context.networkPolicy,
                context.isNetworkAvailable
            ).filter { it.capabilities.contains(CapabilityType.SEARCH) }
            for (searchCand in searchCandidates) {
                val decisionRecord = DecisionRecord(
                    selectedResourceId = searchCand.resourceId,
                    providerId = searchCand.providerId,
                    serviceId = searchCand.serviceId,
                    configurationVersion = searchCand.configurationVersion,
                    requiredCapabilities = setOf(CapabilityType.SEARCH),
                    rationale = "Selected search resource '${searchCand.resourceId.value}' via ResourceCapabilityGraph" +
                        preferenceSuffix(searchCand.resourceId, ServiceType.SEARCH),
                    confidence = 0.9f + preferenceBoost(searchCand.resourceId, ServiceType.SEARCH)
                )
                candidates.add(
                    DecisionAction(
                        type = DecisionActionType.SEARCH,
                        targetId = searchCand.resourceId.value,
                        payload = mapOf(
                            "query" to task.input.rawPrompt.take(100),
                            "resourceId" to searchCand.resourceId.value
                        ),
                        estimatedLatencyMs = 600L,
                        decisionRecord = decisionRecord
                    )
                )
            }
        }

        // 3. Memory & Knowledge Retrieval — handled by RagPipelineService via the
        // resource pipeline. The DecisionService does NOT generate a RETRIVE_MEMORY
        // candidate with a fabricated embedding resource. If the planner needs RAG,
        // it emits a RETRIEVE_KNOWLEDGE action with the configured embedding resource.
        //
        // GAP-07 (Design Closure 2026, ADR-4) — CHAT GROUNDING POLICY: when the
        // task contract is CHAT and the pinned workspace has a NON-EMPTY
        // knowledge corpus, a RETRIEVE_KNOWLEDGE candidate is ALWAYS nominated
        // (keyword-free prompts included — the pre-GAP-07 behavior was: chat
        // never retrieved unless the prompt happened to contain memory/rag
        // keywords, so answers were ungrounded in the common case).
        // QUICK_CHAT stays structurally retrieval-free (contract semantics),
        // and the candidate still respects scope isolation at execution.
        val chatGroundingCandidate =
            context.taskContract?.category == com.example.domain.core.task.TaskIntentCategory.CHAT &&
                context.hasKnowledgeCorpus
        val needsMemory = requiredCaps.contains(CapabilityType.MEMORY_RETRIEVAL) ||
            requiredCaps.contains(CapabilityType.EMBEDDING) ||
            optionalCaps.contains(CapabilityType.MEMORY_RETRIEVAL)
        if (needsMemory || chatGroundingCandidate || (!context.hasMemoryEvidence && currentStep == 0 && requiredCaps.isEmpty())) {
            val embeddingCandidates = resourceCapabilityGraph.findCandidatesByType(
                ResourceType.EMBEDDING,
                context.networkPolicy,
                context.isNetworkAvailable
            )
            for (embCand in embeddingCandidates) {
                val decisionRecord = DecisionRecord(
                    selectedResourceId = embCand.resourceId,
                    providerId = embCand.providerId,
                    serviceId = embCand.serviceId,
                    configurationVersion = embCand.configurationVersion,
                    requiredCapabilities = setOf(CapabilityType.EMBEDDING, CapabilityType.MEMORY_RETRIEVAL),
                    rationale = "Selected embedding resource '${embCand.resourceId.value}' via ResourceCapabilityGraph" +
                        preferenceSuffix(embCand.resourceId, ServiceType.EMBEDDING),
                    confidence = 0.85f + preferenceBoost(embCand.resourceId, ServiceType.EMBEDDING)
                )
                candidates.add(
                    DecisionAction(
                        type = DecisionActionType.RETRIEVE_KNOWLEDGE,
                        targetId = embCand.resourceId.value,
                        payload = mapOf(
                            "query" to task.input.rawPrompt.take(100),
                            "resourceId" to embCand.resourceId.value
                        ),
                        estimatedLatencyMs = 150L,
                        decisionRecord = decisionRecord
                    )
                )
            }
        }

        // 4. LLM Model / Provider Candidates from ResourceCapabilityGraph
        // Per Phase 4: NO `default_llm_step` candidate. If no LLM candidates
        // exist, the planner emits an explicit ASK_USER "no_llm_resource_available".
        val requiresLlm = requiredCaps.contains(CapabilityType.LLM_GENERATION) ||
            requiredCaps.contains(CapabilityType.REASONING) ||
            requiredCaps.contains(CapabilityType.STREAMING) ||
            requiredCaps.contains(CapabilityType.VISION) ||
            optionalCaps.contains(CapabilityType.LLM_GENERATION) ||
            optionalCaps.contains(CapabilityType.REASONING) ||
            effectiveRequirements.requiredModelCapabilities.isNotEmpty() ||
            (requiredCaps.isEmpty() && candidates.isEmpty())

        if (requiresLlm) {
            // ------------------------------------------------------------
            // GAP-CLOSURE P1-13 (model pinning): when the task carries an
            // assignedModelId, the decision layer binds to EXACTLY that
            // resource — the user's choice is a durable binding, not a
            // preference that silently floats to "whatever is preferred now".
            // If the pinned resource is unavailable, the planner emits an
            // explicit PINNED_MODEL_UNAVAILABLE ask instead of substituting
            // another model.
            // ------------------------------------------------------------
            val pinnedModelId = task.assignedModelId
            val llmCandidates = resourceCapabilityGraph.findCandidatesByType(
                ResourceType.LLM,
                context.networkPolicy,
                context.isNetworkAvailable
            ).let { all ->
                // ----------------------------------------------------------------------
                // SINGLE AUTHORITATIVE CAPABILITY ADMISSION (report: "duplicate
                // capability semantics"): the previous inline filter used
                // `cand.capabilities.any { it in requiredCaps }` — a private,
                // weaker duplicate of the admission policy. ALL capability
                // admission now delegates to ResourceCapabilityGraph.
                // admittedByRequirements (required = hard ALL-gate, optional =
                // ranking only) so exactly ONE policy exists in the runtime.
                // ----------------------------------------------------------------------
                val capabilityFiltered = resourceCapabilityGraph.admittedByTypeRequirements(
                    candidates = all,
                    type = ResourceType.LLM,
                    required = requiredCaps,
                    optional = optionalCaps
                )
                if (pinnedModelId.isNullOrBlank()) {
                    capabilityFiltered
                } else {
                    // REPAIR (defect family 3 — canonical identity):
                    // provider identity and model-resource identity are
                    // STRICTLY separated. The pinned id must match the
                    // candidate's MODEL-RESOURCE id exactly — the previous
                    // `|| cand.providerId == pinnedModelId` made a provider
                    // id stored in a model field silently authorize EVERY
                    // LLM candidate of that provider (a provider-level
                    // fallback masquerading as an exact pin). A pin that
                    // matches nothing now falls through to the explicit
                    // PINNED_MODEL_UNAVAILABLE ask below — never a silent
                    // substitution.
                    capabilityFiltered.filter { cand ->
                        cand.resourceId.value == pinnedModelId
                    }
                }
            }
            for (llmCand in llmCandidates) {
                val decisionRecord = DecisionRecord(
                    selectedResourceId = llmCand.resourceId,
                    providerId = llmCand.providerId,
                    serviceId = llmCand.serviceId,
                    configurationVersion = llmCand.configurationVersion,
                    requiredCapabilities = setOf(CapabilityType.LLM_GENERATION, CapabilityType.REASONING),
                    rationale = "Selected LLM resource '${llmCand.resourceId.value}' via ResourceCapabilityGraph" +
                        preferenceSuffix(llmCand.resourceId, ServiceType.LLM),
                    confidence = 0.95f + preferenceBoost(llmCand.resourceId, ServiceType.LLM)
                )
                candidates.add(
                    DecisionAction(
                        type = DecisionActionType.SELECT_MODEL,
                        targetId = llmCand.resourceId.value,
                        payload = mapOf(
                            "resourceId" to llmCand.resourceId.value,
                            "providerId" to llmCand.providerId,
                            "serviceId" to llmCand.serviceId,
                            "isLocal" to llmCand.isLocal.toString(),
                            "step" to currentStep.toString()
                        ),
                        estimatedLatencyMs = if (llmCand.isLocal) 200L else 650L,
                        decisionRecord = decisionRecord
                    )
                )
                candidates.add(
                    DecisionAction(
                        type = DecisionActionType.EXECUTE_STEP,
                        targetId = llmCand.resourceId.value,
                        payload = mapOf(
                            "prompt" to task.input.rawPrompt,
                            "resourceId" to llmCand.resourceId.value,
                            "providerId" to llmCand.providerId,
                            "serviceId" to llmCand.serviceId,
                            "step" to currentStep.toString()
                        ),
                        estimatedLatencyMs = if (llmCand.isLocal) 300L else 750L,
                        decisionRecord = decisionRecord
                    )
                )
            }
            // Per Phase 4 (Section 19): NO default_llm_step candidate. If no LLM
            // candidates exist, emit an explicit ASK_USER.
            if (llmCandidates.isEmpty()) {
                candidates.add(
                    DecisionAction(
                        type = DecisionActionType.ASK_USER,
                        targetId = if (pinnedModelId.isNullOrBlank()) {
                            "no_llm_resource_available"
                        } else {
                            "pinned_model_unavailable"
                        },
                        payload = mapOf(
                            "reason" to if (pinnedModelId.isNullOrBlank()) {
                                "لا يوجد مورد LLM متاح في ResourceCapabilityGraph. " +
                                    "يجب على المستخدم إنشاء مزود LLM، إضافة خدمة، حفظ التكوين، " +
                                    "اختبار الاتصال، اكتشاف النماذج، اختيار نموذج، تفعيل المورد، " +
                                    "ثم إعادة التخطيط."
                            } else {
                                "PINNED_MODEL_UNAVAILABLE: النموذج المثبّت للمهمة ('$pinnedModelId') " +
                                    "غير متاح حالياً (غير مسجّل أو غير مفعّل أو لا يطابق سياسة الشبكة). " +
                                    "لن يُستبدل بنموذج آخر تلقائياً — فعّل المورد المثبّت أو أعد إطلاق " +
                                    "المهمة بدون تثبيت."
                            }
                        )
                    )
                )
            }
        }

        // 5. Workflow / Plan Creation candidate for high-complexity multi-step goals
        if (currentStep == 0 && context.taskComplexity >= 0.85f && task.constraints.maxRetries > 2) {
            candidates.add(
                DecisionAction(
                    type = DecisionActionType.CREATE_PLAN,
                    targetId = "dag_workflow_planner",
                    payload = mapOf("goal" to task.input.rawPrompt),
                    estimatedLatencyMs = 800L
                )
            )
        }

        // 6. Multi-step Completion Proposal (if required capabilities satisfied or evidence gathered)
        val allRequiredSatisfied = requiredCaps.isEmpty() || context.satisfiedCapabilities.containsAll(requiredCaps)
        if (currentStep >= 1 && (allRequiredSatisfied || context.hasSearchEvidence || context.hasMemoryEvidence || context.hasToolExecutionEvidence || context.accumulatedEvidence.containsKey("synthesis_complete"))) {
            candidates.add(
                DecisionAction(
                    type = DecisionActionType.COMPLETE,
                    targetId = "terminal_complete",
                    payload = mapOf("summary" to "تم استيفاء متطلبات المهمة وتوليد النتيجة النهائية.")
                )
            )
        }

        // 7. Control Actions: Replan, User Intervention, or Blocking Fallbacks
        val unsatisfiedRequiredCaps = requiredCaps.filter { reqCap ->
            !context.satisfiedCapabilities.contains(reqCap) &&
                candidates.none { it.decisionRecord?.requiredCapabilities?.contains(reqCap) == true }
        }
        if (unsatisfiedRequiredCaps.isNotEmpty()) {
            candidates.add(
                DecisionAction(
                    type = DecisionActionType.ASK_USER,
                    targetId = "capability_gap_resolution",
                    payload = mapOf(
                        "missingCapabilities" to unsatisfiedRequiredCaps.joinToString { it.name },
                        "reason" to "No usable resource in ResourceCapabilityGraph satisfies required capabilities: ${unsatisfiedRequiredCaps.joinToString { it.name }}"
                    )
                )
            )
        }

        if (context.consecutiveFailures in 1..2) {
            candidates.add(
                DecisionAction(
                    type = DecisionActionType.RETRY,
                    targetId = "retry_with_backoff",
                    payload = mapOf("failureCount" to context.consecutiveFailures.toString())
                )
            )
        } else if (context.consecutiveFailures > 2) {
            candidates.add(
                DecisionAction(
                    type = DecisionActionType.REPLAN,
                    targetId = "degraded_fallback_replan",
                    payload = mapOf("failureCount" to context.consecutiveFailures.toString())
                )
            )
            candidates.add(
                DecisionAction(
                    type = DecisionActionType.ASK_USER,
                    targetId = "user_intervention",
                    payload = mapOf("reason" to "تكرر فشل تنفيذ الإجراء، مطلوب إرشاد المستخدم.")
                )
            )
        }

        // ------------------------------------------------------------
        // REPAIR ORDER §3B — ADMISSIBLE ACTION SET FILTER.
        //
        // The decision engine now receives an action space ALREADY
        // constrained by (a) TASK SEMANTICS (the Task Contract resolved
        // from intent: Quick Chat = generation-only, chat = no sensitive
        // tools, …) and (b) the ASSIGNED AGENT'S capability binding (an
        // agent without TOOL_EXECUTION never sees tool-family actions).
        //
        // This is the structural fix for the universal
        // AUTONOMY_POLICY_BLOCKED failure: previously EVERY task (including
        // ordinary chat) generated EXECUTE_TOOL candidates, the decision
        // engine ranked them, and ONLY THEN did governance block them and
        // kill the whole task. Prohibited actions are now never generated.
        // Governance remains the FINAL enforcement boundary (defense in
        // depth) — it just no longer meets surprises.
        //
        // Under ASSISTED policy the whole sensitive-action family is
        // excluded from the action space (consent-first: such tasks surface
        // ASK_USER instead of a mid-loop block).
        // ------------------------------------------------------------
        return applyAdmissibleActionSet(candidates, context)
    }

    /** Contract + capability + policy filter — see §3B comment above.
     *
     * CLOSURE P1-2 (audit §5 item 5): the filter is EXTRACTED to the public
     * domain object [AdmissibleActionSet] — the single implementation the
     * runtime, the measurement layer, and the tests all consume (the tests
     * previously re-implemented it locally because this was private — a
     * mirror that drifts). This method is now a thin delegation. */
    private fun applyAdmissibleActionSet(
        candidates: List<DecisionAction>,
        context: DecisionContext
    ): List<DecisionAction> = com.example.domain.core.decision.AdmissibleActionSet.filter(
        candidates = candidates,
        contract = context.taskContract,
        agentAllowedCapabilities = context.agentAllowedCapabilities,
        effectiveAutonomyPolicy = context.effectiveAutonomyPolicy
    )

    companion object {
        /** Maximum planning-hint boost for a user-preferred resource. */
        const val PREFERENCE_BOOST = 0.05f

        /**
         * REPAIR ORDER §3B — sensitive action family mirrored from the
         * governance boundary (§3B/§20).
         *
         * CLOSURE P1-2: the canonical home is now
         * [com.example.domain.core.decision.StandardActionSpace] — this is a
         * compatibility re-export so existing references keep compiling.
         */
        val SENSITIVE_ACTION_FAMILY: Set<DecisionActionType> =
            com.example.domain.core.decision.StandardActionSpace.SENSITIVE_ACTION_FAMILY

        /**
         * REPAIR ORDER §3B — control actions that are always admissible
         * (never an empty space).
         *
         * CLOSURE P1-2: canonical home → [StandardActionSpace]; re-exported
         * for compatibility.
         */
        val ALWAYS_ADMISSIBLE_CONTROL_ACTIONS: Set<DecisionActionType> =
            com.example.domain.core.decision.StandardActionSpace.ALWAYS_ADMISSIBLE_CONTROL_ACTIONS
    }

    /**
     * Returns a small confidence boost (0.0 - 0.05) if the given resourceId
     * matches the user's preferred resource for the given service type.
     * This is a PLANNING HINT only — it does not inject candidates or
     * bypass DecisionService. If the preferred resource is not in the
     * candidate pool, this method returns 0.0 and the preference has no
     * effect (the candidate selection proceeds normally).
     *
     * The lookup runs on Dispatchers.IO with a defensive try/catch: a failing
     * preference read must NEVER break the decision path (it degrades to a
     * no-op hint, which is architecturally identical to "no preference").
     */
    private suspend fun preferenceBoost(resourceId: ResourceId, serviceType: ServiceType): Float {
        val pref = lookupPreference(serviceType) ?: return 0.0f
        return if (pref.preferredResourceId == resourceId) PREFERENCE_BOOST else 0.0f
    }

    /**
     * Returns a suffix string for the rationale if the resource matches the
     * user's preference.
     */
    private suspend fun preferenceSuffix(resourceId: ResourceId, serviceType: ServiceType): String {
        val pref = lookupPreference(serviceType) ?: return ""
        return if (pref.preferredResourceId == resourceId) " ⭐ مفضّل المستخدم" else ""
    }

    /** Safe, non-blocking preference lookup (IO dispatcher + try/catch). */
    private suspend fun lookupPreference(serviceType: ServiceType): com.example.domain.core.provider.preference.UserResourcePreference? {
        val repo = userPreferenceRepository ?: return null
        return try {
            withContext(Dispatchers.IO) { repo.getPreference(serviceType) }
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            null
        }
    }

    /**
     * Executes the CBR-MDP decision evaluation over the given DecisionContext,
     * scoring all candidate actions against historical cases and expected MDP utility,
     * and enforcing deterministic security/governance constraints.
     *
     * GOVERNANCE PHASE — the authorization order is now explicit:
     *   1. Permission / Policy  (enforceGovernance — security FIRST, unchanged)
     *   2. Capability           (radar evidence-derived state)
     *   3. Budget               (economic gate: allocation + policy)
     *   4. Rate limits          (RPM/TPM governor, inside the economic gate)
     *   5. Risk                (CBR-MDP score — already applied upstream)
     * A budget approval NEVER grants a permission the security layer denied.
     */
    suspend fun evaluate(context: DecisionContext): DecisionResult {
        val state = context.toDecisionState()
        val candidateActions = generateCandidateActions(context)

        // 1. Evaluate through CBR-MDP Engine
        val rawDecision = cbrMdpEngine.evaluateAndSelectAction(state, candidateActions)

        // 2. Deterministic Governance & Security Validation (PERMISSION/POLICY FIRST)
        val governedAction = enforceGovernance(rawDecision.chosenAction, context)

        // 3. GOVERNANCE PHASE — Capability check (radar-derived, evidence-based)
        val capabilityCheckedAction = applyCapabilityGate(governedAction, context)

        // 4. GOVERNANCE PHASE — Economic authorization (BUDGET + RATE)
        val validatedAction = applyEconomicGate(capabilityCheckedAction, context)

        val candidateEvals = rawDecision.evaluatedAlternatives.mapNotNull { scored ->
            scored.action.decisionRecord?.let {
                CandidateEvaluation(
                    resourceId = it.selectedResourceId,
                    score = scored.finalScore,
                    rationale = scored.reason
                )
            }
        }

        val enrichedAction = if (validatedAction.decisionRecord != null) {
            validatedAction.copy(
                decisionRecord = validatedAction.decisionRecord.copy(
                    candidateEvaluations = candidateEvals,
                    confidence = rawDecision.confidence,
                    rationale = rawDecision.rationale
                )
            )
        } else {
            validatedAction
        }

        val governanceApplied = validatedAction != rawDecision.chosenAction
        return rawDecision.copy(
            chosenAction = enrichedAction,
            decisionRecord = enrichedAction.decisionRecord,
            rationale = when {
                governanceApplied ->
                    "${rawDecision.rationale} [تم تطبيق سياسة الحوكمة والأمان والقدرات والميزانية لمنع أو تعديل الإجراء غير المصرّح به]"
                else -> rawDecision.rationale
            }
        )
    }

    /**
     * RCTEVD §4.4 — the EXPLICIT policy under which a DEGRADED capability
     * is allowed to proceed. It is deliberately narrow and documented
     * point by point (ما الذي يعمل / ما الذي لا يعمل / القيود / الآلية
     * البديلة / إبلاغ المستخدم):
     *
     *  - WHAT WORKS: the radar's DEGRADED means a usable resource EXISTS
     *    and recent evidence shows warnings (failures ≤ successes). The
     *    loop's degraded paths are REAL fallbacks (streaming/LLM degrade
     *    surfaces as Degraded results, never as silent failure).
     *  - WHAT DOES NOT WORK: DEGRADED is NOT a license for unverified
     *    execution — it applies ONLY to the checked capability itself and
     *    only when the action still has a resolvable resource behind it.
     *  - CONSTRAINTS: the proceeding action's payload carries the marker
     *    keys below so downstream surfaces can display the degraded
     *    dependency.
     *  - FALLBACK MECHANISM: the orchestrator's REPLAN loop + the economic
     *    gate's DOWNGRADE/LOCAL_FALLBACK decisions remain in force.
     *  - USER NOTIFICATION: the execution events (Degraded/ToolResult) and
     *    the decision rationale surface the state; the marker keys make it
     *    machine-readable for the tasks/execution center.
     */
    private object DegradedCapabilityProceedPolicy {
        const val WHAT_WORKS =
            "مورد قابل للاستخدام مع أدلة تحذيرات حديثة — مسار التنفيذ المتدهور حقيقي وليس فشلاً صامتاً"
        const val WHAT_DOES_NOT_WORK =
            "لا يسمح بتنفيذ بلا مورد قابل للاستخدام؛ لا يثبت اكتمال القدرة"
        const val CONSTRAINTS =
            "يُسمح للقدرة المفحوصة نفسها فقط؛ العلامة تُرفق بحمولة الفعل لعرضها لاحقاً"
        const val FALLBACK_MECHANISM =
            "حلقة REPLAN وبوابة التخفيض/الاحتياط المحلي الاقتصادية تبقيان مطبقتين"
        const val USER_NOTIFICATION =
            "أحداث التنفيذ وأسبار القرار تعرض الحالة؛ مفاتيح العلامة تجعلها قابلة للعرض ميكانيكياً"

        fun payloadFor(capability: com.example.domain.core.capability.CapabilityType): Map<String, String> = mapOf(
            "capability" to capability.code,
            "capabilityState" to "DEGRADED",
            "degradedPolicyWorks" to WHAT_WORKS,
            "degradedPolicyConstraint" to CONSTRAINTS
        )
    }

    /**
     * GOVERNANCE PHASE — capability gate: checks the radar's evidence-derived
     * operational state for EVERY capability the action's operation depends on.
     *
     * RCTEVD §4.4 — the strict matrix:
     *  - AVAILABLE → proceed.
     *  - DEGRADED → proceed ONLY under [DegradedCapabilityProceedPolicy] (the
     *    payload carries the explicit marker).
     *  - BLOCKED / FAILED / UNKNOWN / PLANNED / DISABLED / DEPRECATED / PARTIAL
     *    → explicit REPLAN naming the capability and state — an operation is
     *    never executed on a capability whose availability is unproven.
     */
    private suspend fun applyCapabilityGate(
        action: DecisionAction,
        context: DecisionContext
    ): DecisionAction {
        val radar = capabilityRadar ?: return action
        if (action.type !in CAPABILITY_GATED_ACTION_TYPES) return action

        val workspaceId = context.task.input.parameters["workspaceId"]?.toString()

        // RCTEVD §4.4 — per-operation requirements: for tool actions the
        // SPECIFIC tool's declared capabilities are verified (a write
        // operation requires FILE_WRITE), not just the generic action-type
        // capability.
        val required = requiredCapabilitiesFor(action)
        if (required.isEmpty()) return action

        for (requiredCapability in required) {
            val check = radar.checkCapability(requiredCapability, workspaceId)
            when (check.state) {
                OperationalCapabilityState.AVAILABLE -> Unit
                OperationalCapabilityState.DEGRADED -> {
                    // Proceed ONLY under the explicit policy; the payload
                    // marker keeps the degraded dependency machine-readable.
                    return action.copy(
                        payload = action.payload + DegradedCapabilityProceedPolicy.payloadFor(requiredCapability)
                    )
                }
                else -> return replanForCapability(requiredCapability, check)
            }
        }
        return action
    }

    /**
     * RCTEVD §4.4 — resolves the SPECIFIC capability set an operation
     * depends on: the action-type's generic capability, PLUS the executed
     * tool's declared capabilities for tool actions (when resolvable).
     */
    private fun requiredCapabilitiesFor(action: DecisionAction): Set<CapabilityType> {
        val generic = capabilityGatedBy(action) ?: return emptySet()
        if (action.type != DecisionActionType.EXECUTE_TOOL && action.type != DecisionActionType.SELECT_TOOL) {
            return setOf(generic)
        }
        val toolName = action.payload["toolName"]?.toString() ?: return setOf(generic)
        val declared = runCatching { toolCapabilitiesProvider?.invoke(toolName) }
            .getOrNull().orEmpty()
            .ifEmpty { declaredToolCapabilitiesFromRegistry(toolName) }
        if (declared.isEmpty()) return setOf(generic)
        return declared + generic
    }

    /**
     * RCTEVD corrective round — the tool's declared capabilities from the
     * AUTHORITATIVE resource registry (the registered tool record carries
     * tool.declaration.providedCapabilities + TOOL_EXECUTION — registration
     * truth, §4.1). The production default when no explicit
     * [toolCapabilitiesProvider] is wired; the provider remains the
     * override point.
     */
    private fun declaredToolCapabilitiesFromRegistry(toolName: String): Set<CapabilityType> =
        runCatching {
            resourceCapabilityGraph.findCandidatesByType(ResourceType.TOOL)
                .firstOrNull { it.serviceId.equals(toolName, ignoreCase = true) }
                ?.capabilities ?: emptySet()
        }.getOrDefault(emptySet())

    private fun replanForCapability(
        requiredCapability: CapabilityType,
        check: com.example.domain.core.radar.RadarCapabilityCheck
    ): DecisionAction = DecisionAction(
        type = DecisionActionType.REPLAN,
        targetId = "capability_gate_${requiredCapability.code}",
        payload = mapOf(
            "reason" to "CAPABILITY_${check.state.name}",
            "capability" to requiredCapability.code,
            "capabilityState" to check.state.name,
            "detail" to check.rationale
        )
    )

    /**
     * GOVERNANCE PHASE — the economic authorization gate (BUDGET + RATE).
     *
     * Verdict mapping (policy semantics, enforced — not decorative):
     *   DENIED            -> REPLAN with BUDGET_DENIED reason (no spend).
     *   APPROVAL_REQUIRED -> ASK_USER (pause for human approval, never a
     *                        silent spend).
     *   DOWNGRADE / LOCAL_FALLBACK -> REPLAN with an explicit reason so the
     *                        re-decided loop picks a cheaper/local candidate.
     *   WARNED / ALLOWED  -> proceed.
     */
    private suspend fun applyEconomicGate(
        action: DecisionAction,
        context: DecisionContext
    ): DecisionAction {
        val economics = economicGovernance ?: return action
        // Only actions that actually consume billable capacity need the gate.
        if (action.type !in ECONOMICALLY_GATED_ACTION_TYPES) return action

        val record = action.decisionRecord
        // STAGE 3A (DEBT-4) — ONE canonical workspace identity for BOTH
        // economic gates of this billable step: the PINNED ExecutionScope's
        // workspace (the orchestrator pins it for the whole loop; decide()
        // runs inside it). The task-supplied parameter is not an alternative
        // authority: absent -> the pinned scope governs alone; CONFLICTING ->
        // an explicit integrity error (REPLAN with WORKSPACE_IDENTITY_
        // CONFLICT), never a silent fallback to either value and never an
        // unattributed re-read. Legacy callers without a pinned scope (no
        // ExecutionScope in the coroutine context) keep the pre-3A source
        // (the task parameter) verbatim.
        val pinnedScope = kotlin.coroutines.coroutineContext[
            com.example.domain.core.execution.ExecutionScope.Key
        ]
        val pinnedWorkspaceId = com.example.domain.core.execution.WorkspaceIdentity
            .pinnedWorkspaceIdOrNull(pinnedScope)
        val taskSuppliedWorkspaceId = context.task.input.parameters["workspaceId"]?.toString()
        val workspaceId = if (pinnedScope == null) {
            taskSuppliedWorkspaceId
        } else {
            when (
                val resolution = com.example.domain.core.execution.WorkspaceIdentity
                    .resolve(pinnedWorkspaceId, taskSuppliedWorkspaceId)
            ) {
                is com.example.domain.core.execution.WorkspaceIdentity.Resolution.Canonical ->
                    resolution.workspaceId
                is com.example.domain.core.execution.WorkspaceIdentity.Resolution.Conflict -> {
                    val detail = "WORKSPACE_IDENTITY_CONFLICT: معامل المهمة يذكر مساحة عمل " +
                        "'${resolution.taskSuppliedWorkspaceId}' بينما نطاق التنفيذ المثبَّت هو " +
                        "'${resolution.pinnedWorkspaceId ?: "غير منسوب"}' — بوابة الميزانية ترفض " +
                        "خطوة تُقيَّم على ميزانيتين مختلفتين في مرحلتين."
                    return DecisionAction(
                        type = DecisionActionType.REPLAN,
                        targetId = "workspace_identity_conflict",
                        payload = mapOf(
                            "reason" to "WORKSPACE_IDENTITY_CONFLICT",
                            "detail" to detail,
                            "pinnedWorkspaceId" to (resolution.pinnedWorkspaceId ?: ""),
                            "taskSuppliedWorkspaceId" to resolution.taskSuppliedWorkspaceId
                        )
                    )
                }
            }
        }
        // Stage 1A — the canonical billable-operation identity. When the
        // orchestrator supplies the execution identity, the decide-time
        // hold is keyed by (executionId, stepIndex, attempt): the SAME
        // reservation the pre-dispatch LLM-step gate replays (one hold per
        // step, never a duplicate because the action is reconsidered) and
        // settlement settles. Legacy callers without an execution identity
        // keep the exact pre-Stage-1A `pre_{taskId}_{step}` grammar.
        val canonicalExecutionId = context.executionId
        val request = EconomicAuthorizationRequest(
            executionId = canonicalExecutionId
                ?: "pre_${context.task.id.value}_${context.task.currentStepIndex}",
            workspaceId = workspaceId,
            agentId = context.task.assignedAgentId.value,
            taskId = context.task.id.value,
            providerId = record?.providerId,
            serviceId = record?.serviceId,
            modelId = action.payload["modelId"],
            resourceId = record?.selectedResourceId?.value,
            isLocalResource = isLocalCandidate(action, context),
            expectedTotalTokens = (context.remainingTokenBudget / 4).coerceAtMost(4000),
            actionTypeCode = action.type.code,
            stepIndex = if (canonicalExecutionId != null) context.task.currentStepIndex else null,
            attempt = if (canonicalExecutionId != null) (context.executionAttempt ?: 1) else null
        )

        val result = economics.authorize(request)

        return when (result.decision) {
            EconomicGateDecision.ALLOWED, EconomicGateDecision.WARNED -> action
            EconomicGateDecision.DENIED -> DecisionAction(
                type = DecisionActionType.REPLAN,
                targetId = "economic_gate_denied",
                payload = mapOf(
                    "reason" to "BUDGET_DENIED",
                    "detail" to result.reason,
                    "policy" to (result.appliedPolicy?.name ?: "UNKNOWN")
                )
            )
            EconomicGateDecision.APPROVAL_REQUIRED -> DecisionAction(
                type = DecisionActionType.ASK_USER,
                targetId = "economic_gate_approval",
                payload = mapOf(
                    "reason" to "BUDGET_APPROVAL_REQUIRED: ${result.reason}",
                    "estimatedCostMicro" to (result.estimate.expectedCost?.amountMicro?.toString() ?: "UNKNOWN"),
                    "currency" to (result.estimate.expectedCost?.currency ?: "UNKNOWN")
                )
            )
            EconomicGateDecision.DOWNGRADE, EconomicGateDecision.LOCAL_FALLBACK -> DecisionAction(
                type = DecisionActionType.REPLAN,
                targetId = if (result.decision == EconomicGateDecision.DOWNGRADE)
                    "economic_gate_downgrade" else "economic_gate_local_fallback",
                payload = mapOf(
                    "reason" to if (result.decision == EconomicGateDecision.DOWNGRADE)
                        "BUDGET_AUTO_DOWNGRADE" else "BUDGET_AUTO_LOCAL_FALLBACK",
                    "detail" to result.reason,
                    "preferLocal" to "true"
                )
            )
        }
    }

    /** Resolves whether the action's selected LLM resource is local. */
    private fun isLocalCandidate(action: DecisionAction, context: DecisionContext): Boolean {
        val record = action.decisionRecord ?: return false
        return resourceCapabilityGraph.findCandidatesByType(
            com.example.domain.core.resource.ResourceType.LLM,
            context.networkPolicy,
            context.isNetworkAvailable
        ).any { it.resourceId.value == record.selectedResourceId.value && it.isLocal }
    }

    private val CAPABILITY_GATED_ACTION_TYPES = setOf(
        DecisionActionType.EXECUTE_STEP,
        DecisionActionType.SELECT_MODEL,
        DecisionActionType.SEARCH,
        DecisionActionType.RETRIEVE_KNOWLEDGE,
        DecisionActionType.EXECUTE_TOOL,
        DecisionActionType.SELECT_TOOL,
        DecisionActionType.EXECUTE_MCP
    )

    /**
     * Stage 1A — the action types whose dispatch the decide-time economic
     * gate authorizes (and therefore the types that can carry a hold).
     * Public so the orchestrator's post-step lifecycle decision knows which
     * steps must reach the settlement table even without a usage report
     * (a missing report must not silently bypass the lifecycle decision).
     */
    val ECONOMICALLY_GATED_ACTION_TYPES = setOf(
        DecisionActionType.EXECUTE_STEP,
        DecisionActionType.SELECT_MODEL,
        DecisionActionType.SEARCH,
        DecisionActionType.RETRIEVE_KNOWLEDGE,
        DecisionActionType.DELEGATE
    )

    private fun capabilityGatedBy(action: DecisionAction): CapabilityType? = when (action.type) {
        DecisionActionType.EXECUTE_STEP, DecisionActionType.SELECT_MODEL -> CapabilityType.LLM_GENERATION
        DecisionActionType.SEARCH -> CapabilityType.SEARCH
        DecisionActionType.RETRIEVE_KNOWLEDGE -> CapabilityType.EMBEDDING
        DecisionActionType.EXECUTE_TOOL, DecisionActionType.SELECT_TOOL -> CapabilityType.TOOL_EXECUTION
        DecisionActionType.EXECUTE_MCP -> CapabilityType.MCP_INVOCATION
        else -> null
    }

    /**
     * Enforces governance and security boundaries over the selected decision action.
     *
     * Per Phase 4 (Section 19): Fallback creates a NEW decision. It NEVER
     * silently mutates the current decision. Specifically:
     *   - OFFLINE + SEARCH → emit an explicit REPLAN with reason, not a silent
     *     RETRIEVE_KNOWLEDGE substitution that loses the original DecisionRecord.
     */
    private fun enforceGovernance(action: DecisionAction, context: DecisionContext): DecisionAction {
        // Offline policy: SEARCH is not allowed when offline. Emit an explicit
        // REPLAN instead of silently rewriting to RETRIEVE_KNOWLEDGE.
        if (context.networkPolicy == NetworkPolicy.OFFLINE && action.type == DecisionActionType.SEARCH) {
            return DecisionAction(
                type = DecisionActionType.REPLAN,
                targetId = "offline_policy_block",
                payload = mapOf(
                    "reason" to "OFFLINE_POLICY_BLOCK",
                    "originalAction" to action.type.code,
                    "originalResourceId" to (action.decisionRecord?.selectedResourceId?.value ?: action.targetId ?: "")
                )
            )
        }

        // Check tool actions with SecurityGuardService
        if ((action.type == DecisionActionType.SELECT_TOOL || action.type == DecisionActionType.EXECUTE_TOOL) && action.targetId != null) {
            val toolInput = ToolInput(
                toolName = action.targetId,
                arguments = action.payload,
                executionId = context.task.id.value
            )
            val secEvaluation = securityGuard.evaluateToolExecution(toolInput, defaultSecurityPolicy)
            if (secEvaluation.decision == SecurityDecision.DENY) {
                return DecisionAction(
                    type = DecisionActionType.ASK_USER,
                    targetId = action.targetId,
                    payload = mapOf("reason" to secEvaluation.explanation)
                )
            }
        }

        return action
    }

    /**
     * Dynamically selects the most suitable agent using CapabilityResourceGraph.
     */
    fun selectSuitableAgent(
        task: TaskDefinition,
        availableAgents: List<AgentDefinition>,
        networkPolicy: NetworkPolicy = NetworkPolicy.HYBRID,
        isNetworkAvailable: Boolean = true
    ): AgentDefinition? {
        if (availableAgents.isEmpty()) return null
        val requirements = resolveTaskRequirements(task)
        val graph = CapabilityResourceGraph(emptyList())
        val capableAgents = graph.findCapableAgents(
            requirements = requirements,
            availableAgents = availableAgents,
            networkPolicy = networkPolicy,
            isNetworkAvailable = isNetworkAvailable
        )
        return capableAgents.firstOrNull()
    }

    /**
     * Resolves task requirements using structured TaskSpecification / TaskCapabilityRequirements
     * as the authoritative source of truth, expanding transitive prerequisites.
     */
    fun resolveTaskRequirements(task: TaskDefinition): TaskCapabilityRequirements {
        // Tier 1: TaskSpecification
        task.specification?.requirements?.let { specReqs ->
            if (specReqs.requiredCapabilities.isNotEmpty() || specReqs.optionalCapabilities.isNotEmpty()) {
                val expandedRequired = CapabilityPrerequisites.resolvePrerequisites(specReqs.requiredCapabilities).resolvedCapabilities
                return specReqs.copy(requiredCapabilities = expandedRequired)
            }
        }

        // Tier 2: Existing task requirements
        val existing = task.requirements
        if (existing.requiredCapabilities.isNotEmpty() || existing.optionalCapabilities.isNotEmpty()) {
            val expandedRequired = CapabilityPrerequisites.resolvePrerequisites(existing.requiredCapabilities).resolvedCapabilities
            return existing.copy(requiredCapabilities = expandedRequired)
        }

        // Tier 3: Parameters / context variables
        val paramSpec = task.input.parameters["specification"]
        if (paramSpec is TaskSpecification && (paramSpec.requirements.requiredCapabilities.isNotEmpty() || paramSpec.requirements.optionalCapabilities.isNotEmpty())) {
            val expandedRequired = CapabilityPrerequisites.resolvePrerequisites(paramSpec.requirements.requiredCapabilities).resolvedCapabilities
            return paramSpec.requirements.copy(requiredCapabilities = expandedRequired)
        }

        val paramReqs = task.input.parameters["requirements"]
        if (paramReqs is TaskCapabilityRequirements && (paramReqs.requiredCapabilities.isNotEmpty() || paramReqs.optionalCapabilities.isNotEmpty())) {
            val expandedRequired = CapabilityPrerequisites.resolvePrerequisites(paramReqs.requiredCapabilities).resolvedCapabilities
            return paramReqs.copy(requiredCapabilities = expandedRequired)
        }

        // ------------------------------------------------------------------
        // Tier 4 (RCTEVD §5 — توحيد فهم المهمة): the ONE classifier is
        // TaskContractResolver — the SAME resolver the orchestrator binds
        // contracts from — and TaskContracts is the ONE category→requirements
        // authority. The previous second keyword classifier could CONTRADICT
        // the task contract in the same path (e.g. a coding prompt carrying a
        // CHAT contract while requirements said CODE_ENGINEERING); that is
        // structurally impossible now. Deterministic specializations (hash)
        // are ADDITIVE and labeled — they cannot contradict the contract.
        // ------------------------------------------------------------------
        val contract = taskContractResolver.resolve(
            chatMode = task.input.parameters["chatMode"]?.toString(),
            agent = null,
            rawPrompt = task.input.rawPrompt,
            isWorkflowStep = task.input.parameters["workflowStepId"] != null
        )
        val reqCaps = contract.requiredCapabilities.toMutableSet()
        val optCaps = mutableSetOf<CapabilityType>()
        val prompt = task.input.rawPrompt.lowercase()

        // ADDITIVE deterministic specializations (labeled): hash and
        // security-audit requests are purely deterministic tool computations
        // the unified contract vocabulary has no dedicated category for.
        val isHashTask = prompt.contains("hash") || prompt.contains("تجزئة") || prompt.contains("sha") || prompt.contains("md5")
        if (isHashTask) {
            reqCaps.add(CapabilityType.TOOL_EXECUTION)
            reqCaps.add(CapabilityType.HASH_COMPUTATION)
        }
        if (prompt.contains("security") || prompt.contains("أمان") || prompt.contains("audit")) {
            reqCaps.add(CapabilityType.SECURITY_AUDIT)
        }
        // A purely deterministic hash computation needs no LLM generation —
        // only when the unified classifier also agrees the prompt is
        // conversational (no actionable coding/search/file intent).
        val isConversational = contract.category == com.example.domain.core.task.TaskIntentCategory.CHAT ||
            contract.category == com.example.domain.core.task.TaskIntentCategory.QUICK_CHAT ||
            contract.category == com.example.domain.core.task.TaskIntentCategory.GENERAL_TASK
        if (isHashTask && isConversational) {
            reqCaps.remove(CapabilityType.LLM_GENERATION)
        }
        val expandedRequired = CapabilityPrerequisites.resolvePrerequisites(reqCaps).resolvedCapabilities
        return TaskCapabilityRequirements(
            requiredCapabilities = expandedRequired,
            optionalCapabilities = optCaps,
            networkRequirement = if (prompt.contains("offline") || prompt.contains("دون اتصال")) NetworkPolicy.OFFLINE else NetworkPolicy.HYBRID
        )
    }

    /**
     * Updates CBR-MDP transition beliefs and case memory upon receiving an execution observation.
     *
     * CLOSURE P0-7 (audit §5.7/D2): [nextStateAdmissibleActions] is passed
     * straight to the engine so the TD target's max Q(next state) sweeps
     * ONLY the admissible cells of the next state. The PRODUCTION loop
     * (AgentOrchestrator) supplies the governing task contract's set; null
     * keeps the legacy all-cells sweep for contract-less callers.
     */
    suspend fun recordObservation(
        state: DecisionState,
        observation: EnvironmentObservation,
        nextStateAdmissibleActions: Set<com.example.domain.core.decision.DecisionActionType>? = null
    ): DecisionState = cbrMdpEngine.processObservationAndUpdateBelief(
        state,
        observation,
        nextStateAdmissibleActions
    )

    fun getCbrMdpEngine(): CbrMdpEngine = cbrMdpEngine
}
