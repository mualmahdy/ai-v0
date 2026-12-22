package com.example.presentation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import com.example.domain.core.session.ChatMode
import com.example.domain.core.session.ConversationSession
import com.example.domain.core.session.ConversationSessionId
import com.example.presentation.ui.screens.home.HomeScreen
import com.example.presentation.ui.screens.settings.SettingsScreen
import com.example.presentation.viewmodel.MainViewModel
import com.example.presentation.viewmodel.SettingsViewModel
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ============================================================================
 * FontScaleRoborazziTest — TL-07's AUTOMATED half (the honest JVM maximum)
 * ============================================================================
 *
 * TL-07 (font scale 1.3x / 1.5x — no clipped titles, no vanished primary
 * buttons, no overlapping texts) is scheduled for a REAL DEVICE in the
 * phase-0 test plan. This suite delivers what CAN be verified automatically
 * under Robolectric: the LAYOUT-LEVEL rendering at each scale —
 * [RuntimeEnvironment.setFontScale] drives the configuration's fontScale
 * the same way the framework does, sp-based Compose typography scales with
 * it, and the capture renders the real layout at 1.0x / 1.3x / 1.5x for
 * the densest shared surfaces (the Home work center + the expanded
 * Settings list with the language picker).
 *
 * Honest scope note (the standing rule — no claim without a run): this is
 * layout-level evidence under a simulated environment, NOT the full
 * device verification (the real font rasterization, the system chrome,
 * TalkBack interplay). The device path stays UNVERIFIED in the test plan
 * until a real-device run exists.
 *
 * Baseline-record reason (rule 18.9): first captures at each scale — the
 * per-scale references pin the rendering; a future regression that clips
 * a title or hides a button at scale changes the capture and fails the
 * compare.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ar-" + com.github.takahirom.roborazzi.RobolectricDeviceQualifiers.Pixel8, sdk = [36])
class FontScaleRoborazziTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var serviceScope: CoroutineScope? = null

    @After
    fun tearDown() {
        serviceScope?.cancel()
        RuntimeEnvironment.setFontScale(1.0f)
    }

    private fun sessions(): List<ConversationSession> = listOf(
        ConversationSession(
            id = ConversationSessionId("sess_fs"),
            workspaceId = "ws_fs",
            title = "جلسة قياس تكبير الخط",
            mode = ChatMode.QUICK_CHAT,
            agentName = "المحادثة السريعة",
            turnCount = 9,
            totalTokensConsumed = 12_800,
            lastActiveAtEpochMs = 1_700_000_000_000L
        )
    )

    private fun captureHomeAtScale(scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    HomeScreen(
                        workspaceName = "مساحة قياس الخط",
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
        composeTestRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/font_scale/home_${scale}.png"
        )
    }

    private fun captureSettingsAtScale(scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context, com.example.infrastructure.persistence.AppDatabase::class.java
        ).allowMainThreadQueries().build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also { serviceScope = it }
        val service = com.example.application.workspace.WorkspaceRuntimeService(
            workspaceDao = db.workspaceDao(),
            projectDao = db.projectDao(),
            bootstrapOrchestrator = com.example.application.bootstrap.WorkspaceBootstrapOrchestrator(
                database = db,
                projectRootResolver = { id -> java.io.File(context.filesDir, "fs_proj_$id") }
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
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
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
        composeTestRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/font_scale/settings_${scale}.png"
        )
        db.close()
    }


    // ------------------------------------------------------------------
    // TL-07 closure extension — the PROVIDERS surface (the phase-3
    // closure's newly-extracted surface) and the CONVERSATION surface,
    // each at the three scales, with the primary affordance pinned
    // DISPLAYED (the "no vanished buttons" automated half).
    // ------------------------------------------------------------------

    private fun newProvidersStack(): Triple<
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
                private val secrets = mutableMapOf<String, String>()
                override suspend fun storeSecret(alias: String, secret: String) =
                    com.example.domain.core.Outcome.Success(Unit)
                override suspend fun getSecret(alias: String) =
                    com.example.domain.core.Outcome.Success(secrets[alias])
                override suspend fun deleteSecret(alias: String) =
                    com.example.domain.core.Outcome.Success(Unit)
                override fun hasSecret(alias: String) = alias in secrets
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

    private fun captureProvidersAtScale(scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        val (db, plane, vm) = newProvidersStack()
        kotlinx.coroutines.runBlocking { plane.ensureBootstrapDefaults() }
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    com.example.presentation.ui.screens.ProviderServiceManagerScreen(
                        viewModel = vm
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(10_000) {
            vm.state.value.generalizedProviders.isNotEmpty()
        }
        // The primary affordance stays DISPLAYED at this scale (no vanished
        // buttons — the automated half of the TL-07 check).
        composeTestRule.onNodeWithTag("btn_connect_provider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("providers_screen").assertIsDisplayed()
        composeTestRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/font_scale/providers_${scale}.png"
        )
        db.close()
    }

    private fun captureTimelineAtScale(scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        val timeline = listOf(
            com.example.presentation.state.ChatEntry.User(
                id = "u1", text = "قياس تكبير الخط على سطح المحادثة"
            ),
            com.example.presentation.state.ChatEntry.Assistant(
                id = "a1",
                text = "رد يحمل عنواناً واضحاً وعمليات معاينة.",
                agentName = "المحلل التقني",
                agentRole = "تحليل الأنظمة",
                isSuccessful = true
            )
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    com.example.presentation.ui.screens.studio.ConversationTimeline(
                        timeline = timeline,
                        liveExecution = null,
                        streamText = "",
                        sendSignal = 0,
                        conversationKey = "font_scale",
                        emptyContent = {},
                        onCopy = {}, onEdit = {}, onRegenerate = {}, onRetry = {},
                        onApprove = {}, onReject = {}, onRetryAfterApproval = {}, onGrantAlways = {},
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/font_scale/chat_${scale}.png"
        )
    }

    // ------------------------------------------------------------------
    // TL-07 — the three scales, the honest automated half
    // ------------------------------------------------------------------

    @Test
    fun tl07_home_at_font_scale_1_0() {
        captureHomeAtScale(1.0f)
    }

    @Test
    fun tl07_home_at_font_scale_1_3() {
        captureHomeAtScale(1.3f)
    }

    @Test
    fun tl07_home_at_font_scale_1_5() {
        captureHomeAtScale(1.5f)
    }

    @Test
    fun tl07_settings_at_font_scale_1_5() {
        captureSettingsAtScale(1.5f)
    }

    // TL-07 closure extension: the settings + conversation + providers
    // surfaces across the scales (the task-4 closure matrix).

    @Test
    fun tl07_settings_at_font_scale_1_3() {
        captureSettingsAtScale(1.3f)
    }

    @Test
    fun tl07_settings_at_font_scale_1_0() {
        captureSettingsAtScale(1.0f)
    }

    @Test
    fun tl07_chat_at_font_scale_1_0() {
        captureTimelineAtScale(1.0f)
    }

    @Test
    fun tl07_chat_at_font_scale_1_3() {
        captureTimelineAtScale(1.3f)
    }

    @Test
    fun tl07_chat_at_font_scale_1_5() {
        captureTimelineAtScale(1.5f)
    }

    @Test
    fun tl07_providers_at_font_scale_1_0() {
        captureProvidersAtScale(1.0f)
    }

    @Test
    fun tl07_providers_at_font_scale_1_3() {
        captureProvidersAtScale(1.3f)
    }

    @Test
    fun tl07_providers_at_font_scale_1_5() {
        captureProvidersAtScale(1.5f)
    }
}
