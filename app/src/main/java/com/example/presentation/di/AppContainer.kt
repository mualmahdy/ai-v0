package com.example.presentation.di

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.room.withTransaction
import com.example.application.decision.DecisionService
import com.example.application.decision.DecisionIntelligenceService
import com.example.application.execution.ExecutionService
import com.example.application.extension.ExtensionManager
import com.example.application.extension.ExtensionLifecycleService
import com.example.application.observability.TelemetryService
import com.example.application.orchestration.AgentOrchestrator
import com.example.application.orchestration.WorkflowEngine
import com.example.application.observation.ObservationService
import com.example.application.outcome.OutcomeService
import com.example.application.provider.ProviderControlPlaneService
import com.example.application.radar.IntelligenceRadarPipeline
import com.example.application.rag.KnowledgePersistenceService
import com.example.application.rag.RagPipelineService
import com.example.application.registry.ComponentRegistry
import com.example.application.resource.DurableResourceRegistryService
import com.example.application.resource.RegistryBackedResourceRecordRepository
import com.example.application.security.SecurityGuardService
import com.example.application.security.PermissionGrantService
import com.example.application.governed.AdmissionControlService
import com.example.application.governed.CodingToolchainService
import com.example.application.governed.GovernedCodingToolAdapter
import com.example.application.governed.HumanApprovalGate
import com.example.application.governed.SandboxLifecycleService
import com.example.application.governed.BudgetAuthorizationPort
import com.example.application.governed.BudgetAuthorizationOutcome
import com.example.application.governed.ConsentGrantPort
import com.example.application.governed.ToolDeclarationResolver
import com.example.domain.core.rethrowIfCancellation
import com.example.domain.core.runtime.IsolationLevel
import com.example.domain.core.security.governance.BudgetAuthorizationVerdict
import com.example.domain.core.security.governance.SecurableResourceType
import com.example.domain.core.security.governance.ToolAdmissionRequest
import com.example.domain.ports.governed.AdmissionAuditPort
import com.example.domain.ports.governed.HumanApprovalStorePort
import com.example.domain.ports.governed.PrincipalAuthorizationPort
import com.example.domain.core.observability.AuditSeverity
import com.example.domain.core.observability.AuditEvent
import com.example.infrastructure.governed.InMemoryHumanApprovalStore
import com.example.application.memory.MemoryLifecycleService
import com.example.application.search.SearchIntelligenceService
import com.example.application.tools.ToolLifecycleService
import com.example.application.agent.AgentLifecycleService
import com.example.application.workspace.WorkspaceRuntimeService
import com.example.application.workflow.WorkflowPersistenceService
import com.example.application.task.TaskDecompositionService
import com.example.application.resilience.CircuitBreakerService
import com.example.application.usecases.ExecuteAgentTaskUseCase
import com.example.application.usecases.ExecuteWorkflowUseCase
import com.example.application.usecases.ManageMemoryUseCase
import com.example.application.usecases.ManageWorkspaceFilesUseCase
import com.example.domain.core.decision.CaseBase
import com.example.domain.core.decision.CbrMdpEngine
import com.example.domain.core.decision.MdpLearningStore
import com.example.domain.ports.observability.TelemetryPort
import com.example.domain.ports.provider.OfferingRepository
import com.example.domain.ports.provider.ProviderRepository
import com.example.domain.ports.provider.ProviderServiceRepository
import com.example.domain.ports.provider.SecureCredentialStoragePort
import com.example.domain.ports.provider.ServiceConfigurationRepository
import com.example.domain.ports.provider.ServiceHealthRepository
import com.example.domain.ports.provider.UserPreferenceRepository
import com.example.domain.ports.resource.ResourceRecordRepository
import com.example.infrastructure.integration.IntegrationGateway
import com.example.infrastructure.llm.gemini.GeminiBootstrap
import com.example.infrastructure.mcp.McpClient
import com.example.infrastructure.memory.LocalDeterministicEmbeddingAdapter
import com.example.infrastructure.memory.RoomVectorStoreAdapter
import com.example.infrastructure.observability.RoomTelemetryRepository
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.repository.RoomMdpLearningStore
import com.example.infrastructure.persistence.repository.RoomOfferingRepository
import com.example.infrastructure.persistence.repository.RoomProviderRepository
import com.example.infrastructure.persistence.repository.RoomProviderServiceRepository
import com.example.infrastructure.persistence.repository.RoomResourceRecordRepository
import com.example.infrastructure.persistence.repository.RoomServiceConfigurationRepository
import com.example.infrastructure.persistence.repository.RoomServiceHealthRepository
import com.example.infrastructure.persistence.repository.RoomUserPreferenceRepository
import com.example.infrastructure.provider.ProtocolAdapterFactory
import com.example.infrastructure.radar.GitHubReleasesRadarSource
import com.example.infrastructure.radar.RssFeedRadarSource
import com.example.infrastructure.security.EncryptedSecretStorageAdapter
import com.example.infrastructure.skills.CleanArchitectureScaffolderSkill
import com.example.infrastructure.skills.SecurityAuditorSkill
import com.example.infrastructure.storage.SandboxWorkspaceStorageAdapter
import com.example.infrastructure.tools.FileSystemTool
import com.example.infrastructure.tools.SafeDiagnosticsTool
import com.example.infrastructure.validation.defaultResourceValidatorRegistry
import com.example.presentation.viewmodel.MainViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import java.io.File

/**
 * ============================================================================
 * Dependency Injection Container / Composition Root — Phase 4
 * ============================================================================
 *
 * Single authoritative runtime architecture (the legacy parallel wiring is
 * gone). The runtime chain is:
 *
 *   Provider → ProviderService → ServiceProtocol → ServiceConfiguration
 *            → ProtocolAdapterFactory → Runtime Adapter
 *            → Discovery → ServiceOffering → Materialize Resource → ResourceRecord
 *            → DurableResourceRegistryService → ResourceCapabilityGraph
 *            → DecisionService / CBR-MDP → DecisionRecord
 *            → RuntimeAdapterResolver → Execution → Observation → State Update
 */
class AppContainer(context: Context) {
    val appContext = context.applicationContext

    /**
     * FIX R-1: application-wide IO scope for one-shot bootstrap work (registry
     * eager load, MDP Q-table load, adapter restore) — never the main thread.
     *
     * STEP 1 FINAL STABILIZATION (Workstream A/B) — THE OWNERSHIP ROOT: every
     * long-lived scope this container hands to its services (DataStores,
     * telemetry, audit, the workspace runtime, the orchestrator...) is a
     * CHILD of this scope. Cancelling it cancels every coroutine the
     * container owns — the deterministic teardown the test JVM needs (the
     * JVM-singleton Room database is closed right after), and in production
     * nothing ever cancels it: the container's owner is AiV0Application, so
     * its lifetime IS the process's lifetime. Services constructed here must
     * pass this scope explicitly — a service falling back to its constructor's
     * default `CoroutineScope(SupervisorJob() + Dispatchers.IO)` would create
     * an UNOWNED scope that no one can cancel (the leaked-coroutine class the
     * CI attributed as UncaughtExceptionsBeforeTest, and the uncancelled
     * DataStore scopes behind "There are multiple DataStores active for the
     * same file").
     */
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * GAP-02 (Design Closure 2026, ADR-2): the EXPLICIT local principal
     * identity that resolves approvals / grants. A stable, persisted
     * device-local user id (random UUID, stored in SharedPreferences) —
     * previously resolvedBy was the anonymous constant "user", which the
     * audit flagged as an unknown actor. Single-user on-device product:
     * one durable local identity is the honest semantics.
     */
    val localPrincipalId: String by lazy {
        val prefs = appContext.getSharedPreferences("ai_v0_principal", Context.MODE_PRIVATE)
        prefs.getString("local_principal_id", null)
            ?: "user_" + java.util.UUID.randomUUID().toString().also {
                prefs.edit().putString("local_principal_id", it).apply()
            }
    }

    /**
     * Real connectivity monitor (audit 2026 fix) — single source of truth for
     * `isNetworkAvailable` consumed by the orchestrator via the ViewModel.
     */
    val networkMonitor: com.example.infrastructure.network.NetworkMonitor by lazy {
        com.example.infrastructure.network.NetworkMonitor(appContext).also { it.start() }
    }

    // --- Persistence (Room Database) ---
    val database: AppDatabase by lazy { AppDatabase.getInstance(appContext) }

    // --- Secure Credential Storage ---
    val secureCredentialStorage: SecureCredentialStoragePort by lazy {
        EncryptedSecretStorageAdapter(appContext)
    }

    // --- Workspace Storage & Runtime ---
    val workspaceStorage: SandboxWorkspaceStorageAdapter by lazy {
        // P0 CONVERGENCE: the adapter is a pure file-system port. The legacy
        // SessionRepositoryPort implementation (project-scoped, zero production
        // callers, implicit 1L bootstrap) was removed with the sessions table.
        SandboxWorkspaceStorageAdapter(context = appContext)
    }

    val workspaceRuntimeService: WorkspaceRuntimeService by lazy {
        WorkspaceRuntimeService(
            // STEP 1 stabilization (Workstream B): the runtime's scope is the
            // container's OWNED scope — a test teardown cancels it together
            // with everything else (the default parameter would spawn an
            // unmanaged scope whose bootstrap/heartbeat collectors leaked past
            // the test's end).
            coroutineScope = applicationScope,
            workspaceDao = database.workspaceDao(),
            // P0-04: every new workspace gets its OWN sandbox project row.
            projectDao = database.projectDao(),
            projectRootPathResolver = { projectId ->
                java.io.File(appContext.filesDir, "workspaces/proj_$projectId").absolutePath
            },
            // REPAIR ORDER §3A — the bootstrap STATE MACHINE owns startup:
            // transactional workspace+project creation, deterministic
            // restoration, stale-reference reconciliation, observable phases.
            bootstrapOrchestrator = workspaceBootstrapOrchestrator,
            // REPAIR ORDER §5 — project lifecycle operations delegate to the
            // dedicated runtime (this service stays a workspace-scope runtime).
            projectRuntime = projectRuntimeService,
            // GAP-16 (Design Closure 2026): every multi-write workspace
            // mutation (create/switch/delete) runs in ONE Room transaction.
            transactionRunner = { block -> database.withTransaction { block() } }
        )
    }

    // ------------------------------------------------------------------
    // REPAIR ORDER §3A/§5/§7/§9-§14/§24-§30 — NEW PORTABILITY SUBSYSTEM
    // ------------------------------------------------------------------

    /** §30 — unified audit trail (typed writer, secret-redacting). */
    val auditTrailService: com.example.application.audit.AuditTrailService by lazy {
        // STEP 1 stabilization (Workstream B): owned scope (was: the service's
        // unmanaged default — its async writers could touch the shared DB
        // after a test's teardown closed it).
        com.example.application.audit.AuditTrailService(
            database = database,
            scope = applicationScope
        )
    }

    // ------------------------------------------------------------------
    // APP LOCK BACKEND (policy/state machine + platform adapter)
    // ------------------------------------------------------------------

    /**
     * APP LOCK — the persisted POLICY store (DataStore Preferences; exactly
     * app_lock_enabled / app_lock_mode / app_lock_timeout — configuration
     * ONLY, never authentication state and never credentials).
     */
    val appLockSettings: com.example.domain.ports.security.AppLockSettingsPort by lazy {
        com.example.infrastructure.preferences.AppLockSettingsDataStore(
            dataStoreFile = java.io.File(
                java.io.File(appContext.filesDir, "applock"),
                com.example.infrastructure.preferences.AppLockSettingsDataStore.FILE_NAME
            ),
            scope = applicationScope
        )
    }

    /**
     * APP LOCK — the state machine (UNLOCKED → LOCK_PENDING →
     * AUTHENTICATION_REQUIRED → AUTHENTICATING → UNLOCKED; process death
     * under an enabled policy starts AUTHENTICATION_REQUIRED — in-memory
     * unlocked state is never trusted across processes). Audited through the
     * EXISTING unified trail above (secret-free events).
     */
    val appLockService: com.example.application.applock.AppLockService by lazy {
        com.example.application.applock.AppLockService(
            settings = appLockSettings,
            auditTrail = auditTrailService,
            actorId = localPrincipalId
        ).also { service ->
            // Fail-closed process start: load the persisted policy; with the
            // lock enabled the machine begins AUTHENTICATION_REQUIRED (the
            // shell shows the system prompt at the first foreground).
            applicationScope.launch { service.initialize() }
        }
    }

    /**
     * APP LOCK — the Android system-authentication adapter (BiometricPrompt
     * with BIOMETRIC_STRONG | DEVICE_CREDENTIAL; the ONLY platform-specific
     * piece — no custom PIN UI, no app-owned secrets, and hardware/enrollment
     * failures can never unlock).
     */
    val appLockAuthenticator: com.example.application.applock.AppLockAuthenticator by lazy {
        com.example.infrastructure.platform.applock.BiometricAppLockAuthenticator()
    }

    /** Shared sandbox file engine (containment-checked §7/§9/§11). */
    private val sandboxProjectsDir: java.io.File by lazy {
        java.io.File(appContext.filesDir, "workspaces").apply { mkdirs() }
    }
    val sandboxFileStore: com.example.infrastructure.storage.SandboxProjectFileStore by lazy {
        com.example.infrastructure.storage.SandboxProjectFileStore(baseProjectsDir = sandboxProjectsDir)
    }

    /** §3A — bootstrap state machine (BOOTSTRAPPING → … → READY). */
    val workspaceBootstrapOrchestrator: com.example.application.bootstrap.WorkspaceBootstrapOrchestrator by lazy {
        com.example.application.bootstrap.WorkspaceBootstrapOrchestrator(
            // STEP 1 stabilization (Workstream B): owned scope (was: the
            // service's unmanaged default).
            coroutineScope = applicationScope,
            database = database,
            projectRootResolver = { projectId ->
                java.io.File(sandboxProjectsDir, "proj_$projectId")
            }
        )
    }

    /** §5/§27 — project lifecycle runtime (multi-project management). */
    val projectRuntimeService: com.example.application.project.ProjectRuntimeService by lazy {
        com.example.application.project.ProjectRuntimeService(
            database = database,
            projectRootResolver = { projectId ->
                java.io.File(sandboxProjectsDir, "proj_$projectId")
            },
            auditTrail = auditTrailService
        ).also { service ->
            // CLOSURE §4.1: the ONE Move authority (identity-preserving
            // verified rebind — never the legacy row-only move).
            service.transferCoordinator = projectTransferCoordinator
        }
    }

    /** §24/§25 — project readiness + dependency resolution. */
    val projectReadinessService: com.example.application.project.ProjectReadinessService by lazy {
        com.example.application.project.ProjectReadinessService(
            database = database,
            fileStore = sandboxFileStore
        )
    }

    /** §7/§8/§29 — unified artifact / resource library. */
    val artifactService: com.example.application.artifacts.ArtifactService by lazy {
        com.example.application.artifacts.ArtifactService(
            database = database,
            fileStore = sandboxFileStore,
            auditTrail = auditTrailService
        )
    }

    /** §9 — file/folder import/export (SAF streams, safety, staging+atomic). */
    val fileTransferService: com.example.application.transfer.FileTransferService by lazy {
        com.example.application.transfer.FileTransferService(
            fileStore = sandboxFileStore,
            auditTrail = auditTrailService
        )
    }

    /**
     * CHAT CAPABILITIES (Task 2 §5): the PRODUCTION ContentPort — the
     * declared SAF/ContentResolver seam (display name/size queries + stream
     * opens + the document-tree→zip folder bridge).
     */
    val androidContentPort: com.example.infrastructure.content.AndroidContentPort by lazy {
        com.example.infrastructure.content.AndroidContentPort(appContext)
    }

    /** CLOSURE §7 — folder understanding + the §6 add-to-knowledge act. */
    val folderUnderstandingService: com.example.application.attachment.FolderUnderstandingService by lazy {
        com.example.application.attachment.FolderUnderstandingService(
            fileStore = sandboxFileStore,
            ragPipeline = ragPipelineService
        )
    }

    /**
     * CHAT CAPABILITIES (Task 2 §5/§6): the chat attachment coordinator —
     * SAF → (real transfer path) sandbox → (real artifact registration) →
     * durable turn reference → bounded LLM grounding digest.
     */
    val chatAttachmentCoordinator: com.example.application.attachment.ChatAttachmentCoordinator by lazy {
        com.example.application.attachment.ChatAttachmentCoordinator(
            fileTransferService = fileTransferService,
            artifactService = artifactService,
            workspaceRuntimeService = workspaceRuntimeService,
            fileStore = sandboxFileStore,
            contentPort = androidContentPort,
            // STAGE 7 (user round 3 — DocumentsUI-less devices): the folder
            // bridge now serves BOTH sources through the same bounded ZIP
            // serialization — a SAF document TREE (content://) and a PLAIN
            // PHONE DIRECTORY picked in the in-app storage browser
            // (file://). Same entry/byte caps, same honest failure path.
            folderZipSource = { treeUri ->
                if (treeUri.startsWith("file:")) {
                    androidContentPort.openDirectoryAsZipStream(treeUri)
                } else {
                    androidContentPort.openTreeAsZipStream(treeUri)
                }
            },
            folderUnderstanding = folderUnderstandingService
        )
    }

    /** §10-§12 — versioned portable project packages + clone/move.
     * CLOSURE §5: wired with the RAG pipeline (the trusted chunk-rebuild
     * source for imported documents). */
    val projectPackageService: com.example.application.transfer.ProjectPackageService by lazy {
        com.example.application.transfer.ProjectPackageService(
            database = database,
            fileStore = sandboxFileStore,
            auditTrail = auditTrailService,
            ragPipeline = ragPipelineService
        )
    }

    /** CLOSURE §4.1 — the SINGLE authority for Move semantics. */
    val projectTransferCoordinator: com.example.application.transfer.ProjectTransferCoordinator by lazy {
        com.example.application.transfer.ProjectTransferCoordinator(
            database = database,
            fileStore = sandboxFileStore,
            packageService = projectPackageService,
            auditTrail = auditTrailService,
            // CLOSURE P0-3: the durable operation journal — interrupted moves
            // become real recovery work items (see reconcileInterruptedOperations).
            journal = projectOperationJournal
        )
    }

