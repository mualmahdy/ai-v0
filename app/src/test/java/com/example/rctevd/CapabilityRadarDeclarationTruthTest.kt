package com.example.rctevd

import com.example.application.radar.CapabilityRadarService
import com.example.application.testing.FakeRadarPersistence
import com.example.domain.core.capability.CapabilityType
import com.example.domain.core.radar.CapabilityEvidence
import com.example.domain.core.radar.CapabilityHealth
import com.example.domain.core.radar.EvidenceOutcome
import com.example.domain.core.radar.EvidenceSource
import com.example.domain.core.radar.OperationalCapabilityState
import com.example.domain.core.provider.HealthStatus
import com.example.domain.core.resource.ResourceId
import com.example.domain.core.resource.ResourceLifecycleState
import com.example.domain.core.resource.ResourceRecord
import com.example.domain.core.resource.ResourceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ============================================================================
 * RCTEVD corrective round (§5.1 / §9B) — تصريحات الرادار الصادقة
 * ============================================================================
 *
 * The capability radar's declaration registry must tell the truth:
 *  - EVERY [CapabilityType] is declared — a capability can never derive
 *    UNKNOWN merely because someone forgot to register it in
 *    `CapabilityRadarService.buildDeclarations()`.
 *  - BUILD_EXECUTION and TEST_EXECUTION — no real isolated runner exists —
 *    derive PLANNED, never AVAILABLE and never UNKNOWN, EVEN when a resource
 *    record and fresh success evidence exist (registration/evidence never
 *    fabricates availability for an unimplemented capability).
 *  - WORKFLOW_ORCHESTRATION reflects the real implementation state: the
 *    engine IS real (durable, validated), so it is declared implemented +
 *    ui-exposed; without a resource record carrying it the derivation stays
 *    honestly PARTIAL (the resource-model limitation — documented in the
 *    tech-debt register), never UNKNOWN, never a fabricated AVAILABLE; real
 *    run evidence drives its health.
 */
class CapabilityRadarDeclarationTruthTest {

    private val workspaceId = "ws-radar-declarations"

    private fun radarWith(
        resources: List<ResourceRecord>,
        evidence: List<CapabilityEvidence> = emptyList()
    ): CapabilityRadarService {
        val persistence = FakeRadarPersistence().also { p ->
            kotlinx.coroutines.runBlocking { p.insertEvidenceAll(evidence) }
        }
        return CapabilityRadarService(
            persistence = persistence,
            resourceSnapshotProvider = { resources },
            embeddingSemanticProvisioned = { null },
            scope = CoroutineScope(Dispatchers.Unconfined)
        )
    }

    private fun toolResource(name: String, vararg capabilities: CapabilityType): ResourceRecord =
        ResourceRecord(
            resourceId = ResourceId(name),
            providerId = name,
            serviceId = name,
            resourceType = ResourceType.TOOL,
            capabilities = capabilities.toSet(),
            configurationVersion = 1L,
            lifecycleState = ResourceLifecycleState.ENABLED,
            runtimeSupported = true,
            healthStatus = HealthStatus.HEALTHY,
            isLocal = true
        )

    private fun successEvidence(capability: CapabilityType, count: Int = 2): List<CapabilityEvidence> =
        (1..count).map {
            CapabilityEvidence(
                id = "ev-${capability.code}-$it",
                capabilityKey = capability.code,
                source = EvidenceSource.TOOL_EXECUTION,
                outcome = EvidenceOutcome.SUCCESS,
                timestampEpochMs = System.currentTimeMillis(),
                workspaceId = workspaceId
            )
        }

    @Test
    fun `every capability type is declared - none derives UNKNOWN`() = runBlocking {
        val radar = radarWith(resources = emptyList())
        val snapshot = radar.deriveSnapshot(workspaceId)

        assertEquals(
            "the snapshot must cover EVERY CapabilityType value (a forgotten declaration would derive UNKNOWN)",
            CapabilityType.values().size,
            snapshot.capabilities.size
        )
        for (type in CapabilityType.values()) {
            val status = snapshot.capabilities.first { it.capabilityKey == type.code }
            assertTrue(
                "${type.code} must be DECLARED in the radar (dimensions.declared)",
                status.dimensions.declared == true
            )
            assertFalse(
                "${type.code} must never derive UNKNOWN (a forgotten registration is a radar bug)",
                status.state == OperationalCapabilityState.UNKNOWN
            )
        }
        // The three RCTEVD vocabulary entries are explicitly among them.
        for (type in listOf(
            CapabilityType.BUILD_EXECUTION,
            CapabilityType.TEST_EXECUTION,
            CapabilityType.WORKFLOW_ORCHESTRATION
        )) {
            assertTrue(
                "${type.code} must be declared",
                snapshot.capabilities.any { it.capabilityKey == type.code && it.dimensions.declared == true }
            )
        }
    }

