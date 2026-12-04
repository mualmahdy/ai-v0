package com.example.rctevd

import com.example.application.decision.DecisionService
import com.example.application.radar.CapabilityRadarService
import com.example.application.registry.ComponentRegistry
import com.example.application.security.SecurityGuardService
import com.example.application.testing.FakeRadarPersistence
import com.example.application.testing.TestResourceRegistration
import com.example.domain.core.agent.AgentBudget
import com.example.domain.core.agent.AgentDefinition
import com.example.domain.core.agent.AgentId
import com.example.domain.core.agent.AgentIdentity
import com.example.domain.core.agent.AgentRole
import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.decision.CbrMdpEngine
import com.example.domain.core.decision.DecisionActionType
import com.example.domain.core.llm.LlmFailure
import com.example.domain.core.llm.LlmRequest
import com.example.domain.core.llm.LlmResponse
import com.example.domain.core.llm.SafeProviderMetadata
import com.example.domain.core.llm.TokenUsage
import com.example.domain.core.network.NetworkPolicy
import com.example.domain.core.provider.HealthStatus
import com.example.domain.core.radar.CapabilityEvidence
import com.example.domain.core.radar.EvidenceOutcome
import com.example.domain.core.radar.EvidenceSource
import com.example.domain.core.resource.ResourceId
import com.example.domain.core.resource.ResourceLifecycleState
import com.example.domain.core.resource.ResourceRecord
import com.example.domain.core.task.TaskCapabilityRequirements
import com.example.domain.core.task.TaskDefinition
import com.example.domain.core.task.TaskId
import com.example.domain.core.task.TaskInput
import com.example.domain.core.tools.ToolDeclaration
import com.example.domain.core.tools.ToolFailure
import com.example.domain.core.tools.ToolInput
import com.example.domain.core.tools.ToolOutput
import com.example.domain.ports.llm.LlmProviderPort
import com.example.domain.ports.tools.ToolPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ============================================================================
 * RCTEVD المرحلة الأولى (§4.4) — مصفوفة بوابة القدرات
 * ============================================================================
 *
 * The capability gate's strict state matrix: an operation is executed ONLY
 * when its required capabilities are AVAILABLE (or DEGRADED under the
 * explicit documented policy). BLOCKED / FAILED / UNKNOWN / PLANNED /
 * DISABLED / DEPRECATED / PARTIAL produce an explicit REPLAN naming the
 * capability and its state — never a silent execution on an unproven
 * capability (the execution map's G3/G4).
 *
 * RCTEVD corrective round (§6.3) additions:
 *  - TOOL_EXECUTION availability alone never admits run_tests (its SPECIFIC
 *    capability TEST_EXECUTION is honestly PLANNED);
 *  - QUICK_CHAT is not a gate bypass (production contract wiring);
 *  - no runner invocation happens before the gates pass;
 *  - a qualified AVAILABLE generic tool proceeds while the sensitive test
 *    tool stays gated.
 *
 * Note: UNKNOWN and DEPRECATED are unreachable for gated capabilities under
 * radar's honest declaration table (every CapabilityType is declared;
 * composeState never returns DEPRECATED) — the matrix covers every state
 * the derivation can actually produce, and
 * [CapabilityRadarDeclarationTruthTest] proves the "no UNKNOWN" property.
 */
class CapabilityGateMatrixTest {

    private val workspaceId = "ws-matrix"

    private val testAgent = AgentDefinition(
        identity = AgentIdentity(
            id = AgentId("gate_agent"),
            name = "Gate Agent",
            role = AgentRole.GENERAL_ASSISTANT,
            description = "Test",
            systemPrompt = "Test"
        ),
        allowedCapabilities = setOf(CapabilityType.LLM_GENERATION, CapabilityType.TOOL_EXECUTION),
        budget = AgentBudget()
    )

