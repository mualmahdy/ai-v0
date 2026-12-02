package com.example.convergence

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.application.execution.ExecutionContextCodec
import com.example.application.execution.ExecutionInspectionService
import com.example.domain.core.agent.AgentId
import com.example.domain.core.agent.AgentRole
import com.example.domain.core.execution.CanonicalExecutionContext
import com.example.domain.core.task.TaskId
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.entities.ActionIntentEntity
import com.example.infrastructure.persistence.entities.AgentDefinitionEntity
import com.example.infrastructure.persistence.entities.ArtifactEntity
import com.example.infrastructure.persistence.entities.ConversationSessionEntity
import com.example.infrastructure.persistence.entities.CostLedgerEntryEntity
import com.example.infrastructure.persistence.entities.ExecutionTraceNodeEntity
import com.example.infrastructure.persistence.entities.HumanApprovalRequestEntity
import com.example.infrastructure.persistence.entities.ProjectEntity
import com.example.infrastructure.persistence.entities.TaskEntity
import com.example.infrastructure.persistence.entities.ToolAuditEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * ============================================================================
 * ExecutionInspectionServiceTest — D-FIW-8 (FIW Stage 4 acceptance)
 * ============================================================================
 *
 * Proves the unified execution center's aggregation over REAL in-memory
 * Room: every dimension (identity/context/agent/session/project, steps,
 * trace, tool audit, approvals, usage + cost, artifacts) is exactly what
 * the DB holds for that executionId — and the honesty rules hold:
 *
 *  - UNKNOWN cost rows are COUNTED, never summed into a number;
 *  - a task without a decodable canonical context keeps honest nulls
 *    (no guessed session/project/executionId);
 *  - artifact reads are workspace-AUTHORIZED (a foreign workspace's
 *    artifact is indistinguishable from nonexistent);
 *  - an unknown task id is an honest not-found (null).
 */
@RunWith(RobolectricTestRunner::class)
class ExecutionInspectionServiceTest {

    private lateinit var db: AppDatabase
    private lateinit var service: ExecutionInspectionService