    @Test
    fun `BUILD_EXECUTION and TEST_EXECUTION derive PLANNED - never AVAILABLE or UNKNOWN`() = runBlocking {
        val radar = radarWith(resources = emptyList())
        val snapshot = radar.deriveSnapshot(workspaceId)

        for (type in listOf(CapabilityType.BUILD_EXECUTION, CapabilityType.TEST_EXECUTION)) {
            val status = snapshot.capabilities.first { it.capabilityKey == type.code }
            assertEquals(
                "${type.code} has no real isolated runner — PLANNED is the only honest state",
                OperationalCapabilityState.PLANNED,
                status.state
            )
            assertEquals("${type.code} must be declared", true, status.dimensions.declared)
            assertEquals(
                "${type.code} must not claim a production implementation",
                false,
                status.dimensions.implemented
            )
        }
    }

    @Test
    fun `registering a resource and evidence never flips a PLANNED capability to AVAILABLE`() = runBlocking {
        // A tool resource claiming TEST_EXECUTION + BUILD_EXECUTION with FRESH
        // success evidence — the radar must STILL derive PLANNED: availability
        // is a property of the IMPLEMENTED production path, not of
        // registration or evidence.
        val radar = radarWith(
            resources = listOf(
                toolResource("fake_runner", CapabilityType.TEST_EXECUTION, CapabilityType.BUILD_EXECUTION)
            ),
            evidence = successEvidence(CapabilityType.TEST_EXECUTION) +
                successEvidence(CapabilityType.BUILD_EXECUTION)
        )
        val snapshot = radar.deriveSnapshot(workspaceId)

        for (type in listOf(CapabilityType.TEST_EXECUTION, CapabilityType.BUILD_EXECUTION)) {
            val status = snapshot.capabilities.first { it.capabilityKey == type.code }
            assertEquals(
                "${type.code}: a registered resource + evidence must NOT fabricate AVAILABLE " +
                    "(the capability is unimplemented — PLANNED stands)",
                OperationalCapabilityState.PLANNED,
                status.state
            )
        }
    }

    @Test
    fun `WORKFLOW_ORCHESTRATION reflects the real implementation state`() = runBlocking {
        // The REAL implementation exists (WorkflowEngine: validation, durable
        // resume, workspace pinning + the WorkflowsViewModel surface) — the
        // declaration is implemented + uiExposed, NOT planned. Without a
        // ResourceRecord carrying it, the resource-based derivation is
        // honestly PARTIAL (documented limitation), never UNKNOWN and never a
        // fabricated AVAILABLE; real run evidence drives its health.
        val noResource = radarWith(resources = emptyList())
        val bare = noResource.deriveSnapshot(workspaceId)
            .capabilities.first { it.capabilityKey == CapabilityType.WORKFLOW_ORCHESTRATION.code }
        assertTrue(
            "the engine is real — the declaration must say implemented",
            bare.dimensions.declared == true && bare.dimensions.implemented == true
        )
        assertTrue(
            "the workflows surface is real — the declaration must say uiExposed",
            bare.dimensions.uiExposed == true
        )
        assertEquals(
            "no resource record carries WORKFLOW_ORCHESTRATION — PARTIAL is the honest " +
                "resource-model derivation (not UNKNOWN, not a fabricated AVAILABLE)",
            OperationalCapabilityState.PARTIAL,
            bare.state
        )

        // Real run evidence (recorded by the production plan→engine bridge on
        // every workflow run) drives the health without changing the state.
        val withEvidence = radarWith(
            resources = emptyList(),
            evidence = successEvidence(CapabilityType.WORKFLOW_ORCHESTRATION)
        )
        val evidenced = withEvidence.deriveSnapshot(workspaceId)
            .capabilities.first { it.capabilityKey == CapabilityType.WORKFLOW_ORCHESTRATION.code }
        assertEquals(OperationalCapabilityState.PARTIAL, evidenced.state)
        assertEquals(
            "real workflow-run evidence drives the health honestly",
            CapabilityHealth.HEALTHY,
            evidenced.health
        )
    }
}