    /**
     * CLOSURE P0-3 (audit §5.4/B4): the app-wide durable project-operation
     * journal (append-only JSONL under the app's private files dir — the
     * substrate must survive the very database commits it witnesses).
     */
    val projectOperationJournal: com.example.application.project.ProjectOperationJournal by lazy {
        com.example.application.project.ProjectOperationJournal(
            journalFile = java.io.File(appContext.filesDir, "operations/project-operation-journal.jsonl")
        )
    }

    /**
     * CLOSURE P0-1 (audit §5.3/A2): the app-wide operation registry — the
     * ONE lifecycle reference for meaningful UI mutations (bounded, in-memory
     * runtime state; durability stays with the owning subsystems).
     */
    val operationRegistry: com.example.application.operation.OperationRegistry by lazy {
        com.example.application.operation.OperationRegistry()
    }

    /** §14 — session transcript export (canonical → TXT/MD/JSON + package). */
    val sessionExportService: com.example.application.transfer.SessionExportService by lazy {
        // GAP-24 (Design Closure 2026, ADR-8): the audit trail is now WIRED —
        // previously this service was constructed without it, so every
        // SESSION_EXPORTED audit event silently never landed in audit_events.
        // FIW Stage 1: the artifact pipeline rides along (payload read on
        // package export, payload restore on package import).
        com.example.application.transfer.SessionExportService(
            database = database,
            auditTrail = auditTrailService,
            artifactService = artifactService
        )
    }

    /** §28 — repair / reconciliation center (DETECT → EXPLAIN → REPAIR → VERIFY). */
    val repairCenterService: com.example.application.repair.RepairCenterService by lazy {
        com.example.application.repair.RepairCenterService(
            database = database,
            fileStore = sandboxFileStore,
            auditTrail = auditTrailService
        )
    }

    // (GAP-02 part 2 / ADR-7 fate — DELETED: ContextResolverService was
    // wired with ZERO callers in main and test, its "ONE service… every
    // service" KDoc was contradicted by the 8+ production sites reading
    // ExecutionScope inline, and its injected AppDatabase was never used.
    // The real scope authority — ScopeRules + the pinned ExecutionScope —
    // remains the canonical path. See docs/PRODUCT-DECISIONS.md D-8.)

    // --- RAG persistence ---
    val knowledgePersistenceService: KnowledgePersistenceService by lazy {
        KnowledgePersistenceService(
            documentDao = database.knowledgeDocumentDao(),
            chunkDao = database.documentChunkDao(),
            // CLOSURE FINAL STAGE (§5/item 4 — B5): the RAG transaction
            // boundary — document row + chunk wipe + chunk inserts commit
            // as ONE Room transaction (same runner convention as
            // WorkspaceRuntimeService GAP-16).
            transactionRunner = { block -> database.withTransaction { block() } }
        )
    }

    // --- Local Embedding Adapter (used as the in-process fallback for RAG) ---
    val defaultEmbeddingAdapter: LocalDeterministicEmbeddingAdapter by lazy {
        LocalDeterministicEmbeddingAdapter(providerId = "local_embedding_engine", dimension = 128)
    }

    /**
     * REAL on-device semantic embedding (audit 2026 fix): a trained
     * sentence-transformer (MiniLM-L6, int8 ONNX) run locally via ONNX
     * Runtime. The model is provisioned lazily (one-time ~23MB download);
     * before provisioning the adapter reports honest unavailability and the
     * router falls back to the lexical adapter (honestly labeled).
     */
    val onnxSemanticEmbeddingAdapter: com.example.infrastructure.memory.semantic.OnnxSemanticEmbeddingAdapter by lazy {
        // GAP-03: the ~23MB model download is governed by workspace egress
        // policy (OFFLINE workspace → honest deny before any socket).
        com.example.infrastructure.memory.semantic.OnnxSemanticEmbeddingAdapter(
            appContext = appContext,
            client = governedHttpClientFactory.create(
                connectTimeoutSeconds = 20,
                readTimeoutSeconds = 120,
                writeTimeoutSeconds = 120
            )
        )
    }

    /**
     * Single local embedding resource: routes to the ONNX semantic model when
     * provisioned, otherwise to the lexical fallback with honest labeling.
     */
    val localEmbeddingRouter: com.example.infrastructure.memory.semantic.LocalSemanticEmbeddingRouter by lazy {
        com.example.infrastructure.memory.semantic.LocalSemanticEmbeddingRouter(
            semanticAdapter = onnxSemanticEmbeddingAdapter,
            lexicalFallback = defaultEmbeddingAdapter
        )
    }

    val memoryVectorStore: RoomVectorStoreAdapter by lazy {
        RoomVectorStoreAdapter(
            memoryDao = database.memoryDao(),
            embeddingProvider = localEmbeddingRouter,
            // GOVERNANCE PHASE: workspace-scoped memory writes AND reads
            // (fixes the cross-workspace memory leak — see adapter KDoc).
            // GAP-CLOSURE P0-03: null = honestly UNATTRIBUTED (never a
            // fabricated "default" id).
            workspaceIdProvider = { workspaceRuntimeService.activeWorkspaceIdOrNull() }
        )
    }

    val securityGuardService: SecurityGuardService by lazy { SecurityGuardService() }

    // --- Concrete Tools (in-app extensions) ---
    // GAP-02 part 2 (Design Closure 2026, ADR-2c): the governed coding
    // toolchain is now THE production file-tool path — one
    // [GovernedCodingToolAdapter] per governed tool name (read_file,
    // write_file, apply_patch, delete_file, …), each running the FULL
    // admission pipeline internally (single gate, one-shot token,
    // optimistic concurrency, atomic patches). The legacy
    // `workspace_file_tool` registration is RETIRED from production: its
    // SecurityGuard name-classification treated even `action="delete"` as
    // a read/ALLOW, and its silent overwrite had no consent, hash-check or
    // patch semantics — a standing bypass around the governed toolchain.
    // (The FileSystemTool CLASS remains for the tests that pin streaming
    // argument assembly and scope binding.)
    val governedCodingToolAdapters: List<GovernedCodingToolAdapter> by lazy {
        (CodingToolchainService.Companion.declarations.keys - CodingToolchainService.USER_ONLY_TOOLS).map { governedToolName ->
            GovernedCodingToolAdapter(
                toolchain = codingToolchainService,
                governedToolName = governedToolName,
                workspaceIdProvider = { workspaceRuntimeService.activeWorkspaceIdOrNull() },
                projectIdProvider = { workspaceRuntimeService.activeProjectIdOrNull() },
                fallbackPrincipalId = { localPrincipalId },
                approvalTokenProvider = { executionId, toolName ->
                    humanApprovalGate.findApprovedToken(executionId, toolName)
                }
            )
        }
    }

    val safeDiagnosticsTool: SafeDiagnosticsTool by lazy {
        val sandboxDir = File(appContext.filesDir, "workspaces").apply { if (!exists()) mkdirs() }
        SafeDiagnosticsTool(sandboxDir = sandboxDir)
    }

    // --- Executable Skills ---
    val cleanArchitectureSkill by lazy {
        CleanArchitectureScaffolderSkill(
            storagePort = workspaceStorage,
            projectIdProvider = { workspaceRuntimeService.activeProjectIdOrNull() }
        )
    }

    val securityAuditorSkill by lazy { SecurityAuditorSkill() }

    // ========================================================================
    // Phase 4 — Generalized Provider Architecture (single authoritative path)
    // ========================================================================

    val geminiBootstrap: GeminiBootstrap by lazy {
        GeminiBootstrap(appContext)
    }

    /**
     * EGRESS CONTROL (defect family 1 — scoped, fail-closed): the ONE
     * composition-root-owned transport guard shared by EVERY outbound
     * adapter (LLM, embeddings, search, MCP, discovery). It keeps a
     * per-workspace policy REGISTRY (an execution pinned to workspace A
     * keeps A's policy even after the user switches the active workspace),
     * evaluates requests against their OWN execution scope, and FAILS
     * CLOSED when the governing workspace has no pinned policy.
     */
    val egressControl: com.example.infrastructure.network.EgressControl by lazy {
        com.example.infrastructure.network.EgressControl()
    }

    /**
     * GAP-03 (Design Closure 2026, ADR-3): THE single authority for outbound
     * HTTP clients. Every client produced here installs the EgressControl
     * interceptor first — a policy deny (e.g. an OFFLINE workspace) aborts
     * before any socket is opened. The four formerly-bypassing paths (resource
     * validation pings, MCP adapter sessions, Radar GitHub/RSS discovery, the
     * ONNX semantic-model download) obtain their clients from this factory,
     * closing the audit's P0 egress bypasses.
     */
    val governedHttpClientFactory: com.example.infrastructure.network.GovernedHttpClientFactory by lazy {
        com.example.infrastructure.network.GovernedHttpClientFactory(egressControl = egressControl)
    }

    val protocolAdapterFactory: ProtocolAdapterFactory by lazy {
        ProtocolAdapterFactory(
            geminiBootstrap = geminiBootstrap,
            egressControl = egressControl,
            // GAP-07 (Design Closure 2026, ADR-4): IN_PROCESS embedding
            // resources (the bootstrapped "local-128") bind to the LOCAL
            // ROUTER — ONNX semantic vectors once provisioned, the same
            // 128d deterministic lexical space before. Provisioning the
            // semantic model now upgrades the ACTUAL document/memory
            // embedding path, not just the memory fallback.
            inProcessEmbeddingRouter = localEmbeddingRouter
        )
    }

    val resourceValidatorRegistry by lazy {
        // GAP-03: validation pings run under workspace egress policy.
        defaultResourceValidatorRegistry(
            geminiBootstrap = geminiBootstrap,
            egressControl = egressControl
        )
    }

    val generalizedProviderRepository: ProviderRepository by lazy {
        RoomProviderRepository(database.providerDao())
    }
    val generalizedServiceRepository: ProviderServiceRepository by lazy {
        RoomProviderServiceRepository(database.providerServiceDao())
    }
    val generalizedConfigurationRepository: ServiceConfigurationRepository by lazy {
        RoomServiceConfigurationRepository(
            dao = database.serviceConfigurationDao(),
            serviceDao = database.providerServiceDao()
        )
    }
    val generalizedHealthRepository: ServiceHealthRepository by lazy {
        RoomServiceHealthRepository(database.serviceHealthRecordDao())
    }
    val generalizedOfferingRepository: OfferingRepository by lazy {
        RoomOfferingRepository(database.serviceOfferingDao())
    }
    val generalizedUserPreferenceRepository: UserPreferenceRepository by lazy {
        RoomUserPreferenceRepository(database.userResourcePreferenceDao())
    }
    val generalizedResourceRecordRepository: ResourceRecordRepository by lazy {
        RoomResourceRecordRepository(database.resourceRecordDao())
    }

    /**
     * Single authoritative resource registry. `DurableResourceRegistryService`
     * is the in-memory facade backed by `ResourceRecordRepository` (Room). The
     * `ComponentRegistry` references this same instance so there is one source
     * of truth for resource identity, lifecycle, and health.
     */
    val durableResourceRegistryService: DurableResourceRegistryService by lazy {
        // STEP 1 stabilization (Workstream B): owned mirror scope (was: the
        // service's unmanaged default).
        DurableResourceRegistryService(
            generalizedResourceRecordRepository,
            mirrorScope = applicationScope
        )
    }

    /**
     * ComponentRegistry — Phase 4: contains only in-app runtime extensions
     * (tools, memory repository). It does NOT register LLM/Search/
     * Embedding providers — those are now `ResourceRecord`s authored by the
     * `ProviderControlPlaneService` via the control-plane resource repository
     * (which routes through the SAME DurableResourceRegistryService).
     *
     * GAP-CLOSURE P1-08: agents are NOT hardcoded here anymore — the
     * canonical durable [agentRegistryService] seeds and syncs them into
     * this registry (same store feeds the UI catalog AND the runtime).
     */
    val componentRegistry: ComponentRegistry by lazy {
        ComponentRegistry(durableResourceRegistryService).apply {
            registerMemoryRepository(memoryVectorStore)
            // GAP-02 part 2: the governed coding toolchain replaces the
            // retired workspace_file_tool as the production file path.
            governedCodingToolAdapters.forEach { registerTool(it) }
            registerTool(safeDiagnosticsTool)
        }
    }

    /**
     * GAP-CLOSURE P1-08/P1-09/P1-10: the CANONICAL durable agent registry
     * (Room `agent_definitions`). One source of agent truth — the same store
     * feeds the UI catalog and the runtime ComponentRegistry.
     */
    val agentRegistryService: com.example.application.agent.AgentRegistryService by lazy {
        com.example.application.agent.AgentRegistryService(database.agentDefinitionDao())
    }

    /** Loads (or seeds) the canonical agent catalog into the runtime registry. */
    private suspend fun syncCanonicalAgents() {
        agentRegistryService.ensureSeeded(canonicalDefaultAgents)
        agentRegistryService.syncInto(componentRegistry)
    }

    /**
     * Canonical default catalog (P1-08) — defined ONCE in
     * [com.example.application.agent.CanonicalAgentCatalog] and shared by the
     * durable seed, the runtime registry and the ViewModel cold-start fallback.
     */
    val canonicalDefaultAgents: List<com.example.domain.core.agent.AgentDefinition>
        get() = com.example.application.agent.CanonicalAgentCatalog.defaults

    /**
     * Authoritative control plane service. Operates on
     * Provider → ProviderService → ServiceConfiguration and resolves
     * protocol-specific adapters through ProtocolAdapterFactory. Resource
     * writes go through the SAME DurableResourceRegistryService used by
     * ComponentRegistry (Section 21: single write authority).
     */
    /**
     * CLOSURE P1-1 (audit §5/D1): the operational capability snapshot store —
     * the runtime's single truth surface for "what each resource PROVED it
     * can do". validateResource (via the injected control plane) is its only
     * writer; later consumers read from here.
     */
    val operationalResourceSnapshotStore by lazy {
        com.example.application.provider.OperationalResourceSnapshotStore()
    }

    val providerControlPlaneService: ProviderControlPlaneService by lazy {
        ProviderControlPlaneService(
            providerRepository = generalizedProviderRepository,
            serviceRepository = generalizedServiceRepository,
            configurationRepository = generalizedConfigurationRepository,
            healthRepository = generalizedHealthRepository,
            offeringRepository = generalizedOfferingRepository,
            resourceRecordRepository = RegistryBackedResourceRecordRepository(durableResourceRegistryService),
            userPreferenceRepository = generalizedUserPreferenceRepository,
            secureCredentialStorage = secureCredentialStorage,
            adapterFactory = protocolAdapterFactory,
            validatorRegistry = resourceValidatorRegistry,
            egressControl = egressControl,
            // FIX F-1: bridge materialized/validated adapters into the SAME
            // RuntimeAdapterResolver consumed by ExecutionService & RAG.
            runtimeAdapterResolver = componentRegistry.runtimeAdapterResolver,
            // CLOSURE P1-1: validation runs record their operational
            // capability snapshots here (generation + thinking probes).
            operationalSnapshotStore = operationalResourceSnapshotStore
        ).also { controlPlane ->
            // GOVERNANCE PHASE: provider/resource lifecycle transitions emit
            // REAL radar evidence through the late-bound sink (no second bus).
            controlPlane.radarEvidenceSink = { evidence ->
                capabilityRadarService.recordEvidence(evidence)
            }
            // GOVERNANCE PHASE: offering pricing discovered by the control
            // plane becomes versioned MODEL-scope pricing entries.
            controlPlane.pricingPublisher = { entry ->
                applicationScope.launch {
                    runCatching { economicGovernanceService.upsertPricing(entry) }
                }
            }
        }
    }

    // --- CBR-MDP Decision Intelligence ---
    /**
     * FIX D-1/D-4 (audit c03919d): the engine is backed by the persistent
     * tabular-MDP Q-table (Room `mdp_q_values`) — per-(region, action) values
     * and transition rates that survive app restarts.
     *
     * ARCHITECTURE BOUNDARY FIX (report: "domain → infrastructure violation"):
     * the CaseBase no longer takes a Room DAO directly; persistence flows
     * through the domain-owned [com.example.domain.core.decision.DecisionCaseStore]
     * port, implemented by RoomDecisionCaseStore in infrastructure. Persistence
     * failures inside the case base are COUNTED (honest accounting), never
     * silently swallowed.
     */
    val cbrMdpEngine: CbrMdpEngine by lazy {
        val decisionCaseStore: com.example.domain.core.decision.DecisionCaseStore =
            com.example.infrastructure.persistence.repository.RoomDecisionCaseStore(
                database.decisionCaseDao()
            )
        val persistentCaseBase = CaseBase(
            store = decisionCaseStore,
            persistenceScope = applicationScope
        )
        val mdpLearningStore: MdpLearningStore = RoomMdpLearningStore(database.mdpQValueDao())
        CbrMdpEngine(
            caseBase = persistentCaseBase,
            mdpStore = mdpLearningStore,
            persistenceScope = applicationScope
        )
    }