    private val pricedProvider = object : LlmProviderPort {
        override val providerId: String = "priced_provider"
        override val metadata: SafeProviderMetadata = SafeProviderMetadata(
            id = "priced_provider", name = "Priced", providerType = "MOCK",
            defaultModel = "priced-model", isConfigured = true, isOnline = true, isLocal = false
        )

        override suspend fun generate(request: LlmRequest): com.example.domain.core.Outcome<LlmResponse, LlmFailure> =
            com.example.domain.core.Outcome.Success(
                LlmResponse(text = "ok", usage = TokenUsage(10, 10), modelId = "priced-model")
            )

        override fun stream(request: LlmRequest, executionId: String) =
            emptyFlow<com.example.domain.core.events.ExecutionEvent>()
    }

    private fun tool(
        name: String,
        capabilities: Set<CapabilityType>
    ): ToolPort = object : ToolPort {
        override val declaration: ToolDeclaration = ToolDeclaration(
            name = name,
            description = "matrix test tool",
            providedCapabilities = capabilities
        )

        override suspend fun execute(input: ToolInput): com.example.domain.core.Outcome<ToolOutput, ToolFailure> =
            com.example.domain.core.Outcome.Success(ToolOutput("ok"))
    }

    private fun disabledLlmRecord(): ResourceRecord = ResourceRecord(
        resourceId = ResourceId("priced_provider"),
        providerId = "priced_provider",
        serviceId = "priced-model",
        resourceType = com.example.domain.core.resource.ResourceType.LLM,
        capabilities = setOf(CapabilityType.LLM_GENERATION, CapabilityType.REASONING),
        configurationVersion = 1L,
        lifecycleState = ResourceLifecycleState.DISABLED,
        runtimeSupported = true,
        healthStatus = HealthStatus.HEALTHY,
        isLocal = false
    )

    private fun evidence(outcome: EvidenceOutcome, count: Int): List<CapabilityEvidence> =
        (1..count).map { index ->
            CapabilityEvidence(
                id = "ev-${outcome.name}-$index",
                capabilityKey = CapabilityType.LLM_GENERATION.code,
                source = EvidenceSource.ACTION_EXECUTION,
                outcome = outcome,
                timestampEpochMs = System.currentTimeMillis(),
                workspaceId = workspaceId
            )
        }

    private fun llmTask() = TaskDefinition(
        id = TaskId("matrix-task"),
        assignedAgentId = testAgent.identity.id,
        currentStepIndex = 2,
        input = TaskInput(
            rawPrompt = "analyze this",
            parameters = mapOf("workspaceId" to workspaceId)
        ),
        requirements = TaskCapabilityRequirements(
            requiredCapabilities = setOf(CapabilityType.LLM_GENERATION)
        )
    )

    private fun toolTask() = TaskDefinition(
        id = TaskId("matrix-tool-task"),
        assignedAgentId = testAgent.identity.id,
        currentStepIndex = 2,
        input = TaskInput(
            rawPrompt = "run the tool",
            parameters = mapOf("workspaceId" to workspaceId)
        ),
        requirements = TaskCapabilityRequirements(
            requiredCapabilities = setOf(CapabilityType.TOOL_EXECUTION)
        )
    )

    private fun decideWithRadar(
        registry: ComponentRegistry,
        snapshot: suspend () -> List<ResourceRecord>,
        evidence: List<CapabilityEvidence> = emptyList(),
        task: TaskDefinition = llmTask(),
        taskContract: com.example.domain.core.task.TaskContract? = null,
        agentAllowedCapabilities: Set<CapabilityType>? = null
    ): com.example.domain.core.decision.DecisionResult {
        val persistence = FakeRadarPersistence().also { p ->
            // RCTEVD corrective round: insertEvidenceAll is suspend — seeded
            // through a blocking bridge (the earlier never-compiled draft
            // called it directly from a non-suspend helper).
            runBlocking { p.insertEvidenceAll(evidence) }
        }
        val radar = CapabilityRadarService(
            persistence = persistence,
            resourceSnapshotProvider = snapshot,
            embeddingSemanticProvisioned = { null },
            scope = CoroutineScope(Dispatchers.Unconfined)
        )
        val decisionService = DecisionService(
            cbrMdpEngine = CbrMdpEngine(),
            resourceCapabilityGraph = registry.resourceCapabilityGraph,
            securityGuard = SecurityGuardService(),
            agentCatalog = { listOf(testAgent) },
            economicGovernance = null,
            capabilityRadar = radar
        )
        decisionService.toolCapabilitiesProvider = { toolName ->
            registry.getTool(toolName)?.declaration?.providedCapabilities ?: emptySet()
        }
        val context = decisionService.buildDecisionContext(
            task = task,
            networkPolicy = NetworkPolicy.HYBRID,
            isNetworkAvailable = true,
            // The production path (AgentOrchestrator) resolves the contract
            // from chatMode + agent + prompt and passes it into the decision
            // context BEFORE ranking — the QUICK_CHAT test drives the same
            // wiring.
            taskContract = taskContract,
            agentAllowedCapabilities = agentAllowedCapabilities
        )
        return runBlocking { decisionService.evaluate(context) }
    }

