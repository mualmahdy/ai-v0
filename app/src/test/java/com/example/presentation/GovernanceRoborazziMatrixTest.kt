package com.example.presentation

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.application.budget.EconomicGovernanceService
import com.example.application.governed.HumanApprovalGate
import com.example.application.radar.CapabilityRadarService
import com.example.application.security.PermissionGrantService
import com.example.application.testing.FakeBudgetAllocationRepository
import com.example.application.testing.FakeCostLedger
import com.example.application.testing.FakePricingRepository
import com.example.application.testing.FakeRadarPersistence
import com.example.application.usecases.ManageWorkspaceBudgetUseCase
import com.example.application.workspace.WorkspaceRuntimeService
import com.example.domain.core.observability.AuditEvent
import com.example.domain.core.observability.DimensionSummary
import com.example.domain.core.observability.ExecutionTraceNode
import com.example.domain.core.observability.MeasurementHealth
import com.example.domain.core.observability.MetricSample
import com.example.domain.core.observability.MetricSnapshot
import com.example.domain.core.observability.MetricType
import com.example.domain.core.provider.HealthStatus
import com.example.domain.ports.observability.TelemetryPort
import com.example.domain.core.resource.ResourceId
import com.example.domain.core.resource.ResourceLifecycleState
import com.example.domain.core.resource.ResourceRecord
import com.example.domain.core.resource.ResourceType
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.governed.RoomHumanApprovalStore
import com.example.presentation.ui.screens.governance.GovernanceScreen
import com.example.presentation.viewmodel.FakeWorkspaceDaoForVm
import com.example.presentation.viewmodel.GovernanceViewModel
import com.example.presentation.viewmodel.StudioSignal
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ============================================================================
 * GovernanceRoborazziMatrixTest — the TL-09 matrix pass for the GOVERNANCE
 * surface (gov_* wave-3 surface)
 * ============================================================================
 *
 * Both language faces over the SAME honest loaded state: the REAL
 * governance stack exactly as GovernanceViewModelTest wires it (Room
 * approval store + permission grants + the REAL CapabilityRadarService
 * over a mutable resource snapshot with an LLM resource registered
 * healthy + the REAL EconomicGovernanceService over the fake-cost
 * repositories), on the bootstrapped default workspace.
 *
 * Baseline-record reason (rule 18.9): first captures for this surface in
 * both faces — the screen renders through the gov_* resources (wave 3),
 * so the captures pin the production per-locale rendering of the
 * capability snapshot, the budget authority block and the approval
 * surface, with the central display formatting for the budget figures.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GovernanceRoborazziMatrixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()
    private val principal = "gov-shot-user"
    private lateinit var db: AppDatabase
    private lateinit var radar: CapabilityRadarService
    private lateinit var workspaceService: WorkspaceRuntimeService
    private lateinit var viewModel: GovernanceViewModel
    private val resources = mutableListOf<ResourceRecord>()
    private var serviceScope: CoroutineScope? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        if (this::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        serviceScope?.cancel()
        if (this::db.isInitialized) db.close()
        Dispatchers.resetMain()
    }

    private fun newStack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val gate = HumanApprovalGate(store = RoomHumanApprovalStore(db.humanApprovalRequestDao()))
        val permissions = PermissionGrantService(
            permissionGrantDao = db.permissionGrantDao(),
            telemetryPort = ShotNoopTelemetryPort(),
            deviceUserPrincipalId = { principal }
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { serviceScope = it }
        radar = CapabilityRadarService(
            persistence = FakeRadarPersistence(),
            resourceSnapshotProvider = { resources.toList() },
            embeddingSemanticProvisioned = { false },
            scope = scope
        )
        val economics = EconomicGovernanceService(
            pricingRepository = FakePricingRepository(),
            costLedger = FakeCostLedger(),
            allocationRepository = FakeBudgetAllocationRepository()
        )
        workspaceService = WorkspaceRuntimeService(
            workspaceDao = FakeWorkspaceDaoForVm(),
            projectDao = null,
            coroutineScope = scope
        )
        Thread.sleep(100) // let the default-workspace bootstrap settle
        viewModel = GovernanceViewModel(
            workspaceRuntimeService = workspaceService,
            capabilityRadarService = radar,
            economicGovernanceService = economics,
            humanApprovalGate = gate,
            permissionGrantService = permissions,
            manageWorkspaceBudgetUseCase = ManageWorkspaceBudgetUseCase(economics),
            networkMonitorProvider = null, // fail-closed offline — honest derivation
            telemetryPort = ShotNoopTelemetryPort(),
            localPrincipalId = principal,
            studioSignals = MutableSharedFlow(extraBufferCapacity = 256)
        )
    }

    /** Port-level no-op telemetry — the same private shape the governance
     *  VM suite uses (PermissionGrantService's seam is non-null there too);
     *  every service above the port is REAL. */
    private class ShotNoopTelemetryPort : TelemetryPort {
        override suspend fun record(sample: MetricSample) = Unit
        override suspend fun recordBatch(samples: List<MetricSample>) = Unit
        override suspend fun recordAudit(event: AuditEvent): Long = 0L
        override suspend fun recordTraceNode(node: ExecutionTraceNode) = Unit
        override fun snapshots(): Flow<List<MetricSnapshot>> = flowOf(emptyList())
        override fun dimensionSummaries(): Flow<List<DimensionSummary>> = flowOf(emptyList())
        override fun auditEvents(limit: Int): Flow<List<AuditEvent>> = flowOf(emptyList())
        override fun traceForExecution(executionId: String): Flow<List<ExecutionTraceNode>> = flowOf(emptyList())
        override fun recentTraceNodes(limit: Int): Flow<List<ExecutionTraceNode>> = flowOf(emptyList())
        override suspend fun snapshotByType(type: MetricType): List<MetricSnapshot> = emptyList()
        override suspend fun measurementHealth(): MeasurementHealth = MeasurementHealth()
    }

    private fun captureGovernance(dir: String, direction: LayoutDirection) {
        newStack()
        // One healthy registered LLM resource — the radar's real input.
        resources.add(
            ResourceRecord(
                resourceId = ResourceId("res:gov:shot:llm"),
                providerId = "google",
                serviceId = "svc_shot",
                resourceType = ResourceType.LLM,
                capabilities = setOf(
                    com.example.domain.core.capability.CapabilityType.LLM_GENERATION,
                    com.example.domain.core.capability.CapabilityType.REASONING
                ),
                configurationVersion = 1L,
                lifecycleState = ResourceLifecycleState.ENABLED,
                runtimeSupported = true,
                healthStatus = HealthStatus.HEALTHY,
                isLocal = false
            )
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    GovernanceScreen(
                        viewModel = viewModel,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$dir/governance_loaded.png")
    }

    @Test
    @Config(qualifiers = "ar-" + RobolectricDeviceQualifiers.Pixel8)
    fun governance_loaded_ar_rtl() {
        captureGovernance("src/test/screenshots/governance", LayoutDirection.Rtl)
    }

    @Test
    @Config(qualifiers = "en-" + RobolectricDeviceQualifiers.Pixel8)
    fun governance_loaded_en_ltr() {
        captureGovernance("src/test/screenshots/governance_en", LayoutDirection.Ltr)
    }
}