    // --- Extensibility Engine ---
    /**
     * FIX F-8 + P0 CONVERGENCE: the in-process MCP bridge tools are backed
     * by REAL executors — `workspace_summary` reads the ACTIVE workspace's
     * OWN sandbox statistics. Previously the bridge hard-read the LEGACY
     * shared project 1L (cross-workspace data bleed — audit step 12 §6);
     * now the project is resolved from the active workspace (pinned
     * execution scope first), and the tool fails HONESTLY when no project
     * is bound instead of reporting another workspace's files.
     */
    private val inProcessMcpTools: Map<String, suspend (Map<String, Any?>) -> com.example.domain.core.Outcome<com.example.domain.core.tools.ToolOutput, com.example.domain.core.tools.ToolFailure>> = mapOf(
        "workspace_summary" to { _ ->
            // CLOSURE P0: agent-invoked tools resolve their project from the
            // PINNED ExecutionScope ONLY — the live active-project fallback
            // could read a DIFFERENT workspace's project when the user
            // switches between acceptance and the tool call. No scope = no
            // agent execution context = honest refusal (the user-driven
            // surface goes through executeStandaloneTool, which provides a
            // scope).
            val mcpProjectId = kotlin.coroutines.coroutineContext[
                com.example.domain.core.execution.ExecutionScope.Key
            ]?.projectId?.takeIf { it > 0 }
            if (mcpProjectId == null) {
                // Fail honestly: no project bound to the active workspace —
                // NEVER fall back to the legacy shared project 1L.
                com.example.domain.core.Outcome.Error(
                    failure = com.example.domain.core.tools.ToolFailure.CapabilityUnavailable(
                        capabilityName = "workspace_summary",
                        message = "PROJECT_CONTEXT_REQUIRED: لا يوجد مشروع مرتبط بمساحة العمل النشطة — يرفض الجسر المحلي قراءة ملفات مشروع مشترك قديم."
                    ),
                    diagnosticMessage = "PROJECT_CONTEXT_REQUIRED"
                )
            } else when (val files = workspaceStorage.listFiles(mcpProjectId)) {
                is com.example.domain.core.Outcome.Success<*> -> {
                    @Suppress("UNCHECKED_CAST")
                    val entries = files.value as? List<com.example.domain.core.storage.WorkspaceFileEntry> ?: emptyList()
                    val totalBytes = entries.sumOf { it.sizeBytes }
                    val fileCount = entries.count { !it.isDirectory }
                    val dirCount = entries.count { it.isDirectory }
                    val summary = """[MCP Local Bridge: workspace_summary — REAL DATA]
- ملفات مساحة العمل النشطة: $fileCount
- المجلدات: $dirCount
- إجمالي الحجم: $totalBytes بايت
- أبرز الملفات: ${entries.take(5).joinToString(", ") { it.relativePath }}
                    """.trimIndent()
                    com.example.domain.core.Outcome.Success(
                        com.example.domain.core.tools.ToolOutput(
                            content = summary,
                            rawBytesCount = summary.toByteArray().size.toLong()
                        )
                    )
                }
                is com.example.domain.core.Outcome.Degraded<*, *> -> {
                    @Suppress("UNCHECKED_CAST")
                    val partial = files.partialValue as? List<com.example.domain.core.storage.WorkspaceFileEntry>
                    com.example.domain.core.Outcome.Degraded(
                        partialValue = com.example.domain.core.tools.ToolOutput(
                            content = "قراءة جزئية لملفات مساحة العمل (${partial?.size ?: 0} ملف)"
                        ),
                        reason = files.reason,
                        diagnosticMessage = files.diagnosticMessage
                    )
                }
                is com.example.domain.core.Outcome.Error<*> -> com.example.domain.core.Outcome.Error(
                    failure = com.example.domain.core.tools.ToolFailure.CapabilityUnavailable(
                        capabilityName = "workspace_summary",
                        message = files.diagnosticMessage ?: "تعذر قراءة ملفات مساحة العمل"
                    ),
                    diagnosticMessage = files.diagnosticMessage
                )
                else -> com.example.domain.core.Outcome.Error(
                    failure = com.example.domain.core.tools.ToolFailure.CapabilityUnavailable(
                        capabilityName = "workspace_summary",
                        message = "نتيجة غير معروفة من مخزن مساحة العمل"
                    )
                )
            }
        }
    )

    val extensionManager: ExtensionManager by lazy {
        ExtensionManager(
            // STEP 1 stabilization (Workstream B): owned scope (was: the
            // service's unmanaged default).
            coroutineScope = applicationScope,
            componentRegistry = componentRegistry,
            mcpClient = McpClient(
                egressControl = egressControl,
                inProcessTools = inProcessMcpTools,
                tokenProvider = { serverId ->
                    val stored = secureCredentialStorage.getSecret(ExtensionManager.mcpTokenAlias(serverId))
                    (stored as? com.example.domain.core.Outcome.Success)?.value
                }
            ),
            credentialStore = secureCredentialStorage,
            // P1-15 (audit 2026 §28): ONE egress-controlled IntegrationGateway
            // for the whole process (previously this constructed an UNGOVERNED
            // OkHttpClient outside EgressControl, and ExtensionManager could
            // silently build a SECOND one).
            integrationGateway = IntegrationGateway(egressControl = egressControl),
            extensionConfigDao = database.extensionConfigDao(),
            executableSkills = listOf(cleanArchitectureSkill, securityAuditorSkill)
        )
    }

    // --- Intelligence Radar ---
    val intelligenceRadarPipeline: IntelligenceRadarPipeline by lazy {
        IntelligenceRadarPipeline(
            // STEP 1 stabilization (Workstream B): owned scope (was: the
            // service's unmanaged default).
            coroutineScope = applicationScope,
            radarSources = listOf(
                // GAP-03: radar discovery clients are governed (OFFLINE
                // workspace → deny before any socket).
                GitHubReleasesRadarSource(
                    client = governedHttpClientFactory.create(
                        connectTimeoutSeconds = 6,
                        readTimeoutSeconds = 8
                    )
                ),
                RssFeedRadarSource(
                    client = governedHttpClientFactory.create(
                        connectTimeoutSeconds = 6,
                        readTimeoutSeconds = 8
                    )
                )
            ),
            radarItemDao = database.radarItemDao(),
            evolutionCandidateDao = database.evolutionCandidateDao(),
            // GAP-CLOSURE P1-17 (MEASURE): a REGISTERED capability's
            // measurement lands in the SAME capability-radar evidence stream
            // every other runtime evidence flows through (one loop, one bus).
            measurementRecorder = { candidate ->
                capabilityRadarService.recordEvidence(
                    com.example.domain.core.radar.CapabilityEvidence(
                        id = java.util.UUID.randomUUID().toString(),
                        capabilityKey = "acquired:${candidate.targetType.lowercase()}:${candidate.id}",
                        source = com.example.domain.core.radar.EvidenceSource.OPERATOR_ACTION,
                        outcome = com.example.domain.core.radar.EvidenceOutcome.SUCCESS,
                        confidence = candidate.confidence,
                        detail = "قياس أساسي لقدرة مكتسبة: ${candidate.title} (${candidate.stage.name})",
                        timestampEpochMs = System.currentTimeMillis()
                    )
                )
            }
        )
    }

    /**
     * RAG Pipeline — Phase 4: routed through the resource pipeline.
     * The embedding adapter is resolved via `DurableResourceRegistryService`
     * (no direct injection of a single concrete adapter). When no embedding
     * ResourceRecord is registered (e.g. first run before bootstrap), the
     * local in-process fallback is used explicitly so RAG keeps working.
     */
    val ragPipelineService: RagPipelineService by lazy {
        RagPipelineService(
            resourceRegistry = durableResourceRegistryService,
            runtimeAdapterResolver = componentRegistry.runtimeAdapterResolver,
            fallbackEmbeddingProvider = localEmbeddingRouter,
            persistenceService = knowledgePersistenceService,
            workspaceIdProvider = { workspaceRuntimeService.requireActiveWorkspaceId() }
        )
    }

    // ========================================================================
    // Governance Phase — Capability Radar + Economic Budget (first-class
    // domain subsystems: persistence -> services -> runtime -> decision ->
    // telemetry -> workspace -> UI; the observatory screen is the LAST hop.)
    // ========================================================================

    /** Radar persistence (Room v10: evidence, states, changes, recommendations). */
    val capabilityRadarPersistence: com.example.domain.ports.radar.CapabilityRadarPersistencePort by lazy {
        com.example.infrastructure.persistence.radar.RoomCapabilityRadarStore(
            evidenceDao = database.capabilityEvidenceDao(),
            stateDao = database.radarCapabilityStateDao(),
            changeDao = database.capabilityChangeDao(),
            recommendationDao = database.radarRecommendationDao()
        )
    }

    /** Economic persistence (Room v10: pricing, cost ledger, allocations). */
    val economicPersistence: com.example.infrastructure.persistence.budget.RoomEconomicStore by lazy {
        com.example.infrastructure.persistence.budget.RoomEconomicStore(
            pricingDao = database.pricingEntryDao(),
            ledgerDao = database.costLedgerEntryDao(),
            allocationDao = database.budgetAllocationDao()
        )
    }

    /**
     * The operational Capability & Evolution Radar: evidence-derived states,
     * persisted, event-driven from the SAME execution bus telemetry uses.
     */
    val capabilityRadarService: com.example.application.radar.CapabilityRadarService by lazy {
        com.example.application.radar.CapabilityRadarService(
            persistence = capabilityRadarPersistence,
            resourceSnapshotProvider = { durableResourceRegistryService.listResources() },
            embeddingSemanticProvisioned = { onnxSemanticEmbeddingAdapter.isProvisioned },
            scope = applicationScope
        )
    }

    /** RPM/TPM governor (in-memory windows; limits from config/discovery). */
    val rateLimitGovernor: com.example.application.budget.RateLimitGovernor by lazy {
        com.example.application.budget.RateLimitGovernor()
    }

    /**
     * v23 — the accounting budget core (approved 2026-10-14, "أعتمد الكل").
     * Four atomic operations over the five-table core; append-only ledger.
     * v25 (Stage 2): a fifth operation, postUsageActual, lands actual
     * costs with no surviving hold (I-3 promise + I-11 overage).
     */
    val budgetLedgerService: com.example.application.budget.BudgetLedgerService by lazy {
        com.example.application.budget.BudgetLedgerService(
            database = database,
            // STAGE 2B (WS-A): the ONE budget-currency conversion authority
            // for no-hold actuals (the gate converts estimates; the
            // settlement service converts surviving-hold actuals) — same
            // CurrencyConversionService, same windowed-rule discipline.
            fx = currencyConversionService
        )
    }

    /**
     * v25 — STAGE 2 pricing catalog (roadmap Phase 2): versioned pricing
     * profiles with an idempotent mirror of the legacy pricing_entries
     * surface (I-13). Resolution reproduces the engine's MODEL > SERVICE >
     * PROVIDER precedence — the parity the Phase-2 exit criterion tests.
     */
    val pricingCatalogService: com.example.application.budget.PricingCatalogService by lazy {
        com.example.application.budget.PricingCatalogService(database = database)
    }

    /**
     * v25 — STAGE 2 usage metering + itemized cost breakdown (roadmap
     * Phase 2): usage facts + line-by-line cost calculations with exact
     * decimal evidence and the G08 HALF_UP rounding policy.
     */
    val costBreakdownService: com.example.application.budget.CostBreakdownService by lazy {
        com.example.application.budget.CostBreakdownService(
            database = database,
            pricingCatalog = pricingCatalogService
        )
    }

    /**
     * v25 — STAGE 2 settlement hooks (I-5, the registered FIRST Stage-2
     * item): accountUsage settles the execution's holds against the actual
     * cost (settle + release + overage posting), closing the
     * authorize → accountUsage cycle that Stage 1 left open.
     */
    val holdSettlementService: com.example.application.budget.HoldSettlementService by lazy {
        com.example.application.budget.HoldSettlementService(
            database = database,
            ledger = budgetLedgerService,
            telemetry = telemetryService,
            fx = currencyConversionService
        )
    }

    /**
     * v26 — STAGE 3 currency conversion (roadmap Phase 3, gate G03):
     * windowed, directional FX rules with exact-decimal rates and the
     * versioned HALF_UP micro rounding policy. Fail-closed: no covering
     * rule is NEVER an assumed 1:1. Also feeds the I-18 settlement
     * conversion path.
     */
    val currencyConversionService: com.example.application.budget.CurrencyConversionService by lazy {
        com.example.application.budget.CurrencyConversionService(database = database)
    }

    /** STAGE 2C — the FX-rule operational management surface (view +
     *  immutable registration over the same conversion authority). */
    val fxRuleManagementService: com.example.application.budget.FxRuleManagementService by lazy {
        com.example.application.budget.FxRuleManagementService(
            database = database,
            fx = currencyConversionService
        )
    }

    /**
     * FIW Stage 3 — the entitlements management surface (the accruals
     * engine's first UI consumer: view + validated registration).
     */
    val entitlementManagementService: com.example.application.budget.EntitlementManagementService by lazy {
        com.example.application.budget.EntitlementManagementService(
            database = database,
            entitlements = entitlementService
        )
    }

    /**
     * v26 — STAGE 3 provider billing import (roadmap Phase 3): the
     * programmatic landing surface for invoice data — immutable records,
     * external-id dedup (I-14), amount-consistency honesty, corrections
     * via adjusts_billing_record_id chains.
     */
    val providerBillingService: com.example.application.budget.ProviderBillingService by lazy {
        com.example.application.budget.ProviderBillingService(database = database)
    }

    /**
     * v26 — STAGE 3 reconciliation (roadmap Phase 3, gates G03 + G04):
     * provider invoice vs internal itemized cost — comparison currency =
     * provider billing currency, single windowed conversion, difference
     * classification via adjustments, and the DRAFT → FINALIZED / REVOKED
     * finality machine with DB-level enforcement.
     */
    val reconciliationService: com.example.application.budget.ReconciliationService by lazy {
        com.example.application.budget.ReconciliationService(
            database = database,
            fx = currencyConversionService
        )
    }

    /**
     * v26 — STAGE 3 entitlements (the accruals layer): auditable
     * entitlement records with exactly-one-of value shapes and
     * idempotent append-only consumption. Spend routing (which
     * entitlement pays first) is the Stage-4 intelligence — this layer
     * records, it does not decide (I-29).
     */
    val entitlementService: com.example.application.budget.EntitlementService by lazy {
        com.example.application.budget.EntitlementService(database = database)
    }

    /**
     * v27 — STAGE 4 evidence & sources network (the ONLY Phase-4 gap-matrix
     * row: "evidence + 12 جدول ربط بأدوار وثقة وفترات وشرط دليل أساسي عند
     * النشر"). Immutable typed evidence, the twelve link tables, and the
     * service half of the PRIMARY-evidence-at-authorization guard (I-35 —
     * the DB half is the trigger family).
     */
    val evidenceService: com.example.application.budget.EvidenceService by lazy {
        com.example.application.budget.EvidenceService(database = database)
    }

    /**
     * v27 — STAGE 4 budget-depletion forecast (roadmap Phase-4 exit
     * criterion: the warning is issued at least 7 days before depletion,
     * with acceptable accuracy, on actual data). Daily burn from the
     * posted ledger, weighted moving average, projection + confidence,
     * early-warning audit events over the EXISTING telemetry channel.
     */
    val budgetForecastService: com.example.application.budget.BudgetForecastService by lazy {
        com.example.application.budget.BudgetForecastService(
            ledger = budgetLedgerService,
            database = database,
            telemetry = telemetryService
        )
    }

    /**
     * v27 — STAGE 4 live dashboard feeds (Flows straight from Room: the
     * per-period balance equation, the ledger/holds feeds, calculated
     * cost by provider over the pricing chain).
     */
    val budgetDashboardService: com.example.application.budget.BudgetDashboardService by lazy {
        com.example.application.budget.BudgetDashboardService(database = database)
    }

    /**
     * STAGE 7 — the THEME settings store (the appearance policy): one
     * DataStore-backed key (theme_mode) consumed by the shell to resolve
     * the dark/light scheme at composition time. The AppLockSettingsDataStore
     * precedent applied to appearance.
     */
    val themeSettings: com.example.infrastructure.preferences.ThemeSettingsDataStore by lazy {
        com.example.infrastructure.preferences.ThemeSettingsDataStore(
            dataStoreFile = java.io.File(appContext.filesDir, com.example.infrastructure.preferences.ThemeSettingsDataStore.FILE_NAME),
            // STEP 1 FINAL STABILIZATION (Workstream A): the DataStore's actor
            // runs in the container's OWNED scope — the AppLockSettingsDataStore
            // precedent. The constructor's default scope is UNMANAGED: nothing
            // could ever cancel it, so the file stayed registered in
            // androidx.datastore's process-wide activeFiles set forever — a
            // second container on the same filesDir (every Activity recreation
            // under the old Activity-owned wiring) then crashed with
            // "There are multiple DataStores active for the same file". With
            // the scope owned, cancelling it completes the DataStore actor and
            // RELEASES the file (deterministic hand-over), and in production
            // the single Application-owned container never needs a hand-over
            // at all.
            scope = applicationScope
        )
    }

    /**
     * STAGE 7 (user round 3): the screenshot-protection (FLAG_SECURE)
     * policy store — secure by default, toggled from the Settings privacy
     * category, applied by the shell (MainActivity). Same file-scoped
     * DataStore pattern as the theme settings.
     */
    val privacySettings: com.example.infrastructure.preferences.PrivacySettingsDataStore by lazy {
        com.example.infrastructure.preferences.PrivacySettingsDataStore(
            dataStoreFile = java.io.File(appContext.filesDir, com.example.infrastructure.preferences.PrivacySettingsDataStore.FILE_NAME),
            // STEP 1 FINAL STABILIZATION (Workstream A): owned scope, same as
            // themeSettings above — MainActivity.onCreate's blocking read
            // below the first frame is this store's FIRST use in the process,
            // and it must be the only one.
            scope = applicationScope
        )
    }

    /**
     * v27 — STAGE 4 accounting-actuals feed (the decision-engine bridge,
     * roadmap Circle 1): the REAL balance-equation state as context
     * features — the engine learns from accounting, not estimates.
     * Monetary credits only; never absolute money in the feature vector
     * (I-39).
     */
    val budgetActualsFeed: com.example.application.budget.BudgetActualsFeed by lazy {
        com.example.application.budget.BudgetActualsFeed(
            ledger = budgetLedgerService,
            entitlements = entitlementService,
            database = database
        )
    }

