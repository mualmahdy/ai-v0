package com.example.rctevd

import com.example.application.radar.CapabilityRadarService
import com.example.application.testing.FakeRadarPersistence
import com.example.domain.core.Outcome
import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.events.ExecutionEvent
import com.example.domain.core.radar.EvidenceOutcome
import com.example.domain.core.tools.ToolFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ============================================================================
 * RCTEVD المرحلة الأولى (§4.2) — أدلة التنفيذ تُسند للقدرات الفعلية
 * ============================================================================
 *
 * Tool-execution evidence must be attributed to the capabilities the EXECUTED
 * tool actually declares: a successful `read_file` proves FILE_READ (never
 * CODE_ENGINEERING); a failed `run_tests` produces FAILURE evidence for
 * TEST_EXECUTION; a generic tool with no resolvable declaration proves
 * TOOL_EXECUTION only (the execution map's G12 + the EXECUTE_SKILL fix).
 */
class CapabilityRadarEvidenceMappingTest {

    @Test
    fun `tool result evidence follows the executed tool's declared capabilities`() = runBlocking {
        val persistence = FakeRadarPersistence()
        val radar = CapabilityRadarService(
            persistence = persistence,
            resourceSnapshotProvider = { emptyList() },
            embeddingSemanticProvisioned = { null },
            scope = CoroutineScope(Dispatchers.Unconfined)
        )
        radar.toolCapabilitiesProvider = { toolName ->
            when (toolName.lowercase()) {
                "read_file" -> setOf(CapabilityType.FILE_READ)
                "run_tests" -> setOf(CapabilityType.TEST_EXECUTION)
                else -> emptySet()
            }
        }

        val events = flow {
            emit(
                ExecutionEvent.ToolResult(
                    executionId = "exec-1",
                    callId = "call-1",
                    toolName = "read_file",
                    outcome = Outcome.Success("file content")
                )
            )
            emit(
                ExecutionEvent.ToolResult(
                    executionId = "exec-1",
                    callId = "call-2",
                    toolName = "run_tests",
                    outcome = Outcome.Error(
                        failure = ToolFailure.InternalExecutionError("no isolated runner"),
                        diagnosticMessage = "refused honestly"
                    )
                )
            )
            emit(
                ExecutionEvent.ToolResult(
                    executionId = "exec-1",
                    callId = "call-3",
                    toolName = "unknown_tool",
                    outcome = Outcome.Success("generic output")
                )
            )
        }
        radar.subscribeToExecutionEvents(events)

        val byCapability = persistence.evidence.groupBy { it.capabilityKey }

        // A successful read_file proves FILE_READ (§4.2: نجاح read_file
        // يدعم دليل FILE_READ).
        assertNotNull(byCapability[CapabilityType.FILE_READ.code])
        assertTrue(
            byCapability[CapabilityType.FILE_READ.code]!!
                .any { it.outcome == EvidenceOutcome.SUCCESS }
        )
        // …and the act of executing a tool also proves TOOL_EXECUTION.
        assertTrue(
            byCapability[CapabilityType.TOOL_EXECUTION.code]!!
                .any { it.outcome == EvidenceOutcome.SUCCESS }
        )

        // A failed run_tests produces FAILURE evidence for TEST_EXECUTION —
        // a failure NEVER becomes positive evidence (§4.2: فشل الأداة يجب
        // ألا ينتج دليلاً إيجابياً).
        assertNotNull(byCapability[CapabilityType.TEST_EXECUTION.code])
        assertTrue(
            byCapability[CapabilityType.TEST_EXECUTION.code]!!
                .all { it.outcome != EvidenceOutcome.SUCCESS }
        )
        assertTrue(
            byCapability[CapabilityType.TEST_EXECUTION.code]!!
                .any { it.outcome == EvidenceOutcome.FAILURE }
        )

        // A generic tool call with no resolvable declaration proves
        // TOOL_EXECUTION ONLY — never CODE_ENGINEERING (§4.2: نجاح استدعاء
        // أداة عامة لا يثبت CODE_ENGINEERING).
        assertNull(
            "no CODE_ENGINEERING evidence may be fabricated for generic tool calls",
            byCapability[CapabilityType.CODE_ENGINEERING.code]
        )

        // The unknown tool's evidence exists only for TOOL_EXECUTION.
        val unknownToolRows = persistence.evidence.filter { it.detail?.contains("unknown_tool") == true }
        assertTrue(unknownToolRows.isNotEmpty())
        assertEquals(
            unknownToolRows.joinToString { it.capabilityKey },
            setOf(CapabilityType.TOOL_EXECUTION.code),
            unknownToolRows.map { it.capabilityKey }.toSet()
        )
    }

    @Test
    fun `a skill invocation maps to TOOL_EXECUTION only - not code engineering`() = runBlocking {
        val persistence = FakeRadarPersistence()
        val radar = CapabilityRadarService(
            persistence = persistence,
            resourceSnapshotProvider = { emptyList() },
            embeddingSemanticProvisioned = { null },
            scope = CoroutineScope(Dispatchers.Unconfined)
        )

        val events = flow {
            val skillAction = com.example.domain.core.decision.DecisionAction(
                type = com.example.domain.core.decision.DecisionActionType.EXECUTE_SKILL,
                targetId = "skill_clean_arch_scaffold",
                payload = emptyMap()
            )
            emit(
                ExecutionEvent.ActionCompleted(
                    executionId = "exec-2",
                    action = skillAction,
                    outputSummary = "skill done",
                    observation = com.example.domain.core.decision.EnvironmentObservation(
                        action = skillAction,
                        isSuccess = true,
                        actualLatencyMs = 10L
                    )
                )
            )
        }
        radar.subscribeToExecutionEvents(events)

        assertTrue(
            "the skill completion proves TOOL_EXECUTION",
            persistence.evidence.any { it.capabilityKey == CapabilityType.TOOL_EXECUTION.code }
        )
        assertEquals(
            "and produces no CODE_ENGINEERING evidence",
            emptyList<Any>(),
            persistence.evidence
                .filter { it.capabilityKey == CapabilityType.CODE_ENGINEERING.code }
        )
    }
}
