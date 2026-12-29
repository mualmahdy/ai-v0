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
import com.example.application.budget.BudgetDashboardService
import com.example.infrastructure.persistence.AppDatabase
import com.example.presentation.ui.screens.budget.BudgetScreen
import com.example.presentation.viewmodel.BudgetViewModel
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
 * BudgetRoborazziMatrixTest — the TL-09 matrix pass for the BUDGET
 * observatory (budget_* wave-3 surface)
 * ============================================================================
 *
 * Both language faces over the SAME honest loaded state: one OPEN monthly
 * period with the live equation rendered from real rows (limit + posted −
 * holds = available — the seeded ledger CONSUMPTION and the ACTIVE hold),
 * seeded through the REAL Room dashboard chain exactly as
 * BudgetViewModelTest seeds it (the FK chain scope → policy → period →
 * ledger/hold).
 *
 * Baseline-record reason (rule 18.9): first captures for this surface in
 * both faces — the screen renders through the budget_* resources (wave 3),
 * so the captures pin the production per-locale rendering including the
 * central displayMicroCurrency formatting (display-locale digits, explicit
 * ISO currency, no fabricated zeros).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class BudgetRoborazziMatrixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val dispatcher = UnconfinedTestDispatcher()
    private val now = 1_700_000_000_000L
    private lateinit var db: AppDatabase
    private lateinit var viewModel: BudgetViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        if (this::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        db.close()
        Dispatchers.resetMain()
    }

    /** The same FK-chained seed BudgetViewModelTest uses (bottom-up). */
    private suspend fun seedLoadedPeriod() {
        val periodId = "p_shot"
        db.scopeDescriptorDao().insert(
            com.example.infrastructure.persistence.entities.ScopeDescriptorEntity(
                scopeId = "scope_$periodId",
                scopeKind = "WORKSPACE",
                canonicalRepresentation = "shot|$periodId",
                canonicalHash = "hash_$periodId",
                hashAlgorithm = "SHA-256",
                canonicalizationVersion = 1,
                providerDimensionState = "UNKNOWN",
                providerId = null,
                integrationDimensionState = "UNKNOWN",
                integrationId = null,
                accessContextDimensionState = "UNKNOWN",
                accessContextId = null,
                providerScopeNodeDimensionState = "UNKNOWN",
                providerScopeNodeId = null,
                offeringDimensionState = "UNKNOWN",
                offeringId = null,
                requestAttemptDimensionState = "UNKNOWN",
                requestAttemptId = null,
                budgetPolicyDimensionState = "UNKNOWN",
                budgetPolicyId = null,
                budgetPeriodDimensionState = "UNKNOWN",
                budgetPeriodId = null,
                regionDimensionState = "UNKNOWN",
                region = null,
                endpointDimensionState = "UNKNOWN",
                endpointRef = null,
                periodDimensionState = "UNKNOWN",
                periodStart = null,
                periodEnd = null,
                platformDimensionState = "UNKNOWN",
                platformObjectType = null,
                platformObjectId = null,
                createdAtEpochMs = now - 86_400_000L
            )
        )
        db.budgetPolicyDao().insert(
            com.example.infrastructure.persistence.entities.BudgetPolicyEntity(
                budgetPolicyId = "pol_$periodId",
                policyFamilyId = "fam_$periodId",
                budgetName = "ميزانية مساحة اللقطة",
                budgetScopeType = "WORKSPACE",
                scopeId = "scope_$periodId",
                currency = "USD",
                defaultLimitMicroUnits = 1_000_000_000L,
                periodType = "MONTHLY",
                rolloverPolicy = "NO_ROLLOVER",
                overagePolicy = "HARD_STOP",
                allocationPolicy = "SINGLE_PERIOD",
                policyVersion = 1,
                effectiveFromEpochMs = now - 86_400_000L,
                policyStatus = "ACTIVE",
                createdAtEpochMs = now - 86_400_000L,
                updatedAtEpochMs = now - 86_400_000L
            )
        )
        db.budgetPeriodDao().insert(
            com.example.infrastructure.persistence.entities.BudgetPeriodEntity(
                budgetPeriodId = periodId,
                budgetPolicyId = "pol_$periodId",
                periodStartEpochMs = now - 86_400_000L,
                periodEndEpochMs = now + 86_400_000L,
                limitMicroUnits = 1_000_000_000L,
                periodStatus = "OPEN",
                createdAtEpochMs = now - 86_400_000L,
                updatedAtEpochMs = now - 86_400_000L
            )
        )
        db.budgetLedgerEntryDao().insert(
            com.example.infrastructure.persistence.entities.BudgetLedgerEntryEntity(
                entryId = "entry_$periodId",
                budgetPeriodId = periodId,
                entryType = "CONSUMPTION",
                postingState = "POSTED",
                availableEffectMicroUnits = -250_000_000L,
                entryBasis = "ESTIMATE",
                currency = "USD",
                originalAmountPrecise = null,
                originalCurrency = null,
                conversionRuleId = null,
                entryTimestampEpochMs = now,
                postedAtEpochMs = now,
                costCalculationLineId = null,
                usageRecordId = null,
                reconciliationRecordId = null,
                holdId = null,
                reversalOfEntryId = null,
                allocationGroupId = null,
                allocationRole = null,
                idempotencyKey = "idem_entry_$periodId"
            )
        )
        db.budgetHoldDao().insert(
            com.example.infrastructure.persistence.entities.BudgetHoldEntity(
                holdId = "hold_$periodId",
                budgetPeriodId = periodId,
                holdAmountMicroUnits = 100_000_000L,
                currency = "USD",
                reason = "حجز التحقق من الإخراج",
                requestOperationId = null,
                status = "ACTIVE",
                createdAtEpochMs = now,
                expiresAtEpochMs = null,
                idempotencyKey = "idem_hold_$periodId"
            )
        )
    }

    private fun captureBudget(dir: String, direction: LayoutDirection) = runBlocking {
        seedLoadedPeriod()
        viewModel = BudgetViewModel(
            dashboardService = BudgetDashboardService(database = db),
            nowEpochMs = { now }
        )
        // WhileSubscribed(5s) — the production Compose collector keeps the
        // flows alive; the test holds standing collectors for the same
        // reason (the BudgetViewModelTest determinism note).
        val collectors = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        listOf(
            collectors.launch { viewModel.periodBalances.collect {} },
            collectors.launch { viewModel.ledgerEntries.collect {} },
            collectors.launch { viewModel.holds.collect {} },
            collectors.launch { viewModel.globalCalculatedCostByProvider.collect {} }
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    BudgetScreen(viewModel = viewModel, modifier = Modifier.fillMaxSize())
                }
            }
        }
        composeTestRule.waitUntil(10_000) {
            viewModel.periodBalances.value.isNotEmpty()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage(filePath = "$dir/budget_loaded.png")
        collectors.cancel()
    }

    @Test
    @Config(qualifiers = "ar-" + RobolectricDeviceQualifiers.Pixel8)
    fun budget_loaded_ar_rtl() {
        captureBudget("src/test/screenshots/budget", LayoutDirection.Rtl)
    }

    @Test
    @Config(qualifiers = "en-" + RobolectricDeviceQualifiers.Pixel8)
    fun budget_loaded_en_ltr() {
        captureBudget("src/test/screenshots/budget_en", LayoutDirection.Ltr)
    }
}