    /**
     * The economic governance facade: pricing resolution, cost ledger,
     * hierarchical budgets with enforceable policies, rate-limit gate,
     * pre-execution authorization and post-execution accounting.
     *
     * v23 WIRING FLAG (documented per the approved Day 8-9 sequence): when
     * ENABLE_HOLD_BASED_BUDGET_GATE is true, authorize() consults the
     * hold-based core whenever an active accounting policy covers the
     * request's scope; requests with NO such policy run the legacy
     * budget_allocations path VERBATIM (full retro-compatibility, و.6).
     * Set to false to isolate any issue by returning to the pure legacy
     * behavior with zero database involvement.
     *
     * v25 (I-17): the Stage-2 breakdown recorder is wired ON — its writes
     * are additive-only and failure-isolated, so existing behavior is
     * untouched; the settlement hooks activate together with the hold gate
     * (no new flag — without holds there is nothing to settle, and the
     * no-hold posting path only fires under an active accounting policy).
     */
    val economicGovernanceService: com.example.application.budget.EconomicGovernanceService by lazy {
        com.example.application.budget.EconomicGovernanceService(
            pricingRepository = economicPersistence,
            costLedger = economicPersistence,
            allocationRepository = economicPersistence,
            rateLimitGovernor = rateLimitGovernor,
            telemetry = telemetryService,
            scope = applicationScope,
            holdBasedBudgetCore = if (ENABLE_HOLD_BASED_BUDGET_GATE) {
                com.example.application.budget.HoldBasedBudgetGate(budgetLedgerService)
            } else {
                null
            },
            holdSettlement = holdSettlementService,
            costBreakdownRecorder = costBreakdownService
        )
    }

    // --- GOVERNED RUNTIME (Phase 1: admission-controlled execution) ---

    /**
     * Honest host isolation assessment: Android in-app execution provides
     * ONLY the per-app sandbox (UID + app data dir). There is no process
     * boundary, no network firewall, no syscall filter — so code-execution
     * tools are DENIED at admission rather than executed with a false
     * isolation claim.
     */
    val sandboxLifecycleService: SandboxLifecycleService by lazy {
        SandboxLifecycleService(hostIsolationLevel = IsolationLevel.APP_SANDBOX_BEST_EFFORT)
    }

    /**
     * P1-15 / §17 FIX (audit 2026 — human approval was NOT durable): the
     * production approval store is now Room-backed (`human_approval_requests`,
     * v15) — approvals and one-shot tokens survive process death. The
     * volatile [InMemoryHumanApprovalStore] remains available for tests that
     * explicitly want volatile semantics; production wiring never uses it.
     */
    val humanApprovalStore: HumanApprovalStorePort by lazy {
        com.example.infrastructure.governed.RoomHumanApprovalStore(
            dao = database.humanApprovalRequestDao()
        )
    }

    val humanApprovalGate: HumanApprovalGate by lazy {
        // The approval lifecycle (requested / approved / rejected / expired / consumed / refused /
        // cancelled) is audited through the same sink as admission decisions.
        HumanApprovalGate(store = humanApprovalStore, audit = admissionAuditPort)
    }

    val admissionAuditPort: AdmissionAuditPort by lazy {
        // Admission decisions flow into the SAME audit trail the rest of
        // the system uses (Room-backed via TelemetryService).
        AdmissionAuditPort { severity, actor, action, resourceType, resourceId, decision, reason, workspaceId, attributes ->
            telemetryService.recordAudit(
                AuditEvent(
                    id = java.util.UUID.randomUUID().toString(),
                    severity = AuditSeverity.entries.firstOrNull { it.name == severity } ?: AuditSeverity.WARN,
                    actor = actor,
                    action = action,
                    resourceType = resourceType,
                    resourceId = resourceId,
                    decision = decision,
                    reason = reason,
                    workspaceId = workspaceId,
                    attributes = attributes
                )
            )
        }
    }

    /** Principal authorization seam (production: consent deferred to stage 9). */
    val principalAuthorizationPort: PrincipalAuthorizationPort by lazy {
        PrincipalAuthorizationPort { principalType, principalId, resourceType, resourceId, permission, workspaceId ->
            // GAP-02 part 2 (Design Closure 2026, ADR-2c — consent
            // unification): sensitive-tool CONSENT no longer hard-denies at
            // stage 2. Stage 9 is the single consent authority — standing
            // EXECUTE grant (consentGrantPort, device-user-aware), one-shot
            // approval token, or a persisted PAUSE (NEEDS_HUMAN_APPROVAL)
            // that the approvals surface renders. Previously the exact-
            // principal grant requirement HERE made the Phase-1 approve-
            // once loop unreachable in production for consent-requiring
            // tools (the pause could never be created), and the USER-
            // principal "allow always" grant never matched the AGENT-
            // principal check — the loop was closed only in test fixtures.
            // Stage 2 retains the principal-VALIDITY seam: in this
            // single-user product every principal is user-configured
            // (agents from the canonical catalog; the user is the device
            // principal) → true. The security-ceiling, risk, path, budget,
            // rate, approval and sandbox stages still gate everything.
            true
        }
    }

    /**
     * P0-1: single declaration lookup shared by the admission pipeline —
     * the governed coding toolchain's STATIC registry first (no service
    * construction — the companion exists precisely to avoid the circular
    * dependency), then the live runtime adapter declarations (in-app tools,
    * MCP bridge tools). NEVER null for a tool that is actually registered.
     */
    private fun resolveToolDeclarationFor(toolName: String): com.example.domain.core.tools.ToolDeclaration? {
        com.example.application.governed.CodingToolchainService.Companion.declarations[toolName]?.let { return it }
        return runCatching {
            componentRegistry.runtimeAdapterResolver.listToolDeclarations()
                .firstOrNull { it.name.equals(toolName, ignoreCase = true) }
        }.getOrNull()
    }

    /** Budget gate adapter over EconomicGovernanceService.authorize(). */
    val budgetAuthorizationPort: BudgetAuthorizationPort by lazy {
        BudgetAuthorizationPort { request: ToolAdmissionRequest ->
            // GAP-05 (Design Closure 2026, ADR-5): the admission budget check
            // now carries the HONEST resource identity. LOCAL tools (file /
            // diagnostics) are declared isLocalResource=true — they consume
            // no cash budget, so a HARD_LIMIT allocation cannot deny them
            // (this is the ADR-5(b) documented policy, mirrored in the
            // GovernanceScreen text). REMOTE tools (MCP servers reached via
            // a materialized resource — request.remoteResourceId) carry
            // their real resourceId so the governor's rate scope and any
            // pricing entries apply BEFORE the call.
            val result = economicGovernanceService.authorize(
                com.example.domain.core.budget.EconomicAuthorizationRequest(
                    executionId = request.executionId,
                    workspaceId = request.workspaceId,
                    agentId = request.principalId,
                    taskId = null,
                    providerId = null,
                    serviceId = null,
                    modelId = null,
                    resourceId = request.remoteResourceId,
                    isLocalResource = request.remoteResourceId == null,
                    expectedTotalTokens = request.estimatedTokens,
                    actionTypeCode = "TOOL:${request.toolName}"
                )
            )
            BudgetAuthorizationOutcome(
                verdict = when (result.decision) {
                    com.example.domain.core.budget.EconomicGateDecision.ALLOWED -> BudgetAuthorizationVerdict.ALLOWED
                    com.example.domain.core.budget.EconomicGateDecision.WARNED -> BudgetAuthorizationVerdict.WARNED
                    com.example.domain.core.budget.EconomicGateDecision.DENIED -> BudgetAuthorizationVerdict.DENIED
                    com.example.domain.core.budget.EconomicGateDecision.DOWNGRADE -> BudgetAuthorizationVerdict.DOWNGRADE
                    com.example.domain.core.budget.EconomicGateDecision.LOCAL_FALLBACK -> BudgetAuthorizationVerdict.LOCAL_FALLBACK
                    com.example.domain.core.budget.EconomicGateDecision.APPROVAL_REQUIRED -> BudgetAuthorizationVerdict.APPROVAL_REQUIRED
                },
                reason = result.reason
            )
        }
    }

    /**
     * THE single ordered admission gate for every governed tool request.
     * Production path policy resolves workspace roots through the same
     * sandboxed directories SandboxWorkspaceStorageAdapter uses.
     */
    val admissionControlService: AdmissionControlService by lazy {
        // P0-1: the STATIC coding declarations (companion) are used to avoid
        // the AdmissionControlService ⇄ CodingToolchainService construction
        // cycle; live adapter declarations resolve the rest.
        AdmissionControlService(
            toolDeclarations = ToolDeclarationResolver { name -> resolveToolDeclarationFor(name) },
            principalAuthorization = principalAuthorizationPort,
            securityGuard = securityGuardService,
            budgetAuthorization = budgetAuthorizationPort,
            rateLimitCheck = { scopeKey -> rateLimitGovernor.tryAcquire(scopeKey) },
            approvalGate = humanApprovalGate,
            sandboxService = sandboxLifecycleService,
            sandboxPlanner = com.example.domain.core.security.sandbox.SandboxPlanPort { tool, arguments, projectId, runId ->
                sandboxPlanBuilder.plan(tool, arguments, projectId, runId)
            },
            auditSink = admissionAuditPort,
            // GAP-02 part 2 (ADR-2c): standing-consent check at stage 9 —
            // device-user-aware (the "allow always" surface grants to the
            // USER principal; that covers the agents acting for this user).
            consentGrantPort = ConsentGrantPort { request ->
                permissionGrantService.checkCoveringDeviceUser(
                    request.principalType,
                    request.principalId,
                    SecurableResourceType.TOOL,
                    request.toolName,
                    com.example.domain.core.security.governance.Permission.EXECUTE,
                    request.workspaceId
                )
            },
            workspaceRootResolver = { projectId ->
                val dir = File(appContext.filesDir, "workspaces/proj_$projectId")
                if (dir.exists()) dir.canonicalPath else null
            },
            canonicalResolver = { path -> File(path).canonicalPath }
        )
    }

    /**
     * One MCP session to a runner endpoint. [pin] (the approved runner's certificate key, for https)
     * is enforced by the transport; without it the handshake still records the key the server
     * presented so that approving the runner can pin it.
     */
    private fun openRunnerConnection(
        server: com.example.domain.core.extension.McpServerDescriptor,
        pin: String?
    ): com.example.infrastructure.tools.RunnerConnection {
        val base = governedHttpClientFactory.create(connectTimeoutSeconds = 6, readTimeoutSeconds = 80).newBuilder()
        val recorder = com.example.infrastructure.network.TlsPinning.apply(base, server.endpointUri, pin)
        val session = com.example.infrastructure.mcp.McpSession(
            endpoint = server.endpointUri,
            transport = com.example.infrastructure.mcp.OkHttpMcpTransport(
                server.endpointUri,
                // Longer than the runner's 70s ceiling.
                base.build(),
                egressControl
            ),
            bearerToken = {
                val stored = secureCredentialStorage.getSecret(ExtensionManager.mcpTokenAlias(server.id))
                (stored as? com.example.domain.core.Outcome.Success)?.value
            }
        )
        return com.example.infrastructure.tools.RunnerConnection(session) { recorder.lastLeafPin.get() }
    }

    private fun openRunnerSession(server: com.example.domain.core.extension.McpServerDescriptor) =
        openRunnerConnection(server, null).session

    /** Which endpoints the USER trusts as sandbox runners (never inferred from tool names). */
    val sandboxRunnerTrust: com.example.infrastructure.tools.SandboxRunnerTrust by lazy {
        com.example.infrastructure.tools.SandboxRunnerTrust(
            secrets = secureCredentialStorage,
            servers = {
                extensionManager.mcpServers.value.filter { !it.endpointUri.startsWith("inprocess://") }
            },
            openSession = ::openRunnerConnection
        )
    }

    val sandboxOutputStaging: com.example.infrastructure.tools.SandboxOutputStaging by lazy {
        com.example.infrastructure.tools.SandboxOutputStaging(workspaceStorage) { line ->
            // Ids, hashes and outcomes only — never file content.
            database.auditEventDao().insert(
                com.example.infrastructure.persistence.entities.AuditEventEntity(
                    actorType = "SYSTEM",
                    actorId = "sandbox-output-staging",
                    action = "SANDBOX_OUTPUT_APPLY",
                    resourceType = "WORKSPACE",
                    resourceId = "sandbox-outputs",
                    sourceScopeType = "WORKSPACE",
                    sourceScopeId = "",
                    targetScopeType = "WORKSPACE",
                    targetScopeId = "",
                    policy = "AI-V0-SEC-SBX-02",
                    result = line.substringBefore(' '),
                    reason = line,
                    workspaceId = null,
                    projectId = null,
                    occurredAtEpochMs = System.currentTimeMillis()
                )
            )
        }
    }

    val sandboxPlanBuilder: com.example.infrastructure.tools.SandboxPlanBuilder by lazy {
        com.example.infrastructure.tools.SandboxPlanBuilder(workspaceStorage, sandboxRunnerTrust, sandboxOutputStaging)
    }

    /**
     * The production isolated runner: the user-trusted external runner, or the
     * honest refusal (with its audit trail) when none is trusted.
     */
    val mcpSandboxRunner: com.example.infrastructure.tools.McpSandboxRunnerAdapter by lazy {
        com.example.infrastructure.tools.McpSandboxRunnerAdapter(
            planner = sandboxPlanBuilder,
            staging = sandboxOutputStaging,
            openSession = ::openRunnerSession,
            fallback = com.example.infrastructure.tools.HonestUnavailableRunnerAdapter(database),
            audit = { request, result ->
                database.auditEventDao().insert(
                    com.example.infrastructure.persistence.entities.AuditEventEntity(
                        actorType = "AGENT",
                        actorId = request.requestedBy,
                        action = "ISOLATED_RUN",
                        resourceType = "EXECUTION",
                        resourceId = request.executionId,
                        sourceScopeType = "WORKSPACE",
                        sourceScopeId = request.workspaceId,
                        targetScopeType = "PROJECT",
                        targetScopeId = request.projectId.toString(),
                        policy = request.runKind.name,
                        result = result.substringBefore(':'),
                        reason = result,
                        workspaceId = request.workspaceId,
                        projectId = request.projectId,
                        occurredAtEpochMs = System.currentTimeMillis()
                    )
                )
            }
        )
    }

    val isolatedExecutionRunner: com.example.domain.ports.execution.IsolatedExecutionRunnerPort
        get() = mcpSandboxRunner

    val sandboxTerminalService: com.example.application.governed.SandboxTerminalService by lazy {
        com.example.application.governed.SandboxTerminalService(
            toolchain = codingToolchainService,
            gate = humanApprovalGate,
            scope = {
                val workspaceId = workspaceRuntimeService.activeWorkspaceIdOrNull()
                val projectId = workspaceRuntimeService.activeProjectIdOrNull()
                if (workspaceId == null || projectId == null) null else workspaceId to projectId
            },
            userId = { localPrincipalId },
            runner = mcpSandboxRunner,
            closeSandbox = { mcpSandboxRunner.closeSession(it) }
        )
    }

    val codingToolchainService: CodingToolchainService by lazy {
        CodingToolchainService(
            admission = admissionControlService,
            workspaceStorage = workspaceStorage,
            // D-FIW-1 continuation: the production runner contract is wired
            // — an unavailable runner REFUSES through the contract (with the
            // audit row), which the toolchain surfaces honestly.
            isolatedRunner = isolatedExecutionRunner,
            runOutputs = sandboxOutputStaging
        )
    }

    // --- Decision & Execution ---
    val decisionService: DecisionService by lazy {
        DecisionService(
            cbrMdpEngine = cbrMdpEngine,
            resourceCapabilityGraph = componentRegistry.resourceCapabilityGraph,
            securityGuard = securityGuardService,
            userPreferenceRepository = generalizedUserPreferenceRepository,
            // REAL delegation candidates: the planner consults the registered
            // agent catalog when the current agent lacks required capabilities.
            agentCatalog = { componentRegistry.listAgents() },
            // GOVERNANCE PHASE: pre-execution economic + capability gates.
            economicGovernance = economicGovernanceService,
            capabilityRadar = capabilityRadarService
        ).apply {
            // P1-1 (audit 2026 §8 — DecisionContext truth): the planner sees
            // the REAL capability graph derived from the authoritative
            // DurableResourceRegistryService, and the REAL registered tool
            // names from the RuntimeAdapterResolver. Planner state == world
            // state; no more empty capabilities/tools.
            liveCapabilityDescriptorsProvider = {
                durableResourceRegistryService.listResources().flatMap { record ->
                    record.capabilities.map { cap ->
                        com.example.domain.core.capability.CapabilityDescriptor(
                            type = cap,
                            providerId = record.providerId,
                            resourceType = record.resourceType.name,
                            isLocal = record.isLocal,
                            state = when (record.healthStatus) {
                                com.example.domain.core.provider.HealthStatus.HEALTHY ->
                                    com.example.domain.core.capability.CapabilityState.AVAILABLE
                                com.example.domain.core.provider.HealthStatus.DEGRADED ->
                                    com.example.domain.core.capability.CapabilityState.DEGRADED
                                else -> com.example.domain.core.capability.CapabilityState.UNAVAILABLE
                            },
                            attributes = mapOf(
                                "resourceId" to record.resourceId.value,
                                "lifecycleState" to record.lifecycleState.name
                            )
                        )
                    }
                }
            }
            liveToolNamesProvider = {
                componentRegistry.runtimeAdapterResolver.listToolDeclarations().map { it.name }
            }
        }
    }

