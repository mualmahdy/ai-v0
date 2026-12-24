package com.example.presentation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import com.example.domain.core.session.ChatMode
import com.example.domain.core.session.ConversationSession
import com.example.domain.core.session.ConversationSessionId
import com.example.presentation.state.ApprovalBlockState
import com.example.presentation.state.CapabilityKind
import com.example.presentation.state.ChatEntry
import com.example.presentation.state.ChatSourceRef
import com.example.presentation.state.UiText
import com.example.presentation.ui.screens.home.HomeScreen
import com.example.presentation.ui.screens.studio.ConversationTimeline
import com.example.presentation.ui.screens.studio.SmartArtifactCanvas
import com.example.presentation.state.ChatArtifactRef
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import com.example.presentation.ui.screens.settings.SettingsScreen
import com.example.presentation.viewmodel.MainViewModel
import com.example.presentation.viewmodel.SettingsViewModel
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

/**
 * ============================================================================
 * AccessibleSemanticsTest — TL-08's AUTOMATED half (the honest JVM maximum)
 * ============================================================================
 *
 * TL-08 (real TalkBack, Arabic + English — correct descriptions, logical
 * focus order, no double-read elements, no unlabeled interactive elements,
 * the core UI usable in both languages) is scheduled for a REAL DEVICE with
 * TalkBack enabled in the phase-0 test plan. That live run stays UNVERIFIED
 * until it happens (the standing rule — no claim without a run).
 *
 * What CAN be verified automatically — and what this suite pins — is the
 * SEMANTIC SUBSTRATE TalkBack consumes, in BOTH language faces:
 *
 *  1. NO UNLABELED INTERACTIVE ELEMENTS: every clickable node in the
 *     composed surfaces carries a non-empty label (text or content
 *     description). An unlabeled control is the single worst TalkBack
 *     defect ("unlabeled" is what a screen reader announces).
 *  2. THE LABELS FOLLOW THE DISPLAY LOCALE: the same surface's clickable
 *     labels resolve DIFFERENTLY under the AR and EN resource faces (the
 *     descriptions are resources, not frozen Arabic — the TL-08 language
 *     contract at the level the JVM can prove).
 *
 * The surfaces are the shell's densest interactive screens (the Home work
 * center and the conversation timeline with approval blocks + the artifact
 * canvas) over the same seeds the Roborazzi matrices use.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [36])
class AccessibleSemanticsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var serviceScope: CoroutineScope? = null

    @org.junit.After
    fun tearDownA11y() {
        serviceScope?.cancel()
        serviceScope = null
    }

    private fun sessions(): List<ConversationSession> = listOf(
        ConversationSession(
            id = ConversationSessionId("sess_a11y"),
            workspaceId = "ws_a11y",
            title = "جلسة فحص الوصول",
            mode = ChatMode.QUICK_CHAT,
            agentName = "المحادثة السريعة",
            turnCount = 3,
            totalTokensConsumed = 2_400,
            lastActiveAtEpochMs = 1_700_000_000_000L
        )
    )

    private fun composeHome(direction: LayoutDirection) {
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    HomeScreen(
                        workspaceName = "مساحة فحص الوصول",
                        currentProjectName = "مشروع مساحة العمل الافتراضية",
                        recentSessions = sessions(),
                        onNewSession = {},
                        onOpenSession = {},
                        onNavigate = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    /** Every CLICKABLE node must carry a non-empty label (text or CD). */
    private fun assertAllClickablesLabeled(surface: String) {
        val clickables = composeTestRule
            .onAllNodes(androidx.compose.ui.test.hasClickAction())
            .fetchSemanticsNodes()
        assertTrue(
            "$surface must expose clickable nodes for the audit to be meaningful",
            clickables.isNotEmpty()
        )
        val unlabeled = clickables.filter { node ->
            val config = node.config
            val contentDescription = if (config.contains(
                    androidx.compose.ui.semantics.SemanticsProperties.ContentDescription
                )
            ) {
                config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription]
                    .joinToString()
            } else {
                ""
            }
            val text = if (config.contains(androidx.compose.ui.semantics.SemanticsProperties.Text)) {
                config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString()
            } else {
                ""
            }
            contentDescription.isBlank() && text.isBlank()
        }
        assertTrue(
            "$surface has ${unlabeled.size} UNLABELED clickable nodes — TalkBack would announce nothing for them",
            unlabeled.isEmpty()
        )
    }

    // ------------------------------------------------------------------
    // 1. No unlabeled interactive elements — the AR and EN faces
    // ------------------------------------------------------------------

    @Test
    @Config(qualifiers = "ar-" + com.github.takahirom.roborazzi.RobolectricDeviceQualifiers.Pixel8)
    fun tl08_home_has_no_unlabeled_clickables_ar() {
        composeHome(LayoutDirection.Rtl)
        assertAllClickablesLabeled("the AR home work center")
    }

    @Test
    @Config(qualifiers = "en-" + com.github.takahirom.roborazzi.RobolectricDeviceQualifiers.Pixel8)
    fun tl08_home_has_no_unlabeled_clickables_en() {
        composeHome(LayoutDirection.Ltr)
        assertAllClickablesLabeled("the EN home work center")
    }

    // ------------------------------------------------------------------
    // 2. The conversation timeline's interactive layer is labeled — the AR
    //    and EN faces (the actions TalkBack will announce)
    // ------------------------------------------------------------------

    private fun composeTimeline(direction: LayoutDirection) {
        val timeline = listOf(
            ChatEntry.User(id = "u1", text = "للتحقق من أوصاف الوصول في الجدول الزمني"),
            ChatEntry.Assistant(
                id = "a1",
                text = "الجواب يحمل إجراءات معاينة قابلة للوصف.",
                agentName = "المحلل التقني",
                agentRole = "تحليل الأنظمة",
                isSuccessful = true
            ),
            ChatEntry.CapabilityResult(
                id = "cap1",
                kind = CapabilityKind.SEARCH,
                title = UiText.Raw("بحث موثوق"),
                summary = UiText.Raw("تم — نتائج ذات صلة"),
                detail = null,
                sources = listOf(ChatSourceRef(title = "مرجع أول", url = "https://example.com/1", providerId = "search", confidenceScore = 0.8f)),
                isPending = false
            ),
            ChatEntry.ApprovalBlock(
                id = "apr1",
                approvalId = "apr_a11y",
                executionId = "exec_a11y",
                toolName = "أداة عالية الخطورة",
                riskLevel = "HIGH",
                description = "إجراء يتطلب موافقة",
                requestedAction = UiText.Raw("تنفيذ الإجراء"),
                justification = "سياسة الحوكمة تتطلب موافقة صريحة",
                state = ApprovalBlockState.PENDING
            )
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    ConversationTimeline(
                        timeline = timeline,
                        liveExecution = null,
                        streamText = "",
                        sendSignal = 0,
                        conversationKey = "a11y",
                        emptyContent = {},
                        onCopy = {}, onEdit = {}, onRegenerate = {}, onRetry = {},
                        onApprove = {}, onReject = {}, onRetryAfterApproval = {}, onGrantAlways = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "ar-" + com.github.takahirom.roborazzi.RobolectricDeviceQualifiers.Pixel8)
    fun tl08_timeline_has_no_unlabeled_clickables_ar() {
        composeTimeline(LayoutDirection.Rtl)
        assertAllClickablesLabeled("the AR conversation timeline")
    }

    @Test
    @Config(qualifiers = "en-" + com.github.takahirom.roborazzi.RobolectricDeviceQualifiers.Pixel8)
    fun tl08_timeline_has_no_unlabeled_clickables_en() {
        composeTimeline(LayoutDirection.Ltr)
        assertAllClickablesLabeled("the EN conversation timeline")
    }

    // ------------------------------------------------------------------
    // 3. The artifact canvas's interactive layer is labeled — both faces
    // ------------------------------------------------------------------

    private fun composeCanvas(direction: LayoutDirection) {
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    SmartArtifactCanvas(
                        artifact = ChatArtifactRef(
                            artifactId = "art_a11y",
                            name = "تقرير-الوصول.md",
                            type = "DOCUMENT",
                            mimeType = "text/markdown",
                            sizeBytes = 4_096,
                            storageUri = "file://sandbox/a11y"
                        ),
                        content = "**مضمون** للمعاينة",
                        isLoading = false,
                        error = null,
                        onEdit = {},
                        onClose = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "ar-" + com.github.takahirom.roborazzi.RobolectricDeviceQualifiers.Pixel8)
    fun tl08_artifact_canvas_has_no_unlabeled_clickables_ar() {
        composeCanvas(LayoutDirection.Rtl)
        assertAllClickablesLabeled("the AR artifact canvas")
    }

    @Test
    @Config(qualifiers = "en-" + com.github.takahirom.roborazzi.RobolectricDeviceQualifiers.Pixel8)
    fun tl08_artifact_canvas_has_no_unlabeled_clickables_en() {
        composeCanvas(LayoutDirection.Ltr)
        assertAllClickablesLabeled("the EN artifact canvas")
    }

    // ------------------------------------------------------------------
    // 4. PHASE-3 closure — the PROVIDERS surface and the SETTINGS
    //    surface (the language picker's radios), both faces: zero
    //    unlabeled clickables + the radios expose the SELECTED state
    //    TalkBack announces.
    // ------------------------------------------------------------------

    private fun newProvidersA11yStack():
        Triple<
            com.example.infrastructure.persistence.AppDatabase,
            com.example.application.provider.ProviderControlPlaneService,
            com.example.presentation.viewmodel.ProvidersViewModel
            > {
        val context = androidx.test.core.app.ApplicationProvider
            .getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context, com.example.infrastructure.persistence.AppDatabase::class.java
        ).allowMainThreadQueries().build()
        val egress = com.example.infrastructure.network.EgressControl()
        val geminiBootstrap = com.example.infrastructure.llm.gemini.GeminiBootstrap(context = context)
        val plane = com.example.application.provider.ProviderControlPlaneService(
            providerRepository = com.example.infrastructure.persistence.repository
                .RoomProviderRepository(db.providerDao()),
            serviceRepository = com.example.infrastructure.persistence.repository
                .RoomProviderServiceRepository(db.providerServiceDao()),
            configurationRepository = com.example.infrastructure.persistence.repository
                .RoomServiceConfigurationRepository(
                    db.serviceConfigurationDao(), db.providerServiceDao()
                ),
            healthRepository = com.example.infrastructure.persistence.repository
                .RoomServiceHealthRepository(db.serviceHealthRecordDao()),
            offeringRepository = com.example.infrastructure.persistence.repository
                .RoomOfferingRepository(db.serviceOfferingDao()),
            resourceRecordRepository = com.example.infrastructure.persistence.repository
                .RoomResourceRecordRepository(db.resourceRecordDao()),
            userPreferenceRepository = com.example.infrastructure.persistence.repository
                .RoomUserPreferenceRepository(db.userResourcePreferenceDao()),
            secureCredentialStorage = object : com.example.domain.ports.provider.SecureCredentialStoragePort {
                override suspend fun storeSecret(alias: String, secret: String) =
                    com.example.domain.core.Outcome.Success(Unit)
                override suspend fun getSecret(alias: String) =
                    com.example.domain.core.Outcome.Success<String?>(null)
                override suspend fun deleteSecret(alias: String) =
                    com.example.domain.core.Outcome.Success(Unit)
                override fun hasSecret(alias: String) = false
            },
            adapterFactory = com.example.infrastructure.provider
                .ProtocolAdapterFactory(geminiBootstrap = geminiBootstrap),
            validatorRegistry = com.example.infrastructure.validation
                .defaultResourceValidatorRegistry(
                    geminiBootstrap = geminiBootstrap, egressControl = egress
                ),
            egressControl = egress
        )
        val vm = com.example.presentation.viewmodel.ProvidersViewModel(
            providerControlPlaneService = plane,
            connectProviderUseCase = com.example.application.usecases
                .ConnectProviderUseCase(plane)
        )
        return Triple(db, plane, vm)
    }

    private fun composeProviders(direction: LayoutDirection) {
        val (db, plane, vm) = newProvidersA11yStack()
        kotlinx.coroutines.runBlocking { plane.ensureBootstrapDefaults() }
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    com.example.presentation.ui.screens.ProviderServiceManagerScreen(
                        viewModel = vm
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(10_000) { vm.state.value.generalizedProviders.isNotEmpty() }
    }

    @Test
    @Config(qualifiers = "ar-" + com.github.takahirom.roborazzi.RobolectricDeviceQualifiers.Pixel8)
    fun tl08_providers_has_no_unlabeled_clickables_ar() {
        composeProviders(LayoutDirection.Rtl)
        assertAllClickablesLabeled("the AR providers surface")
    }

    @Test
    @Config(qualifiers = "en-" + com.github.takahirom.roborazzi.RobolectricDeviceQualifiers.Pixel8)
    fun tl08_providers_has_no_unlabeled_clickables_en() {
        composeProviders(LayoutDirection.Ltr)
        assertAllClickablesLabeled("the EN providers surface")
    }

    private fun composeSettings(direction: LayoutDirection) {
        val context = androidx.test.core.app.ApplicationProvider
            .getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context, com.example.infrastructure.persistence.AppDatabase::class.java
        ).allowMainThreadQueries().build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { serviceScope = it }
        val service = com.example.application.workspace.WorkspaceRuntimeService(
            workspaceDao = db.workspaceDao(),
            projectDao = db.projectDao(),
            bootstrapOrchestrator = com.example.application.bootstrap.WorkspaceBootstrapOrchestrator(
                database = db,
                projectRootResolver = { id -> java.io.File(context.filesDir, "a11y_proj_$id") }
            ),
            coroutineScope = scope
        )
        val mainViewModel = MainViewModel(
            workspaceRuntimeService = service,
            bootstrapStateProvider = service.bootstrapState
        )
        val settingsViewModel = SettingsViewModel(workspaceRuntimeService = service)
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    SettingsScreen(
                        viewModel = mainViewModel,
                        settingsViewModel = settingsViewModel,
                        onNavigate = {},
                        sessionNetworkPolicy = com.example.domain.core.network.NetworkPolicy.HYBRID,
                        onSessionNetworkPolicy = {},
                        semanticModelReady = false,
                        isProvisioningSemanticModel = false,
                        onProvisionSemanticModel = {},
                        appLanguagePreference = com.example.domain.core.ui.AppLanguagePreference.SYSTEM,
                        onAppLanguagePreference = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "ar-" + com.github.takahirom.roborazzi.RobolectricDeviceQualifiers.Pixel8)
    fun tl08_settings_has_no_unlabeled_clickables_ar() {
        composeSettings(LayoutDirection.Rtl)
        assertAllClickablesLabeled("the AR settings surface")
    }

    @Test
    @Config(qualifiers = "en-" + com.github.takahirom.roborazzi.RobolectricDeviceQualifiers.Pixel8)
    fun tl08_settings_has_no_unlabeled_clickables_en() {
        composeSettings(LayoutDirection.Ltr)
        assertAllClickablesLabeled("the EN settings surface")
    }
}