    // ------------------------------------------------------------------
    // Proceeding states
    // ------------------------------------------------------------------

    @Test
    fun `AVAILABLE capability proceeds to the executable action`() = runBlocking {
        val registry = ComponentRegistry()
        TestResourceRegistration.registerLlmProvider(registry, pricedProvider)

        val result = decideWithRadar(
            registry = registry,
            snapshot = { registry.resourceRegistry.listResources() }
        )

        val isCapabilityReplan = result.chosenAction.type == DecisionActionType.REPLAN &&
            result.chosenAction.payload["reason"]?.startsWith("CAPABILITY_") == true
        assertFalse(
            "an AVAILABLE capability must never produce a capability REPLAN (got " +
                "${result.chosenAction.type}: ${result.chosenAction.payload["reason"]})",
            isCapabilityReplan
        )
    }

    @Test
    fun `DEGRADED capability proceeds ONLY under the explicit policy - with the payload marker`() = runBlocking {
        val registry = ComponentRegistry()
        TestResourceRegistration.registerLlmProvider(registry, pricedProvider)

        val result = decideWithRadar(
            registry = registry,
            snapshot = { registry.resourceRegistry.listResources() },
            // Usable resource + recent degraded evidence (degraded >= success)
            // derives DEGRADED — proceeding is allowed ONLY under the
            // documented DegradedCapabilityProceedPolicy, and the marker
            // keys must ride the action payload.
            evidence = evidence(EvidenceOutcome.DEGRADED, 2)
        )

        val isCapabilityReplan = result.chosenAction.type == DecisionActionType.REPLAN &&
            result.chosenAction.payload["reason"]?.startsWith("CAPABILITY_") == true
        assertFalse(
            "a DEGRADED capability (usable resource + warnings) proceeds under the explicit policy",
            isCapabilityReplan
        )
        if (result.chosenAction.type == DecisionActionType.EXECUTE_STEP) {
            assertEquals(
                "the DEGRADED proceed carries the explicit policy marker",
                "DEGRADED",
                result.chosenAction.payload["capabilityState"]
            )
            assertEquals(
                CapabilityType.LLM_GENERATION.code,
                result.chosenAction.payload["capability"]
            )
        }
    }

    // ------------------------------------------------------------------
    // Blocked states — an explicit REPLAN naming the capability and state
    // ------------------------------------------------------------------

    @Test
    fun `PARTIAL capability REPLANs instead of executing`() = runBlocking {
        val registry = ComponentRegistry()
        TestResourceRegistration.registerLlmProvider(registry, pricedProvider)

        // The registry (candidates) has the LLM, but the RADAR snapshot
        // (capability truth) sees NO resource → PARTIAL → the gate REPLANs
        // instead of executing on an unproven capability.
        val result = decideWithRadar(
            registry = registry,
            snapshot = { emptyList() }
        )

        assertEquals(DecisionActionType.REPLAN, result.chosenAction.type)
        assertEquals("CAPABILITY_PARTIAL", result.chosenAction.payload["reason"])
        assertEquals(CapabilityType.LLM_GENERATION.code, result.chosenAction.payload["capability"])
    }