    val executionService: ExecutionService by lazy {
        ExecutionService(
            runtimeAdapterResolver = componentRegistry.runtimeAdapterResolver,
            resourceRegistry = durableResourceRegistryService,
            securityGuard = securityGuardService,
            extensionManager = extensionManager,
            memoryRepositoryProvider = { componentRegistry.getMemoryRepository() }
        ).apply {
            // REAL multi-agent delegation wiring (audit 2026 fix): the
            // execution layer resolves child agents through the registry and
            // executes them through the orchestrator with structured
            // concurrency (parent cancellation cancels the child).
            registryAgentResolver = { agentId -> componentRegistry.getAgent(agentId) }
            // -----------------------------------------------------------
            // P0-1 / P1-11 (audit 2026 §15/§33 — Universal Execution
            // Authority): THE admission gate is wired into the agent-loop
            // execution kernel itself. Every EXECUTE_TOOL / EXECUTE_MCP /
            // MODEL_TOOL_CALL now passes through the SAME ordered pipeline
            // as the governed coding toolchain — no parallel ungoverned
            // execution path remains.
            admissionControl = admissionControlService
            // P1-2: tool lifecycle authority — a REVOKED tool can no longer
            // be executed through any path even if its adapter is registered.
            toolLifecycleEnforcer = { toolName ->
                toolLifecycleService.isToolExecutable(toolName)
            }
            // P1-12: circuit breaker becomes a real fail-fast authority for
            // provider-backed actions (LLM / search).
            circuitBreakerGate = circuitBreakerService
            // P1-3: search intelligence runs INSIDE the production search
            // path, over the authoritatively resolved adapter.
            searchIntelligence = { query, provider ->
                searchIntelligenceService.searchIntelligent(query, provider)
            }
        }
    }

    val observationService: ObservationService by lazy { ObservationService() }
    val outcomeService: OutcomeService by lazy { OutcomeService() }

    val agentOrchestrator: AgentOrchestrator by lazy {
        AgentOrchestrator(
            // STEP 1 stabilization (Workstream B): owned scope (was: the
            // service's unmanaged default).
            coroutineScope = applicationScope,
            registry = componentRegistry,
            securityGuard = securityGuardService,
            decisionService = decisionService,
            budgetActualsFeed = budgetActualsFeed,
            executionService = executionService,
            observationService = observationService,
            outcomeService = outcomeService,
            taskDao = database.taskDao(),
            // GAP-CLOSURE P0-05/P0-06: the action idempotency ledger — durable
            // intention → outcome records for exactly-once recovery.
            actionIntentDao = database.actionIntentDao(),
            // GOVERNANCE PHASE: economic governance (token quota gate +
            // usage accounting into the cost ledger).
            economicGovernanceService = economicGovernanceService
        ).also { orchestrator ->
            // P1-8 (audit 2026 §18 — startup race): every execution awaits the
            // bootstrap readiness barrier before entering the loop — resource
            // restore, Q-table load, canonical agent sync and the recovery
            // sweep complete BEFORE any execution runs.
            orchestrator.readinessGate = { awaitRuntimeReadiness() }
            // GOVERNANCE PHASE: workspace scoping for accounting/evidence/
            // decision context. GAP-CLOSURE P0-02/P0-03: the provider is
            // consulted ONCE at execution start to PIN the canonical context;
            // when no workspace is active the execution fails CLOSED with
            // WORKSPACE_CONTEXT_REQUIRED (no silent "default" scope).
            orchestrator.workspaceIdProvider = { workspaceRuntimeService.activeWorkspaceIdOrNull() }
            // P0 CONVERGENCE (audit step 12 §6): the workspace's sandbox
            // project is pinned INTO the canonical execution context at
            // launch, so mid-run workspace switches cannot re-target agent
            // file operations (FileSystemTool / skills / MCP local bridge all
            // resolve the pinned scope first). No implicit 1L ever.
            orchestrator.projectIdProvider = { workspaceRuntimeService.activeProjectIdOrNull() }
            // GAP-07 (Design Closure 2026, ADR-4): knowledge-corpus probe —
            // CHAT-contract executions with a non-empty corpus (pinned
            // workspace) nominate a RETRIEVE_KNOWLEDGE candidate, so chat
            // answers are grounded when knowledge exists.
            orchestrator.knowledgeCorpusProbe = { workspaceId ->
                database.documentChunkDao().countForWorkspace(workspaceId) > 0
            }
            // REPAIR ORDER §20 — the PINNED workspace's authoritative policy,
            // read from persistence BY ID once at launch (never the
            // currently-active StateFlow: a mid-run workspace switch must not
            // change a live execution's governance).
            orchestrator.pinnedWorkspacePolicyProvider = { workspaceId ->
                workspaceRuntimeService.autonomyPolicyForWorkspace(workspaceId)?.name
            }
            // REPAIR ORDER §3B — DURABLE consent requests: when a genuinely
            // sensitive action is blocked and no admissible alternative
            // remains, a human-approval request is RECORDED so the user can
            // actually see and resolve it (the previously unreachable
            // approval surface).
            orchestrator.approvalRequester = { executionId, toolName, prompt, justification ->
                runCatching {
                    humanApprovalGate.requestApproval(
                        executionId = executionId,
                        toolName = toolName,
                        riskLevel = "HIGH",
                        prompt = prompt,
                        justification = justification
                    )
                }.getOrNull()
            }
            // Delegation executor: child tasks run through the same closed
            // loop (DECIDE → EXECUTE → OBSERVE), so children persist their
            // own task rows, emit their own traces, and honour the same
            // cancellation scope as the parent.
            executionService.delegationExecutor = { childAgent, childTask ->
                orchestrator.executeTask(childAgent, childTask)
            }
            // RAG wiring (audit 2026 fix): RETRIEVE_KNOWLEDGE actions in the
            // agent loop now query the real document knowledge base.
            executionService.ragRetrievalProvider = { query, topK ->
                ragPipelineService.retrieveRelevantContext(query, topK)
            }
            // Observability wiring (audit 2026 fix): every execution event
            // becomes a persisted trace node + metric sample — the trace
            // previously vanished when the in-memory stream ended.
            telemetryService.subscribeToExecutionEvents(
                orchestrator.executionEventPublisher
            )
            // GOVERNANCE PHASE: the radar subscribes to the SAME bus (no
            // second event bus) — execution outcomes become capability
            // evidence.
            capabilityRadarService.subscribeToExecutionEvents(
                orchestrator.executionEventPublisher
            )
            capabilityRadarService.workspaceIdProvider = { workspaceRuntimeService.activeWorkspaceIdOrNull() }
            // GOVERNANCE PHASE: rate-limit encounters from the execution
            // layer close the RPM/TPM windows in the governor.
            executionService.rateLimitRecorder = { providerId, modelId, resourceId, _, retryAfterMs ->
                economicGovernanceService.recordRateLimitEncounter(providerId, modelId, resourceId, retryAfterMs)
            }
            // GAP-05 (Design Closure 2026, ADR-5): the pre-execution economic
            // gate on every LLM step — HARD_LIMIT + rate windows now deny
            // BEFORE the provider call, not only at decide-time.
            executionService.economicGovernance = economicGovernanceService
            // GAP-02 (Design Closure 2026, ADR-2c): APPROVAL TOKEN TRANSPORT —
            // when the user has approved the consent request for this
            // (executionId, toolName), the token rides the admission request
            // and stage 9 consumes it exactly once. Closes the consent loop.
            executionService.approvalTokenProvider = { executionId, toolName ->
                humanApprovalGate.findApprovedToken(executionId, toolName)
            }
            // Security governance wiring (audit 2026 fix): tool/MCP/delegation
            // permission checks are enforced through the permission service.
            executionService.permissionGrantService = permissionGrantService

            // AUTONOMY + BUDGET GOVERNORS (defect family 4): agent autonomy
            // and budget governance now derive from AUTHORITATIVE effective
            // policy — the more restrictive of the WORKSPACE's stored policy
            // (authoritative) and the task's persisted policy — instead of
            // raw caller-supplied authority. An explicit EXECUTE grant counts
            // as recorded consent.
            //
            // REPAIR ORDER §20: the orchestrator now resolves the effective
            // policy ONCE at launch (pinned workspace policy from persistence
            // BY ID ⊔ task constraints) and passes it in — the governor no
            // longer re-reads the CURRENTLY-ACTIVE workspace mid-execution
            // (scope mismatch: a live execution's governance must never
            // change because the user switched workspaces).
            orchestrator.autonomyGovernor = { agent, action, isSensitive, taskPolicy ->
                val effective = taskPolicy
                val evaluation = agentLifecycleService.evaluateAutonomy(
                    agent.identity.id, effective, action.type.name, isSensitive
                )
                if (evaluation.isAllowed) {
                    evaluation
                } else if (evaluation.requireHumanConsent && !action.targetId.isNullOrBlank()) {
                    // An explicit EXECUTE grant IS recorded consent. CLOSURE
                    // P0: resolved against the PINNED execution scope ONLY —
                    // never the live active workspace (a mid-execution
                    // switch must not change the governing authority, and an
                    // execution without a scope has no workspace authority
                    // at all: null restricts the check to GLOBAL grants,
                    // which is fail-closed by construction).
                    val workspaceId = com.example.domain.core.execution.ExecutionScope
                        .currentWorkspaceIdOrNull()
                    val granted = runCatching {
                        // GAP-02 part 2: device-user-aware standing consent —
                        // the USER-principal "allow always" grant covers the
                        // agent acting for that user.
                        permissionGrantService.checkCoveringDeviceUser(
                            principalType = com.example.domain.core.security.governance.PrincipalType.AGENT,
                            principalId = agent.identity.id.value,
                            resourceType = com.example.domain.core.security.governance.SecurableResourceType.TOOL,
                            resourceId = action.targetId,
                            permission = com.example.domain.core.security.governance.Permission.EXECUTE,
                            workspaceId = workspaceId
                        )
                    }.getOrDefault(false)
                    if (granted) {
                        evaluation.copy(
                            isAllowed = true,
                            requireHumanConsent = false,
                            reason = "سياسة فعّالة ${effective.name}: الموافقة مُستوفاة بمنح إذن EXECUTE صريح."
                        )
                    } else {
                        evaluation
                    }
                } else {
                    evaluation
                }
            }
            orchestrator.budgetGovernor = { agent, task, accumulatedTokens ->
                // Effective budget: the AGENT's durable budget intersected
                // with the task quota (authoritative, not caller-supplied).
                val effectiveMax = minOf(agent.budget.maxTokens, task.budget.tokenLimit)
                agentLifecycleService.evaluateBudget(
                    agent.identity.id,
                    com.example.domain.core.agent.AgentBudget(
                        maxTokens = effectiveMax,
                        usedTokens = accumulatedTokens
                    )
                )
            }

            // CANONICAL AUTHORITY BOUNDARY (defect family 2): even when the
            // grant service is unavailable, authorization decisions are
            // audited through the SAME telemetry audit trail (one authority).
            executionService.authorizationAuditSink = { severity, actor, action, resourceType, resourceId, decision, reason, workspaceId ->
                telemetryService.recordAudit(
                    AuditEvent(
                        id = java.util.UUID.randomUUID().toString(),
                        severity = when (severity) {
                            com.example.domain.core.security.governance.AuditSeverity.INFO -> AuditSeverity.INFO
                            com.example.domain.core.security.governance.AuditSeverity.WARN -> AuditSeverity.WARN
                            com.example.domain.core.security.governance.AuditSeverity.ERROR -> AuditSeverity.ERROR
                            com.example.domain.core.security.governance.AuditSeverity.CRITICAL -> AuditSeverity.CRITICAL
                        },
                        actor = actor,
                        action = action,
                        resourceType = resourceType,
                        resourceId = resourceId,
                        decision = decision,
                        reason = reason,
                        workspaceId = workspaceId
                    )
                )
            }
        }
    }

    /**
     * D-FIW-8 (FIW Stage 4 + continuation round 2): the unified execution
     * center's read-only aggregation authority — ONE service joining the
     * records the system ACTUALLY persisted for a single execution, with
     * the workspace scope gate and the per-currency ACTUAL/ESTIMATED cost
     * split. Wired into [ExecutionDetailViewModelFactory] below — the
     * center is reachable from the Tasks board, the live chat banner and
     * the activity feed (see WorkspaceRoutes.EXECUTION_DETAIL).
     */
    val executionInspectionService: com.example.application.execution.ExecutionInspectionService by lazy {
        com.example.application.execution.ExecutionInspectionService(database)
    }

    /**
     * D-FIW-10 (continuation round 2) — the model picker's honest economic
     * card authority (pricing precedence MODEL > SERVICE > PROVIDER with
     * the resource's DISCOVERED offering id, entitlement applicability,
     * context window, configured rate limits). Wired into
     * [ProvidersViewModelFactory] below — the model picker row now renders
     * the REAL card instead of a hardcoded «غير مسجل» line.
     */
    val modelEconomicsProjectionService: com.example.application.budget.ModelEconomicsProjectionService by lazy {
        com.example.application.budget.ModelEconomicsProjectionService(
            database = database,
            economics = economicGovernanceService,
            entitlementManagement = entitlementManagementService
        )
    }

    /**
     * GAP-11 (Design Closure 2026) — workspace-scoped task board read
     * authority for the tasks surface (TaskDao.getAllTasksFlow /
     * getTasksForWorkspaceFlow previously had zero production callers).
     */
    val taskBoardService: com.example.application.orchestration.TaskBoardService by lazy {
        com.example.application.orchestration.TaskBoardService(database.taskDao())
    }

    // Workflow Engine — now durably persisted (audit 2026 fix).
    val workflowEngine: WorkflowEngine by lazy {
        WorkflowEngine(
            orchestrator = agentOrchestrator,
            persistenceService = workflowPersistenceService,
            // P0-02/P0-03: the workflow PINS its workspace once at start;
            // awaiting bootstrap makes cold-start runs deterministic.
            workspaceIdProvider = {
                workspaceRuntimeService.awaitActiveWorkspaceId()
                    ?: throw com.example.application.workspace.NoActiveWorkspaceStateException(
                        "NO_ACTIVE_WORKSPACE: لا يمكن بدء خطة عمل دون مساحة عمل نشطة."
                    )
            },
            // ----------------------------------------------------------------------
            // CANONICAL AGENT BINDING (report gap: "workflow steps use
            // synthetic agents"): every step resolves its DURABLE registry
            // agent — assignedAgentId first, then a role match; when no
            // durable role agent exists yet, one is MATERIALIZED into the
            // registry (origin PLANNER) and registered into the runtime —
            // so steps execute through REAL agents (system prompt,
            // capabilities, budget, workspace scope, version, lifecycle),
            // never throwaway synthetic ones.
            // ----------------------------------------------------------------------
            agentResolver = { step ->
                resolveWorkflowStepAgent(step)
            }
        )
    }

    /**
     * Canonical-agent resolution policy for workflow steps: durable
     * registry first (pinned id → role match → materialize-and-register).
     * Every resolution path is AUDITED (defect family 3: explicit fallback
     * behavior, when legitimately allowed, is an intentional recorded policy
     * decision) and a failed PIN throws an explicit error the engine turns
     * into an honest step failure — never a silent role fallback.
     */
    private suspend fun resolveWorkflowStepAgent(
        step: com.example.domain.core.workflow.StepNode
    ): com.example.domain.core.agent.AgentDefinition {
        val workspaceId = runCatching { workspaceRuntimeService.activeWorkspaceIdOrNull() }.getOrNull()
        when (val resolution = agentRegistryService.resolveStepAgentDetailed(
            role = step.agentRole,
            workspaceId = workspaceId,
            assignedAgentId = step.assignedAgentId
        )) {
            is com.example.application.agent.AgentRegistryService.StepAgentResolution.Pinned -> {
                auditAgentBinding(step, "PINNED", resolution.agent.identity.id.value)
                componentRegistry.registerAgent(resolution.agent)
                return resolution.agent
            }
            is com.example.application.agent.AgentRegistryService.StepAgentResolution.RoleMatched -> {
                auditAgentBinding(step, "ROLE_MATCHED", resolution.agent.identity.id.value)
                componentRegistry.registerAgent(resolution.agent)
                return resolution.agent
            }
            is com.example.application.agent.AgentRegistryService.StepAgentResolution.PinnedAgentUnavailable -> {
                if (step.assignedAgentId.isNullOrBlank()) {
                    // No pin and no role agent yet — the DECLARED materialization
                    // policy (an intentional decision, audited below).
                } else {
                    // REPAIR (defect family 3): an exact pin that cannot be
                    // honoured FAILS the binding honestly — it must never
                    // silently degrade into a role/materialized fallback.
                    auditAgentBinding(step, "PIN_UNAVAILABLE", step.assignedAgentId)
                    throw IllegalStateException(resolution.reason)
                }
            }
        }
        // MATERIALIZE a durable role agent (PLANNER-authored) so future runs
        // resolve it from the registry — the registry stays canonical. This
        // is the DECLARED fallback policy for un-pinned steps and is audited.
        val materialized = agentRegistryService.saveAgent(
            com.example.domain.core.agent.AgentDefinition(
                identity = com.example.domain.core.agent.AgentIdentity(
                    id = com.example.domain.core.agent.AgentId("agent_role_${step.agentRole.name.lowercase()}"),
                    name = "وكيل ${step.agentRole.displayName}",
                    role = step.agentRole,
                    description = "وكيل قانوني منشأ لتنفيذ خطوات دور ${step.agentRole.displayName} في خطط العمل.",
                    systemPrompt = step.agentRole.defaultSystemPrompt
                ),
                allowedCapabilities = setOf(
                    com.example.domain.core.capability.CapabilityType.LLM_GENERATION,
                    com.example.domain.core.capability.CapabilityType.STREAMING,
                    com.example.domain.core.capability.CapabilityType.TOOL_EXECUTION
                ),
                budget = com.example.domain.core.agent.AgentBudget(maxTokens = 30000)
            ),
            origin = "PLANNER"
        )
        auditAgentBinding(step, "MATERIALIZED_ROLE_AGENT", materialized.identity.id.value)
        componentRegistry.registerAgent(materialized)
        return materialized
    }

    /** Records the agent-binding policy decision in the audit trail. */
    private suspend fun auditAgentBinding(
        step: com.example.domain.core.workflow.StepNode,
        policy: String,
        resolvedAgentId: String
    ) {
        runCatching {
            telemetryService.recordAudit(
                AuditEvent(
                    id = java.util.UUID.randomUUID().toString(),
                    severity = AuditSeverity.INFO,
                    actor = "workflow_engine",
                    action = "WORKFLOW_STEP_AGENT_BINDING",
                    resourceType = "AGENT",
                    resourceId = resolvedAgentId,
                    decision = policy,
                    reason = "سياسة ربط الوكيل بخطوة '${step.id}' (الدور: ${step.agentRole.name})",
                    attributes = mapOf(
                        "stepId" to step.id,
                        "assignedAgentId" to (step.assignedAgentId ?: "(none)")
                    )
                )
            )
        }
    }

