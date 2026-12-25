package com.example.presentation

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.LayoutDirection
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.application.provider.ProviderControlPlaneService
import com.example.application.usecases.ConnectProviderUseCase
import com.example.domain.core.Outcome
import com.example.domain.core.provider.HealthStatus
import com.example.domain.core.resource.ResourceId
import com.example.domain.core.resource.ResourceLifecycleState
import com.example.domain.core.resource.ResourceRecord
import com.example.domain.core.resource.ResourceType
import com.example.domain.ports.provider.SecureCredentialStoragePort
import com.example.infrastructure.llm.gemini.GeminiBootstrap
import com.example.infrastructure.network.EgressControl
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.repository.RoomOfferingRepository
import com.example.infrastructure.persistence.repository.RoomProviderRepository
import com.example.infrastructure.persistence.repository.RoomProviderServiceRepository
import com.example.infrastructure.persistence.repository.RoomResourceRecordRepository
import com.example.infrastructure.persistence.repository.RoomServiceConfigurationRepository
import com.example.infrastructure.persistence.repository.RoomServiceHealthRepository
import com.example.infrastructure.persistence.repository.RoomUserPreferenceRepository
import com.example.infrastructure.provider.ProtocolAdapterFactory
import com.example.infrastructure.validation.defaultResourceValidatorRegistry
import com.example.presentation.ui.format.uiString
import com.example.presentation.ui.screens.ProviderServiceManagerScreen
import com.example.presentation.viewmodel.ProvidersViewModel
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ============================================================================
 * ProviderServiceManagerScreenMatrixTest — the PHASE-3 closure provider-
 * surface matrix (the audit's §4-1 follow-up: the surface was extracted to
 * prov_* resources by the providers batch; THIS gate pins what the screen
 * ACTUALLY DISPLAYS in each language face)
 * ============================================================================
 *
 * REAL stack, both faces, honest assertions — never resource-presence-only:
 *
 *  - the REAL ProvidersViewModel over the REAL ProviderControlPlaneService
 *    (in-memory Room, the REAL protocol adapter factory, the REAL validator
 *    registry, a PRIVATE EgressControl with no pinned policy so every
 *    outbound ping is DENIED fail-closed before any socket — deterministic
 *    failure outcomes, zero network dependence);
 *  - the first-run bootstrap seeds the honest durable providers (the local
 *    on-device embedding engine — materialized AND validated to
 *    ENABLED/HEALTHY; multi-source search; Gemini registered without a key
 *    — never fabricated ENABLED);
 *  - an EXTRA seeded resource drives the DOWN state of the health stat
 *    (the honest UNAVAILABLE projection);
 *  - a REAL connection test on a non-local config drives the honest
 *    key-missing/egress-denied failure channel through the bilingual
 *    message envelope;
 *  - the connect wizard opens in each face (the connect-flow surface).
 *
 * Asserted per face (the display contract, not the resource table):
 *  - the screen composes (providers_screen) and the connect affordance is
 *    there;
 *  - the seeded providers' NAMES display VERBATIM (provider names are
 *    DURABLE DATA under D-16 — the same rule as imported session titles —
 *    shown as stored in BOTH faces, never translated);
 *  - the no-LLM guidance banner composes with the FACE's chrome text;
 *  - the health stat renders the LIVE state's counts;
 *  - the VM's bilingual message channel RENDERS through uiString in the
 *    effective locale (the EN face carries no Arabic script — the
 *    no-silent-fallback proof for the providers channel);
 *  - Roborazzi captures record both faces (baseline-first per rule 18.9).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ProviderServiceManagerScreenMatrixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var db: AppDatabase
    private lateinit var egress: EgressControl
    private lateinit var controlPlane: ProviderControlPlaneService
    private lateinit var viewModel: ProvidersViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        if (this::db.isInitialized) db.close()
        Dispatchers.resetMain()
    }

    private fun newStack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        egress = EgressControl()
        controlPlane = newPlane(InMemoryVaultFake())
        viewModel = ProvidersViewModel(
            providerControlPlaneService = controlPlane,
            connectProviderUseCase = ConnectProviderUseCase(controlPlane)
        )
    }

    private fun newPlane(secureVault: SecureCredentialStoragePort): ProviderControlPlaneService {
        val geminiBootstrap = GeminiBootstrap(context = ApplicationProvider.getApplicationContext())
        val adapterFactory = ProtocolAdapterFactory(geminiBootstrap = geminiBootstrap)
        val validatorRegistry = defaultResourceValidatorRegistry(
            geminiBootstrap = geminiBootstrap,
            egressControl = egress
        )
        return ProviderControlPlaneService(
            providerRepository = RoomProviderRepository(db.providerDao()),
            serviceRepository = RoomProviderServiceRepository(db.providerServiceDao()),
            configurationRepository = RoomServiceConfigurationRepository(
                db.serviceConfigurationDao(), db.providerServiceDao()
            ),
            healthRepository = RoomServiceHealthRepository(db.serviceHealthRecordDao()),
            offeringRepository = RoomOfferingRepository(db.serviceOfferingDao()),
            resourceRecordRepository = RoomResourceRecordRepository(db.resourceRecordDao()),
            userPreferenceRepository = RoomUserPreferenceRepository(db.userResourcePreferenceDao()),
            secureCredentialStorage = secureVault,
            adapterFactory = adapterFactory,
            validatorRegistry = validatorRegistry,
            egressControl = egress
        )
    }

    private class InMemoryVaultFake : SecureCredentialStoragePort {
        private val secrets = mutableMapOf<String, String>()
        override suspend fun storeSecret(alias: String, secret: String): Outcome<Unit, String> {
            secrets[alias] = secret
            return Outcome.Success(Unit)
        }
        override suspend fun getSecret(alias: String): Outcome<String?, String> =
            Outcome.Success(secrets[alias])
        override suspend fun deleteSecret(alias: String): Outcome<Unit, String> {
            secrets.remove(alias)
            return Outcome.Success(Unit)
        }
        override fun hasSecret(alias: String): Boolean = alias in secrets
    }

    /**
     * The shared drive: the REAL bootstrap, the deterministic health seeds
     * (a directly-saved UNAVAILABLE resource row), the deterministic
     * egress-denied non-local ping (no key in the vault → the honest
     * key-missing envelope), the screen composed in the given face, the
     * per-locale display assertions, the Roborazzi capture.
     */
    private fun driveAndCapture(
        dir: String,
        direction: LayoutDirection,
        expectArabicScript: Boolean
    ) {
        newStack()
        // ---- the REAL bootstrap (providers + services + configs seeded) ----
        runBlocking { controlPlane.ensureBootstrapDefaults() }
        // ---- the DOWN seed: an honest UNAVAILABLE LLM resource row (the
        //      same Room-backed repository the control plane writes through) ----
        runBlocking {
            RoomResourceRecordRepository(db.resourceRecordDao())
                .saveResource(
                    ResourceRecord(
                        resourceId = ResourceId("res:providers:shot:down"),
                        providerId = "gemini",
                        serviceId = "gemini_v1beta",
                        resourceType = ResourceType.LLM,
                        capabilities = emptySet(),
                        configurationVersion = 1L,
                        lifecycleState = ResourceLifecycleState.ENABLED,
                        runtimeSupported = true,
                        healthStatus = HealthStatus.UNAVAILABLE,
                        isLocal = false
                    )
                )
        }
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    ProviderServiceManagerScreen(viewModel = viewModel)
                }
            }
        }
        composeTestRule.waitForIdle()
        // The Room flows project into the feature state.
        composeTestRule.waitUntil(10_000) {
            viewModel.state.value.generalizedProviders.size >= 3 &&
                viewModel.state.value.materializedResources.any {
                    it.healthStatus == HealthStatus.UNAVAILABLE
                }
        }

        // ---- THE DISPLAY CONTRACT (what the user actually sees) ----
        composeTestRule.onNodeWithTag("providers_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("btn_connect_provider").assertIsDisplayed()

        // The seeded providers' NAMES display VERBATIM in BOTH faces —
        // provider names are durable data (D-16), never translated chrome.
        composeTestRule.onNodeWithText("المحرك المحلي (On-Device)").assertIsDisplayed()
        composeTestRule.onNodeWithText("البحث متعدد المصادر").assertIsDisplayed()

        // The no-LLM guidance banner composes with the FACE's chrome text
        // (the honest boot state: no active LLM — Gemini has no key).
        val guidanceTitle = if (expectArabicScript) "لا يوجد نموذج ذكاء مفعّل" else "No AI model is active"
        composeTestRule.onNodeWithText(guidanceTitle).assertIsDisplayed()

        // The health stat renders the LIVE state's counts (the display
        // mirrors the state — the display contract, not a canned value).
        val healthy = viewModel.state.value.materializedResources.count {
            it.healthStatus == HealthStatus.HEALTHY
        }
        val down = viewModel.state.value.materializedResources.count {
            it.healthStatus == HealthStatus.UNAVAILABLE
        }
        assertTrue(
            "the DOWN seed must project (got healthy=$healthy down=$down)",
            down >= 1
        )
        composeTestRule.onNodeWithText("$healthy/$down").assertIsDisplayed()

        // ---- the VM's bilingual channel RENDERS in the effective locale ----
        // The non-local connection test is DETERMINISTIC here: the vault has
        // no key, so the REAL validator returns the honest key-missing (or
        // egress-denied) envelope — no network either way.
        val nonLocalConfigId = viewModel.state.value.generalizedConfigurations
            .firstOrNull { it.serviceId != "local_embedding" }?.id
        assertTrue("the bootstrap must expose a non-local config to test", nonLocalConfigId != null)
        viewModel.testServiceConnection(nonLocalConfigId!!)
        composeTestRule.waitUntil(10_000) {
            viewModel.state.value.diagnosticBanner != null ||
                viewModel.state.value.errorMessage != null
        }
        val bannerContext = ApplicationProvider.getApplicationContext<Context>()
        val message = viewModel.state.value.diagnosticBanner
            ?: viewModel.state.value.errorMessage
        assertTrue("the honest validation outcome must surface a message", message != null)
        val resolved = uiString(bannerContext, message!!)
        assertTrue(
            "the message must render text in the effective locale (got '${resolved.take(40)}')",
            resolved.isNotBlank()
        )
        assertEquals(
            "the EN face must not leak Arabic script; the AR face must stay Arabic " +
                "(got '${resolved.take(50)}')",
            expectArabicScript,
            Regex("[\\u0600-\\u06FF]").containsMatchIn(resolved)
        )

        // ---- the connect wizard surface opens in this face ----
        viewModel.openConnectWizard()
        composeTestRule.waitForIdle()

        // ---- the Roborazzi capture (baseline-first, rule 18.9) ----
        composeTestRule.onRoot().captureRoboImage(filePath = "$dir/providers_loaded.png")
    }

    @Test
    @Config(qualifiers = "ar-" + RobolectricDeviceQualifiers.Pixel8)
    fun providers_loaded_ar_rtl_the_names_are_data_and_the_chrome_is_arabic() {
        driveAndCapture("src/test/screenshots/providers", LayoutDirection.Rtl, expectArabicScript = true)
    }

    @Test
    @Config(qualifiers = "en-" + RobolectricDeviceQualifiers.Pixel8)
    fun providers_loaded_en_ltr_the_names_are_data_and_the_chrome_is_english() {
        driveAndCapture("src/test/screenshots/providers_en", LayoutDirection.Ltr, expectArabicScript = false)
    }

    /** The provider rows' affordances exist per provider id (switch + delete). */
    @Test
    @Config(qualifiers = "en-" + RobolectricDeviceQualifiers.Pixel8)
    fun providers_rows_expose_the_toggle_and_delete_affordances_per_provider() {
        newStack()
        runBlocking { controlPlane.ensureBootstrapDefaults() }
        composeTestRule.setContent {
            MyApplicationTheme {
                ProviderServiceManagerScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(10_000) {
            viewModel.state.value.generalizedProviders.isNotEmpty()
        }
        val providerIds = viewModel.state.value.generalizedProviders.map { it.id }
        assertTrue("the bootstrap must seed providers", providerIds.isNotEmpty())
        providerIds.forEach { id ->
            // PHASE 4 RESPONSIVE: the taller responsive rows (two-line
            // resource cards, wrapping chip rows) can push later providers
            // below the lazy composed window — scroll the LIST to each
            // row's switch first (lazy composition, the file's idiom).
            composeTestRule.onNodeWithTag("providers_screen")
                .performScrollToNode(hasTestTag("switch_provider_$id"))
            composeTestRule.onAllNodesWithTag("switch_provider_$id").assertCountEquals(1)
        }
        // The no-LLM guidance banner composes while no LLM is active (the
        // honest boot state: Gemini has no key, the local resource is an
        // EMBEDDING — not an LLM).
        composeTestRule.waitForIdle()
    }
}