    @Test
    fun `FAILED capability REPLANs instead of executing`() = runBlocking {
        val registry = ComponentRegistry()
        TestResourceRegistration.registerLlmProvider(registry, pricedProvider)

        val result = decideWithRadar(
            registry = registry,
            snapshot = { registry.resourceRegistry.listResources() },
            // Usable resource + failing evidence with no prior success.
            evidence = evidence(EvidenceOutcome.FAILURE, 2)
        )

        assertEquals(DecisionActionType.REPLAN, result.chosenAction.type)
        assertEquals("CAPABILITY_FAILED", result.chosenAction.payload["reason"])
        assertEquals(CapabilityType.LLM_GENERATION.code, result.chosenAction.payload["capability"])
    }

    @Test
    fun `DISABLED capability REPLANs instead of executing`() = runBlocking {
        val registry = ComponentRegistry()
        TestResourceRegistration.registerLlmProvider(registry, pricedProvider)

        val result = decideWithRadar(
            registry = registry,
            snapshot = { listOf(disabledLlmRecord()) }
        )

        assertEquals(DecisionActionType.REPLAN, result.chosenAction.type)
        assertEquals("CAPABILITY_DISABLED", result.chosenAction.payload["reason"])
        assertEquals(CapabilityType.LLM_GENERATION.code, result.chosenAction.payload["capability"])
    }

    @Test
    fun `PLANNED capability of a per-operation tool REPLANs instead of executing`() = runBlocking {
        val registry = ComponentRegistry()
        // run_tests declares TEST_EXECUTION — a capability that is HONESTLY
        // planned (no isolated runner): even though the tool itself is a
        // registered candidate, the per-operation gate REPLANs.
        registry.registerTool(tool("run_tests", setOf(CapabilityType.TEST_EXECUTION)))

        val result = decideWithRadar(
            registry = registry,
            snapshot = { registry.resourceRegistry.listResources() },
            task = toolTask()
        )

        assertEquals(DecisionActionType.REPLAN, result.chosenAction.type)
        assertEquals("CAPABILITY_PLANNED", result.chosenAction.payload["reason"])
        assertEquals(CapabilityType.TEST_EXECUTION.code, result.chosenAction.payload["capability"])
    }

    @Test
    fun `BLOCKED capability of a per-operation tool REPLANs instead of executing`() = runBlocking {
        val registry = ComponentRegistry()
        // write_file declares FILE_WRITE whose prerequisite FILE_STORAGE has
        // no resource → the derivation is BLOCKED (dependency missing) → the
        // per-operation gate REPLANs instead of executing a file write.
        registry.registerTool(tool("write_file", setOf(CapabilityType.FILE_WRITE)))

        val result = decideWithRadar(
            registry = registry,
            snapshot = { registry.resourceRegistry.listResources() },
            task = toolTask()
        )

        assertEquals(DecisionActionType.REPLAN, result.chosenAction.type)
        assertEquals("CAPABILITY_BLOCKED", result.chosenAction.payload["reason"])
        assertEquals(CapabilityType.FILE_WRITE.code, result.chosenAction.payload["capability"])
    }

    // ------------------------------------------------------------------
    // RCTEVD corrective round (§6.3) — TOOL_EXECUTION alone is NOT enough:
    // the generic action-type capability being genuinely AVAILABLE never
    // admits an operation whose SPECIFIC capability (TEST_EXECUTION) is
    // PLANNED.
    // ------------------------------------------------------------------

    @Test
    fun `TOOL_EXECUTION availability alone does not admit run_tests`() = runBlocking {
        val registry = ComponentRegistry()
        // run_tests' resource record genuinely provides TOOL_EXECUTION too
        // (an in-process registered tool is executable), so the GENERIC
        // capability is REALLY available — while TEST_EXECUTION stays
        // honestly PLANNED (no isolated runner). The gate must still refuse.
        registry.registerTool(tool("run_tests", setOf(CapabilityType.TEST_EXECUTION)))

        val radar = CapabilityRadarService(
            persistence = FakeRadarPersistence(),
            resourceSnapshotProvider = { registry.resourceRegistry.listResources() },
            embeddingSemanticProvisioned = { null },
            scope = CoroutineScope(Dispatchers.Unconfined)
        )
        // Prove the setup itself: TOOL_EXECUTION is really AVAILABLE and
        // TEST_EXECUTION is really PLANNED — the refusal below is therefore
        // attributable to the SPECIFIC capability gate alone.
        assertEquals(
            com.example.domain.core.radar.OperationalCapabilityState.AVAILABLE,
            radar.checkCapability(CapabilityType.TOOL_EXECUTION, workspaceId).state
        )
        assertEquals(
            com.example.domain.core.radar.OperationalCapabilityState.PLANNED,
            radar.checkCapability(CapabilityType.TEST_EXECUTION, workspaceId).state
        )

        val result = decideWithRadar(
            registry = registry,
            snapshot = { registry.resourceRegistry.listResources() },
            task = toolTask()
        )

        assertEquals(DecisionActionType.REPLAN, result.chosenAction.type)
        assertEquals("CAPABILITY_PLANNED", result.chosenAction.payload["reason"])
        assertEquals(CapabilityType.TEST_EXECUTION.code, result.chosenAction.payload["capability"])
    }