    // Use Cases
    val executeAgentTaskUseCase: ExecuteAgentTaskUseCase by lazy {
        ExecuteAgentTaskUseCase(agentOrchestrator)
    }

    val executeWorkflowUseCase: ExecuteWorkflowUseCase by lazy {
        ExecuteWorkflowUseCase(workflowEngine)
    }

    val manageMemoryUseCase: ManageMemoryUseCase by lazy {
        ManageMemoryUseCase(memoryRepository = memoryVectorStore)
    }

    val manageWorkspaceFilesUseCase: ManageWorkspaceFilesUseCase by lazy {
        ManageWorkspaceFilesUseCase(workspaceStorage)
    }

    /**
     * D-FIW-7 (FIW Stage 2 + continuation round 2): the REFERENCE-REBINDING
     * move authority — the Files surface's rename/move path routes through
     * THIS service (never a bare disk move again: a rename through
     * moveProjectFile alone left every recorded artifact/version/turn
     * reference silently broken). Recoverable: the durable move-state rows
     * (DB v30) + the bootstrap recovery pass.
     */
    val workspaceEntryMoveService: com.example.application.usecases.WorkspaceEntryMoveService by lazy {
        com.example.application.usecases.WorkspaceEntryMoveService(database, workspaceStorage)
    }

    // GAP-19 (Design Closure 2026, ADR-6 step 2): business rules extracted
    // from MainViewModel into application use-cases.
    val decisionSimulationUseCase: com.example.application.usecases.DecisionSimulationUseCase by lazy {
        com.example.application.usecases.DecisionSimulationUseCase(cbrMdpEngine)
    }

    val connectProviderUseCase: com.example.application.usecases.ConnectProviderUseCase by lazy {
        com.example.application.usecases.ConnectProviderUseCase(providerControlPlaneService)
    }

    val manageWorkspaceBudgetUseCase: com.example.application.usecases.ManageWorkspaceBudgetUseCase by lazy {
        com.example.application.usecases.ManageWorkspaceBudgetUseCase(economicGovernanceService)
    }

    /**
     * STAGE 2 (economic governance activation) — the modern accounting
     * budget policy MANAGEMENT surface: first policy + first period on
     * explicit user configuration, immutable new policy versions on edit,
     * new accounting periods on rollover, verified no-ops on repeated
     * identical writes. Writes go through budgetLedgerService (the ONE
     * accounting engine); the legacy budget_allocations path is untouched
     * and stays authoritative for workspaces that never configure a modern
     * policy.
     */
    val budgetPolicyManagementService: com.example.application.budget.BudgetPolicyManagementService by lazy {
        com.example.application.budget.BudgetPolicyManagementService(
            database = database,
            ledger = budgetLedgerService,
            allocationRepository = economicPersistence
        )
    }

    /**
     * STAGE 2 — the verified pricing MANAGEMENT surface: user-entered unit
     * prices recorded as USER_CONFIG evidence through the existing pricing
     * domain (pricing_entries) and mirrored into the versioned catalog
     * (PricingCatalogService — reproducible historical resolution). No
     * parallel pricing authority; UNKNOWN stays UNKNOWN.
     */
    val pricingManagementService: com.example.application.budget.PricingManagementService by lazy {
        com.example.application.budget.PricingManagementService(
            pricingRepository = economicPersistence,
            pricingCatalog = pricingCatalogService,
            // STAGE 2B (WS-D): the identity probe against the REAL provider
            // registry — a pricing entry referencing an unknown provider or
            // service is honestly flagged (warning, never silent validity;
            // the write stays possible for pre-registration).
            identityProbe = { providerId, serviceId ->
                val provider = database.providerDao().getById(providerId)
                if (provider == null) {
                    com.example.application.budget.PricingManagementService.PricingIdentityStatus.PROVIDER_UNKNOWN
                } else if (serviceId == null) {
                    com.example.application.budget.PricingManagementService.PricingIdentityStatus.PROVIDER_AND_SERVICE_FOUND
                } else {
                    val config = database.serviceConfigurationDao().getLatestByServiceId(serviceId)
                    if (config == null) {
                        com.example.application.budget.PricingManagementService.PricingIdentityStatus.PROVIDER_FOUND_SERVICE_UNKNOWN
                    } else {
                        com.example.application.budget.PricingManagementService.PricingIdentityStatus.PROVIDER_AND_SERVICE_FOUND
                    }
                }
            }
        )
    }

    // ========================================================================
    // Phase 5 — P0/P1 Intelligence Layer (audit remediation)
    // ========================================================================
    // Each service below closes one of the gaps identified in the audit:
    //   - TelemetryService             → Observability (25-35% → 55%)
    //   - MemoryLifecycleService       → Memory Intelligence (35-40% → 55%)
    //   - ToolLifecycleService         → Tool Ecosystem (30-40% → 55%)
    //   - SearchIntelligenceService    → Search Intelligence (35-40% → 55%)
    //   - AgentLifecycleService        → Agent Intelligence (35-40% → 55%)
    //   - WorkflowPersistenceService   → Workflow Intelligence (40-45% → 55%)
    //   - TaskDecompositionService     → Task Intelligence (40-45% → 55%)
    // (Design Closure 2026: WorkspaceContextEngine + RagIntelligenceService
    //  from this list were deleted — wired with zero production consumers;
    //  see docs/PRODUCT-DECISIONS.md D-7/D-10.)
    //   - CircuitBreakerService        → Production Resilience (35-45% → 55%)
    //   - PermissionGrantService       → Security Governance (40-45% → 55%)
    //   - DecisionIntelligenceService  → Decision Intelligence (~45% → 55%)
    //   - ExtensionLifecycleService    → MCP/Extensions (40-45% → 55%)

    val telemetryPort: TelemetryPort by lazy {
        RoomTelemetryRepository(
            // STEP 1 stabilization (Workstream B): owned write scope (was: the
            // repository's unmanaged default — its async DB writers could
            // land on the shared DB after a test's teardown closed it).
            writeScope = applicationScope,
            metricEventDao = database.metricEventDao(),
            auditTrailDao = database.auditTrailDao(),
            executionTraceDao = database.executionTraceDao(),
            executionLogDao = database.executionLogDao(),
            // GAP-24 (Design Closure 2026, ADR-8): the unified audit reader
            // merges the §30 audit_events table into the live activity feed.
            auditEventDao = database.auditEventDao()
        )
    }

    val telemetryService: TelemetryService by lazy {
        // STEP 1 stabilization (Workstream B): owned scope (was: the service's
        // unmanaged default).
        TelemetryService(telemetryPort, scope = applicationScope).also { service ->
            // CLOSURE P0: telemetry attribution is EXECUTION-BINDING ONLY.
            // The old live-workspace fallback (mis-attributing late events of
            // unbound executions to whatever workspace was active at landing
            // time) was removed — an event with no binding is honestly
            // UNATTRIBUTED (null), never a fabricated active-workspace id.
        }
    }

    val memoryLifecycleService: MemoryLifecycleService by lazy {
        // (ADR-7 fate — D-9: rank/forget/storeScoped/retrieveScoped deleted
        // with the zero-caller APIs; the embeddingProvider + memoryRepository
        // constructor params were never read by the surviving surface.)
        MemoryLifecycleService(
            memoryDao = database.memoryDao(),
            namespaceDao = database.agentMemoryNamespaceDao()
        )
    }

    // (ADR-7/ADR-4 fate — DELETED: WorkspaceContextEngine. Every input path
    // was dead (registerResource/registerDependency/recordExecutionActivity
    // had zero callers) so resource_edges was never written, events had zero
    // collectors, and the ONLY production-read surface — the suggestions
    // flow feeding a dashboard stat + a feed line — was permanently EMPTY.
    // Its no-op lock (eventsLock.let{} that never acquired) was latent only
    // because no writer ever ran. The resource_edges TABLE/DAO/entity stay
    // schema-registered (no v18 touch in this phase); they are droppable at
    // the next ADR-1 schema change. See docs/PRODUCT-DECISIONS.md D-10.)

    val toolLifecycleService: ToolLifecycleService by lazy {
        ToolLifecycleService(
            toolLifecycleDao = database.toolLifecycleDao(),
            toolHealthDao = database.toolHealthDao(),
            toolAuditDao = database.toolAuditDao(),
            permissionGrantDao = database.permissionGrantDao(),
            declarationProvider = { toolId ->
                // Audit 2026 fix: robust resolution by SUFFIX match on the
                // declaration name (the previous substring hack
                // `substringAfter("tool_").substringBefore("_")` mis-parsed
                // most real ids). The service's own declaration cache is
                // consulted first; this provider covers in-app tools.
                runCatching {
                    componentRegistry.runtimeAdapterResolver.listToolDeclarations()
                        .firstOrNull { toolId.endsWith(it.name) || toolId.contains(it.name) }
                }.getOrNull()
            }
        ).apply {
            // Pre-cache in-app tool declarations so lifecycle state machine
            // (validate/authorize/expose) works for them from the start.
            // GAP-02 part 2: the governed toolchain adapters replace the
            // retired workspace_file_tool.
            governedCodingToolAdapters.forEach { adapter ->
                cacheDeclaration("tool_${adapter.declaration.name}", adapter.declaration)
            }
            cacheDeclaration("tool_safe_diagnostics_tool", safeDiagnosticsTool.declaration)
        }
    }

    val searchIntelligenceService: SearchIntelligenceService by lazy {
        // P0 CONVERGENCE: the offline local-workspace search fallback is now
        // WIRED (previously dead: no storage port) and scoped to the ACTIVE
        // workspace's own project — never the legacy shared 1L.
        SearchIntelligenceService(
            searchProvider = com.example.infrastructure.search.MultiSourceSearchAdapter(
                workspaceStoragePort = workspaceStorage,
                projectIdProvider = { workspaceRuntimeService.activeProjectIdOrNull() },
                egressControl = egressControl
            )
        )
    }

    // (ADR-4/ADR-7 fate — DELETED: RagIntelligenceService. Tested-only with
    // zero production callers while the LIVE pipeline (RagPipelineService)
    // already ships hybrid retrieval — semantic 0.6 + lexical F1 0.4 +
    // contains-boost rerank + bounded scan — UNDER the gap-closed guards
    // (scope-mode isolation, embedding-compat boundary, Arabic
    // normalization, per-chunk retrievalMode). V2's BM25/RRF/heuristic-
    // rerank delta over that is marginal and does not justify a second
    // retrieval authority — the exact DUPLICATED AUTHORITY pattern this
    // audit eliminates. Agentic retrieval (ADR-4 medium-term) stays on the
    // redesign track. See docs/PRODUCT-DECISIONS.md D-7.)

    val agentLifecycleService: AgentLifecycleService by lazy {
        // REPAIR (defect family 4): dryRun now executes through the REAL
        // governed kernel (decision → governance → execution) instead of a
        // validation no-op; agent revisions are persisted in the durable
        // `agent_revisions` ledger so the version chain survives process
        // death and remains reproducible.
        AgentLifecycleService(
            memoryLifecyclePort = memoryLifecycleService,
            sandboxExecutor = { agent, testPrompt ->
                // A REAL governed execution with a bounded SANDBOX budget —
                // every kernel gate (security, permissions, budget,
                // telemetry) applies exactly as in production execution.
                val sandboxTask = com.example.domain.core.task.TaskDefinition(
                    id = com.example.domain.core.task.TaskId(
                        "dryrun_${java.util.UUID.randomUUID().toString().take(8)}"
                    ),
                    assignedAgentId = agent.identity.id,
                    input = com.example.domain.core.task.TaskInput(rawPrompt = testPrompt),
                    constraints = com.example.domain.core.task.TaskConstraints(
                        autonomyPolicy = com.example.domain.core.task.AutonomyPolicy.SUPERVISED,
                        maxRetries = 0,
                        timeoutMs = 30_000L
                    ),
                    budget = com.example.domain.core.task.TaskBudget(
                        tokenLimit = minOf(agent.budget.maxTokens, 4_000)
                    )
                )
                val start = System.currentTimeMillis()
                val summary = agentOrchestrator.executeTaskDetailed(
                    agent = agent,
                    task = sandboxTask,
                    pinnedWorkspaceId = workspaceRuntimeService.activeWorkspaceIdOrNull()
                )
                com.example.application.agent.SandboxExecutionOutcome(
                    isSuccessful = summary.outcome is com.example.domain.core.Outcome.Success<*>,
                    responseSummary = when (val o = summary.outcome) {
                        is com.example.domain.core.Outcome.Success<*> ->
                            (o.value as? String)?.take(400) ?: "تم التنفيذ بنجاح"
                        is com.example.domain.core.Outcome.Degraded<*, *> ->
                            "تنفيذ متدهور: ${o.diagnosticMessage.take(200)}"
                        is com.example.domain.core.Outcome.Error<*> ->
                            "فشل التنفيذ: ${o.diagnosticMessage.take(200)}"
                        else -> "نتيجة غير معروفة"
                    },
                    durationMs = System.currentTimeMillis() - start,
                    tokensConsumed = summary.totalTokensConsumed,
                    executionId = summary.executionId
                )
            },
            revisionStore = com.example.infrastructure.persistence.repository.RoomAgentRevisionStore(
                database.agentRevisionDao()
            )
        )
    }

    val workflowPersistenceService: WorkflowPersistenceService by lazy {
        WorkflowPersistenceService(
            workflowExecutionDao = database.workflowExecutionDao(),
            workflowStepStateDao = database.workflowStepStateDao()
        )
    }

    val taskDecompositionService: TaskDecompositionService by lazy {
        TaskDecompositionService(taskDao = database.taskDao())
    }

    val circuitBreakerService: CircuitBreakerService by lazy { CircuitBreakerService() }

    /**
     * GAP-17 closure (Phase 4): persists breaker STATE CHANGES to
     * tool_health_snapshots (identity mapping: resourceId ↔ toolId — this
     * sink is the only production writer of those rows). Fail-open: counted
     * + stderr, never blocks the execution path. Restore happens in
     * [bootstrapRuntime].
     */
    val circuitBreakerStateSink: com.example.application.resilience.CircuitBreakerStateSink by lazy {
        com.example.application.resilience.CircuitBreakerStateSink(
            service = circuitBreakerService,
            writer = { resourceId, snapshot ->
                database.toolHealthDao().upsert(
                    com.example.infrastructure.persistence.entities.ToolHealthSnapshotEntity(
                        toolId = resourceId,
                        totalCalls = snapshot.totalCalls.toLong(),
                        successCount = snapshot.successCount.toLong(),
                        failureCount = snapshot.failureCount.toLong(),
                        degradedCount = 0L,
                        averageLatencyMs = 0.0,
                        p95LatencyMs = 0L,
                        lastFailureCode = snapshot.lastFailureCode,
                        lastErrorMessage = snapshot.lastErrorMessage,
                        circuitState = snapshot.state.storageCode,
                        openedAtEpochMs = snapshot.openedAtEpochMs,
                        lastUpdatedEpochMs = snapshot.lastUpdatedEpochMs
                    )
                )
            }
        )
    }

    val permissionGrantService: PermissionGrantService by lazy {
        PermissionGrantService(
            permissionGrantDao = database.permissionGrantDao(),
            telemetryPort = telemetryPort,
            // GAP-02 part 2 (ADR-2c): the device-local user — "allow always"
            // grants (USER principal) cover the agents acting for this user.
            deviceUserPrincipalId = { localPrincipalId }
        )
    }

    val decisionIntelligenceService: DecisionIntelligenceService by lazy {
        DecisionIntelligenceService(
            decisionCaseDao = database.decisionCaseDao(),
            cbrMdpEngine = cbrMdpEngine
        )
    }

    val extensionLifecycleService: ExtensionLifecycleService by lazy {
        // STEP 1 stabilization (Workstream B): owned scope (was: the service's
        // unmanaged default).
        ExtensionLifecycleService(
            extensionConfigDao = database.extensionConfigDao(),
            scope = applicationScope
        )
    }

    // ==================================================================
    // v13 — DURABLE SESSIONS + WORKFLOW LIBRARY (report gap-closure)
    // ==================================================================

    /**
     * DURABLE CONVERSATION SESSIONS (report gap: "Sessions NOT FIXED —
     * deleted without a durable replacement"): workspace-scoped sessions
     * (chat_sessions/chat_turns) with mode (QUICK_CHAT/AGENT), exact model
     * pins, turn/aggregate persistence — browsable, reopenable, resumable.
     */
    val conversationSessionService: com.example.application.session.ConversationSessionService by lazy {
        com.example.application.session.ConversationSessionService(
            repository = com.example.infrastructure.persistence.repository.RoomConversationSessionRepository(
                database = database,
                sessionDao = database.conversationSessionDao(),
                turnDao = database.conversationTurnDao(),
                // FUNCTIONAL CLOSURE (Phase 1 §9, DB v19): the durable
                // capability-result / approval-block store.
                timelineEventDao = database.chatTimelineEventDao()
            ),
            workspaceIdProvider = { workspaceRuntimeService.requireActiveWorkspaceId() }
        )
    }

    /**
     * WORKFLOW LIBRARY (report gap: "workflow library/history NOT FIXED"):
     * the USER-AUTHORED workflow definition as a durable, re-editable,
     * clonable, run-recorded workspace asset.
     */
    val workflowLibraryService: com.example.application.workflow.WorkflowLibraryService by lazy {
        com.example.application.workflow.WorkflowLibraryService(
            workflowDefinitionDao = database.workflowDefinitionDao(),
            planSerializer = workflowPersistenceService,
            workspaceIdProvider = { workspaceRuntimeService.requireActiveWorkspaceId() }
        )
    }