    private val workspaceId = "ws-exec-center"
    private val taskId = "task_exec_1"
    private val executionId = "exec_center_1"
    private val sessionId = "sess_exec_1"
    private val agentId = "agent_exec_1"
    private val projectId = 77L

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        service = ExecutionInspectionService(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun contextJson(): String = ExecutionContextCodec.encode(
        CanonicalExecutionContext(
            executionId = executionId,
            taskId = TaskId(taskId),
            workspaceId = workspaceId,
            projectId = projectId,
            sessionId = sessionId,
            agentId = AgentId(agentId),
            agentRole = AgentRole.GENERAL_ASSISTANT,
            modelId = "model-x",
            parentTaskId = null,
            delegationDepth = 0,
            attempt = 2,
            startedAtEpochMs = 1_700_000_000_000
        )
    )

    private suspend fun seedFullExecution() {
        db.projectDao().insertProject(
            ProjectEntity(
                id = projectId,
                name = "مشروع المركز",
                description = "مركز التنفيذ",
                rootPath = "/tmp/proj77",
                createdAtEpochMs = 1_700_000_000_000,
                updatedAtEpochMs = 1_700_000_000_000
            )
        )
        db.conversationSessionDao().upsert(
            ConversationSessionEntity(
                sessionId = sessionId,
                workspaceId = workspaceId,
                title = "محادثة المركز",
                mode = "QUICK_CHAT",
                projectId = projectId,
                createdAtEpochMs = 1_700_000_000_000,
                lastActiveAtEpochMs = 1_700_000_000_500
            )
        )
        db.agentDefinitionDao().upsertAgent(
            AgentDefinitionEntity(
                id = agentId,
                name = "وكيل المركز",
                role = "GENERAL_ASSISTANT",
                description = "d",
                systemPrompt = "p",
                capabilitiesJson = "[\"LLM_GENERATION\"]",
                workspaceScopeJson = "[\"$workspaceId\"]",
                maxTokens = 30000,
                enabled = true,
                version = 1,
                origin = "PLANNER",
                createdAtEpochMs = 1_700_000_000_000,
                updatedAtEpochMs = 1_700_000_000_000
            )
        )
        db.taskDao().insertOrUpdateTask(
            TaskEntity(
                id = taskId,
                assignedAgentId = agentId,
                rawPrompt = "نفّذ المهمة",
                lifecycleState = "COMPLETED",
                autonomyPolicy = "SUPERVISED",
                resultSummary = "اكتملت",
                goal = "نفّذ المهمة",
                totalTokensConsumed = 1500,
                durationMs = 4200,
                createdAtEpochMs = 1_700_000_000_000,
                updatedAtEpochMs = 1_700_000_000_500,
                executionContextJson = contextJson(),
                workspaceId = workspaceId,
                projectId = projectId
            )
        )
        db.actionIntentDao().insertIntent(
            ActionIntentEntity(
                executionId = executionId,
                actionKey = "op1",
                actionType = "EXECUTE_LLM",
                targetId = "model-x",
                stepIndex = 0,
                state = "COMPLETED",
                outputFingerprint = "f1",
                outputSummary = "أُنجزت الخطوة الأولى",
                createdAtEpochMs = 1,
                updatedAtEpochMs = 2
            )
        )
        db.actionIntentDao().insertIntent(
            ActionIntentEntity(
                executionId = executionId,
                actionKey = "op2",
                actionType = "EXECUTE_TOOL",
                targetId = "run_code",
                stepIndex = 1,
                state = "FAILED",
                outputFingerprint = null,
                outputSummary = "فشلت الأداة",
                createdAtEpochMs = 3,
                updatedAtEpochMs = 4
            )
        )
        db.executionTraceDao().insert(
            ExecutionTraceNodeEntity(
                executionId = executionId,
                stepIndex = 0,
                actionType = "STARTED",
                targetResourceId = null,
                agentId = agentId,
                startedAtEpochMs = 1,
                completedAtEpochMs = 2,
                durationMs = 1,
                outcome = "SUCCESS",
                summary = "بدأ التنفيذ",
                observationSummary = null,
                workspaceId = workspaceId
            )
        )
        db.toolAuditDao().insert(
            ToolAuditEntity(
                toolName = "read_file",
                toolVersion = "1",
                executionId = executionId,
                callerAgentId = agentId,
                workspaceId = workspaceId,
                argumentsHash = "h",
                outcome = "SUCCESS",
                failureCode = null,
                durationMs = 25,
                tokenCostEstimate = 0,
                occurredAtEpochMs = 5
            )
        )
        db.humanApprovalRequestDao().upsert(
            HumanApprovalRequestEntity(
                approvalId = "apr1",
                executionId = executionId,
                toolName = "delete_file",
                riskLevel = "HIGH",
                prompt = "حذف ملف؟",
                justification = "j",
                requestedAtEpochMs = 10,
                expiresAtEpochMs = 60_000,
                resolution = "PENDING",
                resolvedBy = null,
                resolvedAtEpochMs = null
            )
        )
        db.humanApprovalRequestDao().upsert(
            HumanApprovalRequestEntity(
                approvalId = "apr2",
                executionId = executionId,
                toolName = "write_file",
                riskLevel = "MEDIUM",
                prompt = "كتابة؟",
                justification = "j",
                requestedAtEpochMs = 11,
                expiresAtEpochMs = 60_000,
                resolution = "APPROVED",
                resolvedBy = "user",
                resolvedAtEpochMs = 12
            )
        )
        db.costLedgerEntryDao().insert(
            CostLedgerEntryEntity(
                id = "cle1",
                executionId = executionId,
                taskId = taskId,
                workspaceId = workspaceId,
                agentId = agentId,
                providerId = "prov",
                serviceId = "svc",
                modelId = "model-x",
                resourceId = "res",
                inputTokens = 1000,
                outputTokens = 500,
                cachedTokens = 0,
                totalTokens = 1500,
                isEstimate = false,
                appliedInputPriceMicroPerMillion = 1_000_000,
                appliedOutputPriceMicroPerMillion = 2_000_000,
                appliedCachedInputPriceMicroPerMillion = null,
                appliedPricingVersion = "v1",
                costAmountMicro = 2_000_000,
                currency = "USD",
                costStatus = "ACTUAL",
                billingClass = "PAID",
                timestampEpochMs = 20
            )
        )
        db.costLedgerEntryDao().insert(
            CostLedgerEntryEntity(
                id = "cle2",
                executionId = executionId,
                taskId = taskId,
                workspaceId = workspaceId,
                agentId = agentId,
                providerId = "prov",
                serviceId = "svc",
                modelId = "model-x",
                resourceId = "res",
                inputTokens = 10,
                outputTokens = 5,
                cachedTokens = 0,
                totalTokens = 15,
                isEstimate = true,
                appliedInputPriceMicroPerMillion = null,
                appliedOutputPriceMicroPerMillion = null,
                appliedCachedInputPriceMicroPerMillion = null,
                appliedPricingVersion = null,
                costAmountMicro = null,
                currency = "USD",
                costStatus = "UNKNOWN",
                billingClass = "PAID",
                timestampEpochMs = 21
            )
        )
        db.artifactDao().upsert(
            ArtifactEntity(
                id = "art-exec-1",
                workspaceId = workspaceId,
                projectId = projectId,
                sessionId = sessionId,
                taskId = null,
                executionId = executionId,
                type = "FILE",
                name = "الناتج التنفيذي.md",
                mimeType = "text/markdown",
                sizeBytes = 100,
                storageUri = "generated/exec_out.md",
                createdAtEpochMs = 30,
                updatedAtEpochMs = 30
            )
        )
        db.artifactDao().upsert(
            ArtifactEntity(
                id = "art-task-1",
                workspaceId = workspaceId,
                projectId = projectId,
                sessionId = null,
                taskId = taskId,
                executionId = null,
                type = "FILE",
                name = "ملف الأداة.txt",
                mimeType = "text/plain",
                sizeBytes = 40,
                storageUri = "notes/tool.txt",
                createdAtEpochMs = 31,
                updatedAtEpochMs = 31
            )
        )
        // A FOREIGN-workspace artifact with the same executionId must be
        // invisible to this workspace's inspection (sibling isolation).
        db.artifactDao().upsert(
            ArtifactEntity(
                id = "art-foreign",
                workspaceId = "ws-other",
                projectId = 999,
                sessionId = null,
                taskId = taskId,
                executionId = executionId,
                type = "FILE",
                name = "intruder.txt",
                mimeType = "text/plain",
                sizeBytes = 5,
                storageUri = "x/evil.txt",
                createdAtEpochMs = 32,
                updatedAtEpochMs = 32
            )
        )
    }

    @Test
    fun `aggregates every recorded dimension of one execution`() = runBlocking {
        seedFullExecution()
        val snap = service.executionDetail(taskId)
        assertNotNull(snap)
        snap ?: return@runBlocking

        assertEquals(taskId, snap.task.id)
        assertEquals(executionId, snap.executionId)
        assertEquals(2, snap.context?.attempt)
        assertEquals("وكيل المركز", snap.agentName)
        assertEquals("GENERAL_ASSISTANT", snap.agentRole)
        assertEquals("محادثة المركز", snap.sessionTitle)
        assertEquals("مشروع المركز", snap.projectName)
        assertFalse(snap.isLive)
        assertEquals(2, snap.steps.size)
        assertEquals("COMPLETED", snap.steps[0].state)
        assertEquals("FAILED", snap.steps[1].state)
        assertEquals(1, snap.trace.size)
        assertEquals(1, snap.toolAudits.size)
        assertEquals("read_file", snap.toolAudits[0].toolName)
        assertEquals(2, snap.approvals.size)
        assertEquals("PENDING", snap.approvals[0].resolution) // pending first
        assertEquals(2, snap.ledger.size)
        assertEquals("model-x", snap.ledger[0].modelId)
        assertEquals(2, snap.artifacts.size) // the foreign one is invisible
        assertTrue(snap.artifacts.all { it.workspaceId == workspaceId })
    }

    @Test
    fun `unknown cost entries are counted never summed`() = runBlocking {
        seedFullExecution()
        val snap = service.executionDetail(taskId)
        assertTrue(snap != null)
        snap ?: return@runBlocking
        assertEquals(2_000_000L, snap.knownCostMicro)
        assertEquals("USD", snap.knownCostCurrency)
        assertEquals(1, snap.unknownCostEntries)
    }

    @Test
    fun `a task without canonical context stays honest`() = runBlocking {
        db.agentDefinitionDao().upsertAgent(
            AgentDefinitionEntity(
                id = "agent_legacy", name = "وكيل قديم", role = "CODER",
                description = "d", systemPrompt = "p",
                capabilitiesJson = "[]", workspaceScopeJson = "[]",
                maxTokens = 1000, enabled = true, version = 1, origin = "PLANNER",
                createdAtEpochMs = 1, updatedAtEpochMs = 1
            )
        )
        db.taskDao().insertOrUpdateTask(
            TaskEntity(
                id = "task_legacy",
                assignedAgentId = "agent_legacy",
                rawPrompt = "قديمة",
                lifecycleState = "FAILED",
                autonomyPolicy = "SUPERVISED",
                resultSummary = null,
                createdAtEpochMs = 1,
                updatedAtEpochMs = 1,
                executionContextJson = null,
                workspaceId = workspaceId
            )
        )
        val snap = service.executionDetail("task_legacy")
        assertNotNull(snap)
        snap ?: return@runBlocking
        assertNull(snap.context)
        assertNull(snap.executionId)
        assertNull(snap.sessionTitle)
        assertNull(snap.projectName)
        assertEquals("وكيل قديم", snap.agentName) // from the task row itself
        assertTrue(snap.steps.isEmpty())
        assertTrue(snap.ledger.isEmpty())
        assertNull(snap.knownCostMicro)
        assertEquals(0, snap.unknownCostEntries)
    }

    @Test
    fun `an unknown task id is an honest not-found`() = runBlocking {
        assertNull(service.executionDetail("does-not-exist"))
    }

    @Test
    fun `pending approvals sort ahead of resolved history`() = runBlocking {
        seedFullExecution()
        val snap = service.executionDetail(taskId)
        assertTrue(snap != null)
        snap ?: return@runBlocking
        assertEquals("PENDING", snap.approvals.first().resolution)
        assertEquals("APPROVED", snap.approvals.last().resolution)
    }

    // ------------------------------------------------------------------
    // D-FIW-8 continuation (round 2) — scope gate + currency/estimate split
    // ------------------------------------------------------------------

    /** A known ledger row with explicit amount/status/currency. */
    private suspend fun ledgerRow(
        id: String,
        amountMicro: Long?,
        currency: String,
        costStatus: String,
        isEstimate: Boolean
    ) {
        db.costLedgerEntryDao().insert(
            CostLedgerEntryEntity(
                id = id,
                executionId = executionId,
                taskId = taskId,
                workspaceId = workspaceId,
                agentId = agentId,
                providerId = "prov",
                serviceId = "svc",
                modelId = "model-x",
                resourceId = "res",
                inputTokens = 10,
                outputTokens = 5,
                cachedTokens = 0,
                totalTokens = 15,
                isEstimate = isEstimate,
                appliedInputPriceMicroPerMillion = null,
                appliedOutputPriceMicroPerMillion = null,
                appliedCachedInputPriceMicroPerMillion = null,
                appliedPricingVersion = null,
                costAmountMicro = amountMicro,
                currency = currency,
                costStatus = costStatus,
                billingClass = "PAID",
                timestampEpochMs = 50
            )
        )
    }

    @Test
    fun `a foreign workspace task is an honest not-found under the scope gate`() = runBlocking {
        seedFullExecution()
        // Without a scope the row is visible (legacy/global read authority).
        assertNotNull(service.executionDetail(taskId))
        // With ANOTHER workspace's scope the row is invisible — the scope
        // gate never leaks executions, approvals or costs cross-workspace.
        assertNull(service.executionDetail(taskId, expectedWorkspaceId = "ws-other"))
        // The OWN workspace sees it.
        assertNotNull(service.executionDetail(taskId, expectedWorkspaceId = workspaceId))
    }

    @Test
    fun `mixed currencies never merge into one number`() = runBlocking {
        seedFullExecution()
        // +3.00 EUR ACTUAL on top of the 2.00 USD ACTUAL row.
        ledgerRow("cle-eur", 3_000_000, "EUR", "ACTUAL", isEstimate = false)
        val snap = service.executionDetail(taskId)
        assertTrue(snap != null)
        snap ?: return@runBlocking
        // Two per-currency splits, each with its OWN actual total.
        assertEquals(2, snap.costTotals.size)
        val usd = snap.costTotals.first { it.currency == "USD" }
        val eur = snap.costTotals.first { it.currency == "EUR" }
        assertEquals(2_000_000L, usd.actualMicro)
        assertEquals(3_000_000L, eur.actualMicro)
        // The merged single number is honestly NULL — never 5.00 "USD".
        assertNull(snap.knownCostMicro)
        assertNull(snap.knownCostCurrency)
    }

    @Test
    fun `estimated costs stay separate from actual costs`() = runBlocking {
        seedFullExecution()
        // +0.50 USD ESTIMATED (a pre-execution estimate, never an actual).
        ledgerRow("cle-est", 500_000, "USD", "ESTIMATED", isEstimate = true)
        val snap = service.executionDetail(taskId)
        assertTrue(snap != null)
        snap ?: return@runBlocking
        val usd = snap.costTotals.first { it.currency == "USD" }
        assertEquals(2_000_000L, usd.actualMicro)
        assertEquals(500_000L, usd.estimatedMicro)
        // The ACTUAL total never absorbs the estimate.
        assertEquals(2_000_000L, snap.knownCostMicro)
        assertEquals(500_000L, snap.estimatedCostMicro)
    }

    @Test
    fun `the reverse lookup resolves the owning task of an execution`() = runBlocking {
        seedFullExecution()
        assertEquals(taskId, service.taskIdForExecution(executionId, workspaceId))
        // A foreign workspace never resolves another workspace's execution.
        assertNull(service.taskIdForExecution(executionId, "ws-other"))
        // An unknown execution id stays null (honest).
        assertNull(service.taskIdForExecution("exec-unknown", workspaceId))
    }
}