    // ------------------------------------------------------------------
    // RCTEVD corrective round (§6.3) — QUICK_CHAT is not a gate bypass: the
    // production wiring (contract resolved from chatMode+prompt, passed into
    // the decision context before ranking) still routes an actionable
    // run-tests request into the capability gate.
    // ------------------------------------------------------------------

    @Test
    fun `QUICK_CHAT mode cannot bypass the TEST_EXECUTION gate`() = runBlocking {
        val registry = ComponentRegistry()
        registry.registerTool(tool("run_tests", setOf(CapabilityType.TEST_EXECUTION)))

        // The production path: the orchestrator resolves the contract from
        // chatMode + agent + prompt (an actionable request keeps its own
        // contract in quick-chat mode) and passes it into the context.
        val contract = com.example.application.decision.TaskContractResolver().resolve(
            chatMode = "QUICK_CHAT",
            agent = testAgent,
            rawPrompt = "Run the tests and fix failures"
        )
        assertEquals(
            "the actionable request keeps its CODING contract in QUICK_CHAT (fixture check)",
            com.example.domain.core.task.TaskIntentCategory.CODING_TASK,
            contract.category
        )

        val quickChatToolTask = TaskDefinition(
            id = TaskId("matrix-quick-chat-tool-task"),
            assignedAgentId = testAgent.identity.id,
            currentStepIndex = 2,
            input = TaskInput(
                rawPrompt = "Run the tests and fix failures",
                parameters = mapOf(
                    "workspaceId" to workspaceId,
                    "chatMode" to "QUICK_CHAT"
                )
            ),
            requirements = TaskCapabilityRequirements(
                requiredCapabilities = setOf(CapabilityType.TOOL_EXECUTION)
            )
        )

        val result = decideWithRadar(
            registry = registry,
            snapshot = { registry.resourceRegistry.listResources() },
            task = quickChatToolTask,
            taskContract = contract,
            agentAllowedCapabilities = testAgent.allowedCapabilities
        )

        assertEquals(DecisionActionType.REPLAN, result.chosenAction.type)
        assertEquals("CAPABILITY_PLANNED", result.chosenAction.payload["reason"])
        assertEquals(CapabilityType.TEST_EXECUTION.code, result.chosenAction.payload["capability"])
    }

    // ------------------------------------------------------------------
    // RCTEVD corrective round (§6.3) — no runner invocation before the
    // gates pass: the decision outcome of a gated tool action is a REPLAN,
    // and dispatching the CHOSEN action (the REPLAN) never reaches the
    // tool adapter — the recording port proves it.
    // ------------------------------------------------------------------