    /**
     * P1-8 FIX (audit 2026 §18 — bootstrap not synchronized with runtime
     * readiness): the bootstrap completion BARRIER. `bootstrapRuntime()`
     * completes it when resource restore, Q-table load, canonical agent
     * sync, recovery sweep and budget seeding are DONE. Executions gate on
     * [awaitRuntimeReadiness] (wired into AgentOrchestrator.readinessGate)
     * so no execution can race a half-initialized runtime. A timeout
     * (15s) audits an honest warning and proceeds — the gate must never
     * deadlock the app on a slow/failed bootstrap step.
     */
    private val runtimeReadiness = kotlinx.coroutines.CompletableDeferred<Unit>()

    /** TRUE once the runtime bootstrap completed successfully. */
    val isRuntimeReady: Boolean get() = runtimeReadiness.isCompleted

    /**
     * Awaits bootstrap completion with a bounded timeout. Returns false
     * (and records an honest WARN audit event) when bootstrap is late —
     * callers proceed with a degraded-but-attributed runtime.
     */
    suspend fun awaitRuntimeReadiness(timeoutMs: Long = 15_000L): Boolean {
        val ready = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { runtimeReadiness.await() }
        if (ready == null) {
            runCatching {
                telemetryService.recordAudit(
                    AuditSeverity.WARN,
                    actor = "bootstrap",
                    action = "runtime_readiness_timeout",
                    resourceType = "runtime",
                    resourceId = "bootstrap",
                    decision = "DEGRADED",
                    reason = "انتهت مهلة انتظار جهوزية التشغيل (${timeoutMs}ms) — يُتابع التنفيذ بتشغيل غير مكتمل التهيئة (مُسجَّل بأمانة)."
                )
            }
        }
        return ready != null
    }

    /**
     * First-run bootstrap (parity with the legacy default providers): seeds
     * local embedding + multi-source search + Gemini provider records, then
     * validates ONLY the zero-network in-process resources.
     *
     * Audit 2026 fix — this function was previously DEAD CODE (never called
     * from anywhere): adapter restore, MDP Q-table load, memory decay, and
     * task resumption never ran. It is now invoked once from MainActivity
     * (application scope, never the main thread).
     */
    fun bootstrapRuntime() {
        applicationScope.launch {
            try {
                durableResourceRegistryService.eagerLoad()
                cbrMdpEngine.loadPersistedQTable()
            // ----------------------------------------------------------------------
            // STAGE 1A — RESERVATION-LIFETIME BOOKKEEPING (failure-isolated):
            // (a) pre-fix UNBOUNDED holds (written with expires_at = NULL
            //     before the finite-TTL policy) are stamped with their
            //     would-be expiry so the EXISTING lazy balance filter and
            //     expiry sweep can reclaim them — no row is deleted, no
            //     ledger entry rewritten (append-only, trigger-guarded);
            // (b) holds whose expiry already elapsed are marked EXPIRED
            //     (visibility bookkeeping only — availability already
            //     ignored them lazily). This sweep is NOT the expiry
            //     mechanism: enforcement is the gate's finite TTL + the
            //     balance query's expiry filter, which need no restart and
            //     no worker. Idempotent by construction.
            // ----------------------------------------------------------------------
            runCatching {
                budgetLedgerService.boundLegacyHolds()
                budgetLedgerService.expireHolds()
                // STAGE 2B (WS-B): stored-status convergence for ENDED,
                // fully-settled periods (bookkeeping only — the DERIVED
                // dashboard lifecycle is already honest; periods with
                // outstanding holds are left OPEN by design).
                budgetLedgerService.closeEligiblePeriods()
            }.onFailure { recordBootstrapDegradation("HOLD_EXPIRY_SWEEP_FAILED", it) }
            // ----------------------------------------------------------------------
            // EGRESS ENFORCEMENT WIRING (report gap: sandbox network-egress
            // restrictions) — REPAIRED (defect family 1): the workspace's
            // network policy is PINNED per workspace (a registry, so an
            // execution pinned to a previous workspace keeps its policy after
            // a mid-run switch), the ACTIVE workspace governs unscoped
            // user-driven requests, and requests with NO governing policy
            // fail CLOSED. An OFFLINE workspace can never dial out, from any
            // adapter — and one blocked sandbox session can never affect
            // another session or workspace.
            // ----------------------------------------------------------------------
            // CLOSURE FINAL STAGE (§5/item 3 — A4): process-lifetime observers
            // launch DIRECTLY on the SUPERVISED applicationScope — never as
            // children of this bootstrap coroutine's plain Job. One escaped
            // Error previously cancelled the bootstrap Job and silently
            // killed ALL observers (egress policy pinning, session egress
            // blocks, approval expiry, breaker persistence) for the whole
            // process; each observer also guards PER-EMISSION so one bad
            // value never ends it.
            // ----------------------------------------------------------------------
            applicationScope.launch {
                workspaceRuntimeService.activeWorkspace.collect { workspace ->
                    runCatching {
                        if (workspace != null) {
                            egressControl.pinWorkspacePolicy(workspace.id, workspace.networkPolicy)
                        }
                        egressControl.setActiveWorkspace(workspace?.id)
                    }
                }
            }
            // SESSION-SCOPED EGRESS BLOCKS (defect family 1): a governed
            // sandbox session with a NO_NETWORK egress policy blocks egress
            // ONLY for requests carrying that session's scope — never for
            // unrelated sessions or workspaces. Blocks are released on
            // terminal states (no stale leaks after sandbox teardown).
            applicationScope.launch {
                sandboxLifecycleService.sessionsState.collect { sessions ->
                    runCatching {
                        val blocked = sessions.filter { session ->
                            session.limits.networkPolicy ==
                                com.example.domain.core.runtime.SandboxNetworkPolicy.NO_NETWORK &&
                                session.state != com.example.domain.core.runtime.SandboxLifecycleState.DESTROYED &&
                                session.state != com.example.domain.core.runtime.SandboxLifecycleState.FAILED
                        }
                        blocked.forEach { session ->
                            egressControl.blockSession(session.workspaceId, session.sessionId)
                        }
                        val activeIds = blocked.map { it.sessionId }.toSet()
                        sessions
                            .filter { it.sessionId !in activeIds }
                            .forEach { session -> egressControl.unblockSession(session.sessionId) }
                    }
                }
            }
            // GAP-CLOSURE P1-08: seed/sync the canonical durable agent catalog
            // into the runtime registry BEFORE any execution can start.
            runCatching { syncCanonicalAgents() }
                .onFailure { recordBootstrapDegradation("CANONICAL_AGENT_SYNC_FAILED", it) }
            providerControlPlaneService.ensureBootstrapDefaults()
            providerControlPlaneService.restoreAdaptersForPersistedResources()
            // Phase 5 — memory decay + workflow/task resume on startup.
            // GAP-13 (Design Closure 2026): bootstrap-step failures are AUDITED
            // (WARN) instead of silently swallowed — the runCatching keeps
            // startup resilient, but every degradation is now visible.
            runCatching { memoryLifecycleService.applyDecay() }
                .onFailure { recordBootstrapDegradation("MEMORY_DECAY_FAILED", it) }
            // GAP-12 (Design Closure 2026): consolidation NEVER crosses
            // workspace boundaries — the global default previously merged
            // near-duplicate memories from DIFFERENT workspaces (the survivor
            // took the first row's workspaceId). Each workspace consolidates
            // within its own scope; global (workspaceId IS NULL) memories
            // consolidate among themselves only.
            runCatching {
                database.workspaceDao().getAllWorkspaces().forEach { ws ->
                    memoryLifecycleService.consolidate(workspaceId = ws.id)
                }
                memoryLifecycleService.consolidate(workspaceId = null)
            }.onFailure { recordBootstrapDegradation("MEMORY_CONSOLIDATION_FAILED", it) }
            // Process-death recovery (audit 2026 fix): actually RESUME tasks
            // left RUNNING by a crashed/killed process — previously the
            // resumable list was computed and then discarded.
            runCatching { agentOrchestrator.resumeInterruptedTasks() }
                .onFailure { recordBootstrapDegradation("TASK_RESUME_SWEEP_FAILED", it) }
            // CLOSURE FINAL STAGE (§5/item 4 — B6): the transfer journal's
            // interrupted-move reconciliation finally has its PRODUCTION
            // caller — an interrupted workspace-move entry (a crash between
            // the journal's PREPARE and the Room commit) is closed as
            // RECOVERED at startup instead of staying pending forever
            // (previously this recovery surface had zero callers).
            runCatching { projectTransferCoordinator.reconcileInterruptedOperations() }
                .onFailure { recordBootstrapDegradation("TRANSFER_RECONCILIATION_FAILED", it) }
            // D-FIW-7 (continuation round 2 — RECOVERABLE moves): every app
            // start finishes or reverses any move interrupted mid-flight
            // (the durable workspace_move_states rows of DB v30). The
            // (recovered, failed) counts are surfaced as degradation
            // diagnostics only — a FAILED row stays in the table as visible
            // manual-attention evidence, never silently dropped.
            runCatching { workspaceEntryMoveService.recoverInterruptedMoves() }
                .onSuccess { counts ->
                    if (counts.second > 0) {
                        recordBootstrapDegradation(
                            "MOVE_RECOVERY_MANUAL_ATTENTION",
                            IllegalStateException("${counts.second} interrupted moves need manual attention (see workspace_move_states)")
                        )
                    }
                }
                .onFailure { recordBootstrapDegradation("MOVE_RECOVERY_SWEEP_FAILED", it) }
            runCatching { workflowPersistenceService.resumable() } // surfaces resumable workflows for the UI/log
                .onFailure { recordBootstrapDegradation("WORKFLOW_RESUMABLE_SCAN_FAILED", it) }
            // GOVERNANCE PHASE: derive the initial radar snapshot AFTER the
            // registry is eager-loaded (persisted capability states survive
            // restarts; this refreshes them against live resource facts).
            // GAP-CLOSURE P0-03: bootstrap-aware — skipped honestly when no
            // workspace became active (never a fabricated "default" scope).
            val radarWorkspaceId = workspaceRuntimeService.awaitActiveWorkspaceId(timeoutMs = 2_000L)
            if (radarWorkspaceId != null) {
                runCatching {
                    capabilityRadarService.deriveSnapshot(
                        workspaceId = radarWorkspaceId,
                        networkPolicy = com.example.domain.core.network.NetworkPolicy.HYBRID,
                        isNetworkAvailable = networkMonitor.isNetworkAvailable.value
                    )
                }.onFailure { recordBootstrapDegradation("RADAR_SNAPSHOT_FAILED", it) }
            }
            // GOVERNANCE PHASE: ensure a SYSTEM-scope budget policy exists so
            // budget governance has defined (non-fabricated) semantics. NO
            // monetary amount is seeded — an allocation with UNKNOWN amount
            // means "track cost, no spending authority configured" until the
            // operator sets one from the observatory screen.
            runCatching {
                val systemScope = com.example.domain.core.budget.BudgetScope(
                    com.example.domain.core.budget.BudgetScopeType.SYSTEM, "platform"
                )
                if (economicGovernanceService.budgetStatusFor(systemScope).allocation == null) {
                    economicGovernanceService.setAllocation(
                        scope = systemScope,
                        allocated = com.example.domain.core.budget.MoneyAmount.unknown("USD"),
                        policy = com.example.domain.core.budget.BudgetPolicy(
                            actions = listOf(com.example.domain.core.budget.BudgetPolicyAction.SOFT_LIMIT)
                        )
                    )
                }
            }
            // GAP-02 (Design Closure 2026, ADR-2): periodic housekeeping —
            // expire stale PENDING approval requests (previously
            // expireStale had ZERO production callers, so PENDING rows
            // accumulated forever). A 60s sweep is cheap (one indexed SQL
            // UPDATE) and bounded; failures are recorded to the audit trail
            // instead of being silently swallowed.
            applicationScope.launch {
                while (isActive) {
                    kotlinx.coroutines.delay(60_000L)
                    runCatching { humanApprovalGate.expireStale() }
                        .onFailure { t ->
                            runCatching {
                                telemetryService.recordAudit(
                                    AuditSeverity.WARN,
                                    actor = "bootstrap",
                                    action = "approval_expiry_sweep_failed",
                                    resourceType = "runtime",
                                    resourceId = "human_approval_gate",
                                    decision = "WARN",
                                    reason = "فشل تنظيف الموافقات المنتهية: ${t::class.simpleName}: ${t.message?.take(200)}"
                                )
                            }
                        }
                }
            }
            // GAP-17 closure (Design Closure 2026, Phase 4): circuit-breaker
            // state is now DURABLE. (1) RESTORE: re-seed breakers from the
            // persisted tool_health_snapshots rows (identity mapping — the
            // breaker resourceId IS the row's toolId; this sink is the only
            // production writer of those rows). A restored OPEN breaker keeps
            // fail-fasting until its cooldown elapses. (2) SINK: persist state
            // CHANGES (not every counter bump); persistence failures are
            // counted + logged fail-open and never block execution.
            runCatching {
                database.toolHealthDao().all().forEach { row ->
                    circuitBreakerService.restorePersisted(
                        com.example.domain.core.resilience.CircuitBreakerSnapshot(
                            resourceId = row.toolId,
                            state = com.example.domain.core.resilience.CircuitBreakerState.valueOf(row.circuitState),
                            failureCount = row.failureCount,
                            successCount = row.successCount,
                            consecutiveFailures = 0,
                            totalCalls = row.totalCalls,
                            openedAtEpochMs = row.openedAtEpochMs,
                            lastFailureCode = row.lastFailureCode,
                            lastErrorMessage = row.lastErrorMessage,
                            lastUpdatedEpochMs = row.lastUpdatedEpochMs
                        )
                    )
                }
            }.onFailure { recordBootstrapDegradation("CIRCUIT_BREAKER_RESTORE_FAILED", it) }
            // A4: the breaker-state sink runs on the SUPERVISED application
            // scope (a plain-Job `this` would chain its lifetime to the
            // bootstrap coroutine).
            circuitBreakerStateSink.startIn(applicationScope)
            } catch (t: Throwable) {
                t.rethrowIfCancellation()
                // P1-8: a bootstrap step threw. The readiness gate is STILL
                // released below — the failure is attributed honestly so the
                // audit trail carries it, and the runtime proceeds in a
                // degraded-but-attributed state instead of deadlocking every
                // execution behind a gate that never opens.
                runCatching {
                    telemetryService.recordAudit(
                        AuditSeverity.ERROR,
                        actor = "bootstrap",
                        action = "bootstrap_step_failed",
                        resourceType = "runtime",
                        resourceId = "bootstrap",
                        decision = "ERROR",
                        reason = "فشلت خطوة في تهيئة التشغيل: ${t::class.simpleName}: ${t.message?.take(200)}"
                    )
                }
            } finally {
                // P1-8: the barrier ALWAYS opens — success, failure or late
                // bootstrap. Executions waiting on awaitRuntimeReadiness()
                // resume here.
                runtimeReadiness.complete(Unit)
            }
        }
    }

    /**
     * GAP-13 (Design Closure 2026) — the single honest-degradation policy for
     * bootstrap steps: a step that fails inside its resilience runCatching is
     * AUDITED as a WARN event (actor=bootstrap) instead of being silently
     * swallowed. The event lands in the audit trail the activity feed reads,
     * so a degraded startup is VISIBLE, never invisible. Fire-and-forget:
     * an audit-write failure must never break the bootstrap path.
     */
    private fun recordBootstrapDegradation(action: String, cause: Throwable) {
        runCatching {
            applicationScope.launch {
                runCatching {
                    telemetryService.recordAudit(
                        AuditSeverity.WARN,
                        actor = "bootstrap",
                        action = action,
                        resourceType = "runtime",
                        resourceId = "bootstrap",
                        decision = "WARN",
                        reason = "${cause::class.simpleName}: ${cause.message?.take(200)}"
                    )
                }
            }
        }
    }

    companion object {
        /**
         * v23 DOCUMENTED WIRING FLAG (approved Day 8-9, Section و.6):
         * true  → authorize() routes through the hold-based accounting core
         *          when an active policy covers the request (hold created,
         *          serialized, idempotent); legacy path otherwise, verbatim.
         * false → pure legacy behavior, zero v23 database involvement.
         * Flipping this flag requires NO database change either way — the
         * v23 tables are additive and both paths coexist by design.
         *
         * Build-fix 2026-10-16 (first real compile of the Stage-1 branch,
         * verification run): moved here from GovernanceViewModelFactory's
         * companion — the flag is consumed by AppContainer's own
         * economicGovernanceService wiring, so its home is this class.
         */
        const val ENABLE_HOLD_BASED_BUDGET_GATE = true
    }
}

/**
 * Effective-autonomy ranking (defect family 4): ASSISTED (most restrictive)
 * < SUPERVISED < AUTONOMOUS (least restrictive). The effective policy is the
 * MORE RESTRICTIVE of the workspace's authoritative policy and the task's
 * persisted policy.
 */
private fun moreRestrictiveAutonomy(
    a: com.example.domain.core.task.AutonomyPolicy?,
    b: com.example.domain.core.task.AutonomyPolicy
): com.example.domain.core.task.AutonomyPolicy {
    val rank = mapOf(
        com.example.domain.core.task.AutonomyPolicy.ASSISTED to 0,
        com.example.domain.core.task.AutonomyPolicy.SUPERVISED to 1,
        com.example.domain.core.task.AutonomyPolicy.AUTONOMOUS to 2
    )
    val aRank = a?.let { rank[it] } ?: return b
    return if (aRank <= rank.getValue(b)) a!! else b
}

class MainViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
            return MainViewModel(
                workspaceRuntimeService = appContainer.workspaceRuntimeService,
                // REPAIR ORDER §3A — observable bootstrap state machine.
                // GAP-08 (Design Closure 2026, ADR-7): the dead project /
                // transfer / readiness / repair VM surface was deleted — the
                // MainViewModel no longer receives those services (the
                // services themselves remain alive for bootstrap & tests).
                bootstrapStateProvider = appContainer.workspaceRuntimeService.bootstrapState
                // (ADR-6 slices 2–7) every feature dependency left with its
                // feature ViewModel: the conversation runtime + session
                // registry (slice 2), knowledge (3), governance (4),
                // providers (5), decision/radar/workflows (6) and the agent
                // catalog / extensions ecosystem / unified activity feed
                // (7) — see the feature factories below. Two formerly-carried
                // dependencies were DEAD (declared, never read) and are
                // deleted outright: executeAgentTaskUseCase + telemetryService.
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 7 (Design Closure 2026 UI-redesign track) — factory for the
 * AGENTS feature ViewModel: the durable agent catalog + the runtime
 * registration seam extracted from MainViewModel (same pattern as the
 * slice-3/4/5/6 factories).
 */
class AgentsViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.AgentsViewModel::class.java)) {
            return com.example.presentation.viewmodel.AgentsViewModel(
                // GAP-CLOSURE P1-08/P1-10 — the canonical durable registry.
                agentRegistryService = appContainer.agentRegistryService,
                // P1-10: create → configure → run (the runtime registration).
                componentRegistry = appContainer.componentRegistry
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 7 (Design Closure 2026 UI-redesign track) — factory for the
 * EXTENSIONS feature ViewModel: the MCP + skills + plugins + integrations
 * control room extracted from MainViewModel (same pattern).
 */
class ExtensionsViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.ExtensionsViewModel::class.java)) {
            return com.example.presentation.viewmodel.ExtensionsViewModel(
                extensionManager = appContainer.extensionManager,
                runnerTrust = appContainer.sandboxRunnerTrust,
                terminal = appContainer.sandboxTerminalService
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 7 (Design Closure 2026 UI-redesign track) — factory for the
 * ACTIVITY feature ViewModel: the unified activity feed (per-execution
 * trace + workspace-scoped audit events) extracted from MainViewModel.
 * Receives the per-Activity studio signal bus — the feature COLLECTS the
 * activity stake (the live execution id) itself (the governance pattern).
 */
class ActivityViewModelFactory(
    private val appContainer: AppContainer,
    private val studioSignalBus: com.example.presentation.viewmodel.StudioSignalBus? = null
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.ActivityViewModel::class.java)) {
            return com.example.presentation.viewmodel.ActivityViewModel(
                telemetryPort = appContainer.telemetryPort,
                workspaceRuntimeService = appContainer.workspaceRuntimeService,
                studioSignals = studioSignalBus,
                // D-FIW-8 (continuation round 2): the reverse lookup that
                // powers the feed's "open execution center" affordance.
                executionInspection = appContainer.executionInspectionService
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 6 (Design Closure 2026 UI-redesign track) — factory for the
 * RADAR feature ViewModel: the intelligence radar & evolution observatory
 * extracted from MainViewModel (same pattern as the slice-3/4/5 factories).
 */
class RadarViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.RadarViewModel::class.java)) {
            return com.example.presentation.viewmodel.RadarViewModel(
                intelligenceRadarPipeline = appContainer.intelligenceRadarPipeline
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 6 (Design Closure 2026 UI-redesign track) — factory for the
 * DECISION feature ViewModel: the CBR-MDP cockpit extracted from
 * MainViewModel. Receives the per-Activity studio signal bus — the feature
 * COLLECTS the decision share of the studio's cross-feature projections
 * (decision mirrors + network-policy re-simulation).
 */
class DecisionViewModelFactory(
    private val appContainer: AppContainer,
    private val studioSignalBus: com.example.presentation.viewmodel.StudioSignalBus? = null
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.DecisionViewModel::class.java)) {
            return com.example.presentation.viewmodel.DecisionViewModel(
                cbrMdpEngine = appContainer.cbrMdpEngine,
                decisionSimulationUseCase = appContainer.decisionSimulationUseCase,
                studioSignals = studioSignalBus
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 6 (Design Closure 2026 UI-redesign track) — factory for the
 * WORKFLOWS feature ViewModel: the plan builder, durable library and
 * resume surface extracted from MainViewModel (same pattern).
 */
class WorkflowsViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.WorkflowsViewModel::class.java)) {
            return com.example.presentation.viewmodel.WorkflowsViewModel(
                executeWorkflowUseCase = appContainer.executeWorkflowUseCase,
                workflowLibraryService = appContainer.workflowLibraryService,
                workflowPersistenceService = appContainer.workflowPersistenceService,
                workspaceRuntimeService = appContainer.workspaceRuntimeService
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * GAP-11 (Design Closure 2026) — factory for the TASKS feature ViewModel.
 * ADR-6 freeze compliance: new feature surfaces get NEW ViewModels; the
 * MainViewModel is not expanded.
 */
class TasksViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.TasksViewModel::class.java)) {
            return com.example.presentation.viewmodel.TasksViewModel(
                taskBoardService = appContainer.taskBoardService,
                agentOrchestrator = appContainer.agentOrchestrator,
                workspaceRuntimeService = appContainer.workspaceRuntimeService
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 1 (Design Closure 2026 UI-redesign track) — factory for the
 * FILES feature ViewModel: the sandbox explorer state/behavior extracted
 * from MainViewModel (same pattern as TasksViewModelFactory).
 */
class FilesViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.FilesViewModel::class.java)) {
            return com.example.presentation.viewmodel.FilesViewModel(
                manageWorkspaceFilesUseCase = appContainer.manageWorkspaceFilesUseCase,
                activeWorkspace = appContainer.workspaceRuntimeService.activeWorkspace,
                bootstrapState = appContainer.workspaceRuntimeService.bootstrapState,
                // CLOSURE §9: governed file saves land as artifact versions.
                artifactService = appContainer.artifactService,
                // STAGE 7: the phone-storage import rides the SAME governed
                // transfer pipeline as chat attachments (uploads/ namespace).
                workspaceImportCoordinator = appContainer.chatAttachmentCoordinator,
                // D-FIW-7 (continuation round 2): the rename/move path rides
                // the REFERENCE-REBINDING move service (recoverable moves).
                workspaceEntryMoveService = appContainer.workspaceEntryMoveService
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 1 (Design Closure 2026 UI-redesign track) — factory for the
 * SETTINGS feature ViewModel: the workspace-management mutations extracted
 * from MainViewModel (same pattern as TasksViewModelFactory).
 */
class SettingsViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.SettingsViewModel::class.java)) {
            return com.example.presentation.viewmodel.SettingsViewModel(
                workspaceRuntimeService = appContainer.workspaceRuntimeService
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 2 (Design Closure 2026 UI-redesign track) — factory for the
 * STUDIO feature ViewModel: the conversation runtime (execution kernel,
 * Quick Chat, durable-session binding, transcript) extracted from
 * MainViewModel. Receives the per-Activity studio signal bus (it EMITS the
 * cross-feature projections MainViewModel collects).
 */
class StudioViewModelFactory(
    private val appContainer: AppContainer,
    private val studioSignalBus: com.example.presentation.viewmodel.StudioSignalBus
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.StudioViewModel::class.java)) {
            return com.example.presentation.viewmodel.StudioViewModel(
                executeAgentTaskUseCase = appContainer.executeAgentTaskUseCase,
                componentRegistry = appContainer.componentRegistry,
                workspaceRuntimeService = appContainer.workspaceRuntimeService,
                conversationSessionService = appContainer.conversationSessionService,
                networkMonitorProvider = appContainer.networkMonitor,
                appContext = appContainer.appContext,
                signalBus = studioSignalBus,
                // CHAT CAPABILITIES (Task 2 §13): the REAL consent authority +
                // the attachment grounding digest builder + the standing-grant
                // service ("السماح دائماً" — the same authority governance uses).
                humanApprovalGate = appContainer.humanApprovalGate,
                attachmentCoordinator = appContainer.chatAttachmentCoordinator,
                // ARTIFACT CANVAS (§10): the REAL scope-aware artifact read
                // path behind the conversation's preview surface.
                artifactService = appContainer.artifactService,
                localPrincipalId = appContainer.localPrincipalId,
                permissionGrantService = appContainer.permissionGrantService,
                // CLOSURE P0-1: the app-wide operation registry.
                operationRegistry = appContainer.operationRegistry
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * CHAT CAPABILITIES (Task 2 §3–§12): factory for the chat feature's
 * CAPABILITY layer ViewModel — the availability catalog, the attachment
 * drafts (SAF→sandbox→artifact chain), and the capability invocations (the
 * governed tool path, the real search/RAG pipelines). Composed exactly as
 * production wires the services; nothing duplicated from other owners.
 */
class ChatCapabilitiesViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.ChatCapabilitiesViewModel::class.java)) {
            return com.example.presentation.viewmodel.ChatCapabilitiesViewModel(
                extensionManager = appContainer.extensionManager,
                componentRegistry = appContainer.componentRegistry,
                searchIntelligenceService = appContainer.searchIntelligenceService,
                ragPipelineService = appContainer.ragPipelineService,
                attachmentCoordinator = appContainer.chatAttachmentCoordinator,
                workspaceRuntimeService = appContainer.workspaceRuntimeService,
                executionService = appContainer.executionService,
                capabilityRadarService = appContainer.capabilityRadarService,
                networkMonitorProvider = appContainer.networkMonitor
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 2 (Design Closure 2026 UI-redesign track) — factory for the
 * SESSIONS feature ViewModel: the durable-session registry browser
 * (project-scoped list + sheet flag + deletion) extracted from
 * MainViewModel.
 */
class SessionsViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.SessionsViewModel::class.java)) {
            return com.example.presentation.viewmodel.SessionsViewModel(
                conversationSessionService = appContainer.conversationSessionService,
                activeWorkspace = appContainer.workspaceRuntimeService.activeWorkspace,
                // CLOSURE P0-1: the app-wide operation registry (session
                // mutations register their lifecycle here).
                operationRegistry = appContainer.operationRegistry,
                // FIW Stage 1: the ONE export/import authority (unified with
                // the service the UI previously bypassed).
                sessionExportService = appContainer.sessionExportService
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * UI Design Closure (phase B — D-01): factory for the PROJECTS feature
 * ViewModel — the real project-management surface (active-projects list,
 * the honest current-project binding mirror, create/switch/rename/archive/
 * trash), composed on the AUTHORITATIVE services exactly as production
 * wires them.
 */
class ProjectsViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.ProjectsViewModel::class.java)) {
            return com.example.presentation.viewmodel.ProjectsViewModel(
                projectRuntimeService = appContainer.projectRuntimeService,
                workspaceRuntimeService = appContainer.workspaceRuntimeService,
                conversationSessionService = appContainer.conversationSessionService,
                // CLOSURE §4.4: the transfer workflows are user-facing now.
                projectPackageService = appContainer.projectPackageService,
                projectTransferCoordinator = appContainer.projectTransferCoordinator
            ).also { vm ->
                vm.appDatabaseForSnapshots = appContainer.database
            } as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 3 (Design Closure 2026 UI-redesign track) — factory for the
 * KNOWLEDGE feature ViewModel: the RAG knowledge base, the local semantic
 * engine (owner of the previously-shared readiness state), and the
 * long-term memory browser extracted from MainViewModel (with its whole
 * dependency set: ragPipelineService + manageMemoryUseCase).
 */
class KnowledgeViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.KnowledgeViewModel::class.java)) {
            return com.example.presentation.viewmodel.KnowledgeViewModel(
                ragPipelineService = appContainer.ragPipelineService,
                manageMemoryUseCase = appContainer.manageMemoryUseCase,
                activeWorkspace = appContainer.workspaceRuntimeService.activeWorkspace
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 4 (Design Closure 2026 UI-redesign track) — factory for the
 * GOVERNANCE feature ViewModel: the observatory (capability radar +
 * economic budget) and the human approval surface extracted from
 * MainViewModel with its whole dependency set. Receives the per-Activity
 * studio signal bus (it COLLECTS the session network-policy changes that
 * feed the radar snapshot — its own display mirror, no shared state).
 */
class GovernanceViewModelFactory(
    private val appContainer: AppContainer,
    private val studioSignalBus: com.example.presentation.viewmodel.StudioSignalBus? = null
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.GovernanceViewModel::class.java)) {
            return com.example.presentation.viewmodel.GovernanceViewModel(
                workspaceRuntimeService = appContainer.workspaceRuntimeService,
                capabilityRadarService = appContainer.capabilityRadarService,
                economicGovernanceService = appContainer.economicGovernanceService,
                humanApprovalGate = appContainer.humanApprovalGate,
                permissionGrantService = appContainer.permissionGrantService,
                manageWorkspaceBudgetUseCase = appContainer.manageWorkspaceBudgetUseCase,
                networkMonitorProvider = appContainer.networkMonitor,
                telemetryPort = appContainer.telemetryPort,
                budgetPolicyManagement = appContainer.budgetPolicyManagementService,
                localPrincipalId = appContainer.localPrincipalId,
                studioSignals = studioSignalBus
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * ADR-6 slice 5 (Design Closure 2026 UI-redesign track) — factory for the
 * PROVIDERS feature ViewModel: the provider & resource control room (the
 * control-plane flow collectors, the first-run provider bootstrap seeding,
 * the service test/discovery, the resource lifecycle ops, the connect
 * wizard and the credential dialog) extracted from MainViewModel with its
 * whole dependency set (providerControlPlaneService +
 * connectProviderUseCase).
 */
class ProvidersViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.ProvidersViewModel::class.java)) {
            return com.example.presentation.viewmodel.ProvidersViewModel(
                providerControlPlaneService = appContainer.providerControlPlaneService,
                connectProviderUseCase = appContainer.connectProviderUseCase,
                // D-FIW-10 (continuation round 2): the honest economics card
                // projection (the model picker row's real price/entitlement/
                // context-window/rate-limit lines), workspace-scoped through
                // the runtime's live active-workspace stream.
                modelEconomics = appContainer.modelEconomicsProjectionService,
                activeWorkspace = appContainer.workspaceRuntimeService.activeWorkspace
                    .map { it?.id }
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * CLOSURE §11 — the SYSTEM HEALTH feature factory: the repair/recovery
 * surface's ViewModel (RepairCenterService + the real orchestrator resume).
 */
class SystemHealthViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.SystemHealthViewModel::class.java)) {
            return com.example.presentation.viewmodel.SystemHealthViewModel(
                repairCenterService = appContainer.repairCenterService,
                agentOrchestrator = appContainer.agentOrchestrator
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * STAGE 7 — factory for the BUDGET feature ViewModel: the accounting
 * budget observatory's state owner (period balances, the selected period's
 * ledger + holds feeds, per-provider calculated cost) over the REAL
 * BudgetDashboardService (the Stage-1..6 budget intelligence system's
 * first UI consumer).
 */
class BudgetViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.BudgetViewModel::class.java)) {
            return com.example.presentation.viewmodel.BudgetViewModel(
                dashboardService = appContainer.budgetDashboardService,
                // STAGE 2 — the authoring + management surfaces (the Budget
                // screen is the authoritative modern budget management UI).
                policyManagement = appContainer.budgetPolicyManagementService,
                pricingManagement = appContainer.pricingManagementService,
                legacyEconomics = appContainer.economicGovernanceService,
                activeWorkspaceId = {
                    appContainer.workspaceRuntimeService.awaitActiveWorkspaceId()
                },
                // STAGE 2B (WS-E): the active workspace as a REAL stream —
                // authority and the workspace-scoped projections switch with
                // the workspace; in-flight reads of the previous workspace
                // are discarded; expired reservations stop counting via the
                // service's refresh-signal re-binding.
                activeWorkspace = appContainer.workspaceRuntimeService.activeWorkspace
                    .map { it?.id },
                // STAGE 2C — the FX-rule operational management surface
                // (view registered rules + immutable registration).
                fxRuleManagement = appContainer.fxRuleManagementService,
                // FIW Stage 3 — the entitlements management surface
                // (view recorded entitlements + validated registration).
                entitlementManagement = appContainer.entitlementManagementService
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * STAGE 7 — factory for the APP-LOCK SETTINGS feature ViewModel: the lock's
 * REAL control surface (live policy, enable/disable, mode, timeout, the
 * device's honest authenticator availability) over the AUTHORITATIVE
 * AppLockService — the backend that shipped complete but unreachable.
 */
class AppLockSettingsViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.AppLockSettingsViewModel::class.java)) {
            return com.example.presentation.viewmodel.AppLockSettingsViewModel(
                appLockService = appContainer.appLockService,
                authenticator = appContainer.appLockAuthenticator,
                appContext = appContainer.appContext
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

/**
 * D-FIW-8 (continuation round 2) — the per-taskId factory of the unified
 * execution center's ViewModel. ONE instance per taskId (the ViewModelStore
 * keys it by "execution_detail_<taskId>"), so every entry point — the Tasks
 * board, the live chat banner, the activity feed — reads the SAME snapshot
 * behind the SAME route. The workspace scope provider is the container's
 * workspace runtime (the honest gate: another workspace's execution is a
 * not-found, never a leak).
 */
/**
 * PHASE 5 (Contract V1.2 §10.1 / §10.6 — P5-F3): builds the project Artifact
 * Browser's INDEPENDENT ViewModel for ONE (workspaceId, projectId) route
 * entry. The scope arrives as a route argument and is turned into a typed
 * [com.example.domain.core.artifact.ProjectArtifactAccess]; the
 * ArtifactService re-verifies the project's ownership on every request, so a
 * stale or forged argument can only ever yield "not accessible".
 */
class ArtifactsViewModelFactory(
    private val appContainer: AppContainer,
    private val workspaceId: String,
    private val projectId: Long
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.ArtifactsViewModel::class.java)) {
            return com.example.presentation.viewmodel.ArtifactsViewModel(
                artifactService = appContainer.artifactService,
                projectRuntimeService = appContainer.projectRuntimeService
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

class ExecutionDetailViewModelFactory(
    private val appContainer: AppContainer,
    private val taskId: String
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(com.example.presentation.viewmodel.ExecutionDetailViewModel::class.java)) {
            return com.example.presentation.viewmodel.ExecutionDetailViewModel(
                inspection = appContainer.executionInspectionService,
                orchestrator = appContainer.agentOrchestrator,
                operationRegistry = appContainer.operationRegistry,
                appContext = appContainer.appContext,
                artifactService = appContainer.artifactService,
                activeWorkspaceId = {
                    appContainer.workspaceRuntimeService.awaitActiveWorkspaceId()
                },
                taskId = taskId
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