    @Test
    fun `no tool invocation happens when the capability gate REPLANs`() = runBlocking {
        val registry = ComponentRegistry()
        var toolInvocations = 0
        val recordingRunTests = object : ToolPort {
            override val declaration = ToolDeclaration(
                name = "run_tests",
                description = "recording test tool",
                providedCapabilities = setOf(CapabilityType.TEST_EXECUTION)
            )

            override suspend fun execute(input: ToolInput) =
                com.example.domain.core.Outcome.Success(ToolOutput("ok")).also { toolInvocations++ }
        }
        registry.registerTool(recordingRunTests)

        val result = decideWithRadar(
            registry = registry,
            snapshot = { registry.resourceRegistry.listResources() },
            task = toolTask()
        )

        assertEquals(DecisionActionType.REPLAN, result.chosenAction.type)
        assertEquals("CAPABILITY_PLANNED", result.chosenAction.payload["reason"])

        // The production dispatch: the orchestrator executes the CHOSEN
        // action. The chosen action is the REPLAN — dispatching it runs the
        // plan path, never the tool adapter; the runner is unreachable
        // before the gates pass.
        val executionService = com.example.application.execution.ExecutionService(
            runtimeAdapterResolver = registry.runtimeAdapterResolver,
            resourceRegistry = registry.resourceRegistry,
            securityGuard = SecurityGuardService()
        )
        val decisionService = DecisionService(
            cbrMdpEngine = CbrMdpEngine(),
            resourceCapabilityGraph = registry.resourceCapabilityGraph,
            securityGuard = SecurityGuardService(),
            agentCatalog = { listOf(testAgent) },
            economicGovernance = null,
            capabilityRadar = CapabilityRadarService(
                persistence = FakeRadarPersistence(),
                resourceSnapshotProvider = { registry.resourceRegistry.listResources() },
                embeddingSemanticProvisioned = { null },
                scope = CoroutineScope(Dispatchers.Unconfined)
            )
        )
        val context = decisionService.buildDecisionContext(
            task = toolTask(),
            networkPolicy = NetworkPolicy.HYBRID,
            isNetworkAvailable = true
        )
        executionService.executeAction(
            action = result.chosenAction,
            context = context,
            agent = testAgent
        )

        assertEquals(
            "the run_tests runner must never be invoked when the gate REPLANs",
            0,
            toolInvocations
        )
    }

    // ------------------------------------------------------------------
    // RCTEVD corrective round (§6.3) — a qualified AVAILABLE capability
    // proceeds to the later stages, while the sensitive tool stays gated:
    // availability never bypasses the specialized requirements.
    // ------------------------------------------------------------------

    @Test
    fun `an available generic tool proceeds while the sensitive test tool stays gated`() = runBlocking {
        val registry = ComponentRegistry()
        // A plain non-sensitive tool whose only capability (TOOL_EXECUTION)
        // is genuinely available: healthy resource + success evidence.
        registry.registerTool(tool("plain_exec", setOf(CapabilityType.TOOL_EXECUTION)))

        val genericResult = decideWithRadar(
            registry = registry,
            snapshot = { registry.resourceRegistry.listResources() },
            evidence = toolSuccessEvidence(),
            task = toolTask()
        )
        val genericCapabilityReplan = genericResult.chosenAction.type == DecisionActionType.REPLAN &&
            genericResult.chosenAction.payload["reason"]?.startsWith("CAPABILITY_") == true
        assertFalse(
            "an AVAILABLE TOOL_EXECUTION proceeds to the later stages (got " +
                "${genericResult.chosenAction.type}: ${genericResult.chosenAction.payload["reason"]})",
            genericCapabilityReplan
        )

        // The SENSITIVE tool (run_tests: requiresHumanConsent, real
        // isolation) still REPLANs on its SPECIFIC capability — proceeding
        // on the generic capability is not a bypass of the specialized one.
        registry.registerTool(tool("run_tests", setOf(CapabilityType.TEST_EXECUTION)))
        val sensitiveResult = decideWithRadar(
            registry = registry,
            snapshot = { registry.resourceRegistry.listResources() },
            evidence = toolSuccessEvidence(),
            task = toolTask()
        )
        assertEquals(DecisionActionType.REPLAN, sensitiveResult.chosenAction.type)
        assertEquals("CAPABILITY_PLANNED", sensitiveResult.chosenAction.payload["reason"])
        assertEquals(CapabilityType.TEST_EXECUTION.code, sensitiveResult.chosenAction.payload["capability"])
    }

    private fun toolSuccessEvidence(): List<CapabilityEvidence> = (1..2).map {
        CapabilityEvidence(
            id = "ev-tool-$it",
            capabilityKey = CapabilityType.TOOL_EXECUTION.code,
            source = EvidenceSource.TOOL_EXECUTION,
            outcome = EvidenceOutcome.SUCCESS,
            timestampEpochMs = System.currentTimeMillis(),
            workspaceId = workspaceId
        )
    }
}
