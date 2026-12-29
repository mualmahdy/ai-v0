package com.example.convergence

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.application.budget.EconomicGovernanceService
import com.example.application.budget.EntitlementManagementService
import com.example.application.budget.EntitlementService
import com.example.application.budget.ModelEconomicsProjectionService
import com.example.domain.core.budget.BillingClass
import com.example.domain.core.budget.MoneyAmount
import com.example.domain.core.budget.PricingEntry
import com.example.domain.core.budget.PricingScope
import com.example.domain.core.resource.ResourceId
import com.example.domain.core.resource.ResourceLifecycleState
import com.example.domain.core.resource.ResourceRecord
import com.example.domain.core.resource.ResourceType
import com.example.infrastructure.persistence.AppDatabase
import com.example.infrastructure.persistence.budget.RoomEconomicStore
import com.example.infrastructure.persistence.entities.CostLedgerEntryEntity
import com.example.infrastructure.persistence.entities.ServiceOfferingEntity
import kotlinx.coroutines.flow.first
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
 * ModelEconomicsProjectionServiceTest — D-FIW-10 + D-FIW-4 (FIW Stage 3
 * continuation acceptance)
 * ============================================================================
 *
 * D-FIW-10 — the model picker's honest economic card over REAL stores
 *   (PHASE 6 P6-R08: the card is TYPED — values, codes and enums; the
 *   localized lines are composed at the display layer, so these tests pin
 *   the TYPED fields instead of composed Arabic prose):
 *  - a registered pricing entry resolves and its REAL numbers render;
 *    an unregistered provider stays the explicit unknown (never zero);
 *  - entitlements match by the RECORDED provider id and honor the
 *    workspace-scoped applicability (another workspace never sees them);
 *  - the context window comes from the DISCOVERED offering row only;
 *  - rate limits appear only when actually configured.
 *
 * D-FIW-4 — the actual-cost dimension aggregates over cost_ledger_entries:
 *  - known costs SUM, UNKNOWN-cost rows COUNT (never summed);
 *  - the grouping is WORKSPACE-scoped (another workspace's rows invisible);
 *  - rows without the dimension stay out of that dimension's grouping.
 */
@RunWith(RobolectricTestRunner::class)
class ModelEconomicsProjectionServiceTest {

    private lateinit var db: AppDatabase
    private lateinit var store: RoomEconomicStore
    private lateinit var economics: EconomicGovernanceService
    private lateinit var entitlements: EntitlementService
    private lateinit var management: EntitlementManagementService
    private lateinit var projection: ModelEconomicsProjectionService

    private val workspaceId = "ws-econ"
    private val otherWorkspaceId = "ws-econ-other"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(object : androidx.room.RoomDatabase.Callback() {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    // The fresh-install parity: the DB-level protections + the
                    // reference data the entitlement FKs depend on (the
                    // FiwStage1AcceptanceTest pattern).
                    com.example.infrastructure.persistence.BudgetCoreMigrationSql.TRIGGERS.forEach(db::execSQL)
                    com.example.infrastructure.persistence.Stage2MigrationSql.TRIGGERS.forEach(db::execSQL)
                    com.example.infrastructure.persistence.Stage3MigrationSql.TRIGGERS.forEach(db::execSQL)
                    com.example.infrastructure.persistence.Stage2MigrationSql.STATEMENTS
                        .filter { it.startsWith("INSERT") }.forEach(db::execSQL)
                }
            })
            .build()
        // The applicability scopes the entitlement FK resolves (WORKSPACE
        // ws-econ — the workspace-authorization probe below depends on it).
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO scope_descriptor (scope_id, scope_kind, canonical_representation, canonical_hash, " +
                "hash_algorithm, canonicalization_version, provider_dimension_state, integration_dimension_state, " +
                "access_context_dimension_state, provider_scope_node_dimension_state, offering_dimension_state, " +
                "request_attempt_dimension_state, budget_policy_dimension_state, budget_period_dimension_state, " +
                "region_dimension_state, endpoint_dimension_state, period_dimension_state, platform_dimension_state, " +
                "platform_object_type, platform_object_id, created_at_epoch_ms) VALUES " +
                "('sd-econ-ws','WORKSPACE','v1|WORKSPACE|$workspaceId','h1','SHA-256',1,'NOT_APPLICABLE','NOT_APPLICABLE'," +
                "'NOT_APPLICABLE','NOT_APPLICABLE','NOT_APPLICABLE','NOT_APPLICABLE','UNKNOWN','UNKNOWN'," +
                "'NOT_APPLICABLE','NOT_APPLICABLE','NOT_APPLICABLE','KNOWN','WORKSPACE','$workspaceId',0)"
        )
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO scope_descriptor (scope_id, scope_kind, canonical_representation, canonical_hash, " +
                "hash_algorithm, canonicalization_version, provider_dimension_state, integration_dimension_state, " +
                "access_context_dimension_state, provider_scope_node_dimension_state, offering_dimension_state, " +
                "request_attempt_dimension_state, budget_policy_dimension_state, budget_period_dimension_state, " +
                "region_dimension_state, endpoint_dimension_state, period_dimension_state, platform_dimension_state, " +
                "platform_object_type, platform_object_id, created_at_epoch_ms) VALUES " +
                "('sd-econ-ws-other','WORKSPACE','v1|WORKSPACE|$otherWorkspaceId','h2','SHA-256',1,'NOT_APPLICABLE','NOT_APPLICABLE'," +
                "'NOT_APPLICABLE','NOT_APPLICABLE','NOT_APPLICABLE','NOT_APPLICABLE','UNKNOWN','UNKNOWN'," +
                "'NOT_APPLICABLE','NOT_APPLICABLE','NOT_APPLICABLE','KNOWN','WORKSPACE','$otherWorkspaceId',0)"
        )
        store = RoomEconomicStore(
            db.pricingEntryDao(),
            db.costLedgerEntryDao(),
            db.budgetAllocationDao()
        )
        economics = EconomicGovernanceService(store, store, store)
        entitlements = EntitlementService(db)
        management = EntitlementManagementService(db, entitlements)
        projection = ModelEconomicsProjectionService(db, economics, management)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun resource(
        id: String,
        provider: String,
        offering: String? = null
    ): ResourceRecord = ResourceRecord(
        resourceId = ResourceId(id),
        providerId = provider,
        serviceId = "svc-$provider",
        resourceType = ResourceType.LLM,
        capabilities = setOf(com.example.domain.core.capability.CapabilityType.LLM_GENERATION),
        lifecycleState = ResourceLifecycleState.ENABLED,
        metadata = offering?.let { mapOf("offeringId" to it) } ?: emptyMap()
    )

    // ------------------------------------------------------------------
    // D-FIW-10 — the economic card
    // ------------------------------------------------------------------

    @Test
    fun `a registered pricing entry resolves and carries its real typed numbers`() = runBlocking {
        val now = System.currentTimeMillis()
        store.upsertPricing(
            PricingEntry(
                id = "price-openai-provider",
                scope = PricingScope.PROVIDER,
                providerId = "openai",
                serviceId = null,
                modelId = null,
                inputPricePerMillion = MoneyAmount(1_500_000, "USD"),
                outputPricePerMillion = MoneyAmount(3_000_000, "USD"),
                // P6-R09: the cached-input price travels typed like the rest.
                cachedInputPricePerMillion = MoneyAmount(250_000, "USD"),
                billingClass = BillingClass.PAID,
                pricingVersion = "test-1",
                effectiveFromEpochMs = now - 1_000,
                provenance = "USER_CONFIG"
            )
        )
        val cards = projection.project(workspaceId, listOf(resource("res-openai", "openai")))
        val card = cards["res-openai"]
        assertNotNull(card)
        assertTrue(card!!.pricingResolved)
        assertEquals(1_500_000L, card.price.inputPriceMicroPerMillion)
        assertEquals(3_000_000L, card.price.outputPriceMicroPerMillion)
        assertEquals(250_000L, card.price.cachedInputPriceMicroPerMillion)
        assertEquals("USD", card.price.currency)
        assertEquals("PAID", card.price.billingClass)
        assertEquals(PricingScope.PROVIDER, card.price.matchedScope)
        assertEquals("USER_CONFIG", card.price.provenance)
    }

    @Test
    fun `an unregistered provider stays the explicit unknown never zero`() = runBlocking {
        val cards = projection.project(workspaceId, listOf(resource("res-anthropic", "anthropic")))
        val card = cards["res-anthropic"]
        assertNotNull(card)
        assertFalse(card!!.pricingResolved)
        // The TYPED unknown: the authority says unknown and NO price value
        // exists (never zero, never a fabricated number).
        assertTrue(card.price.resolution?.isUnknown == true)
        assertNull(card.price.inputPriceMicroPerMillion)
        assertNull(card.price.currency)
    }

    @Test
    fun `entitlements match by the recorded provider and honor workspace applicability`() = runBlocking {
        val registered = management.registerEntitlement(
            EntitlementManagementService.RegistrationSpec(
                providerId = "openai",
                applicabilityScopeId = "sd-econ-ws",
                entitlementType = "FREE_QUOTA",
                valueKind = EntitlementService.VALUE_QUANTITY_LIMIT,
                quantityLimitPrecise = "5000",
                unitId = "UNIT_TOKEN"
            )
        )
        assertTrue(registered is EntitlementManagementService.RegistrationOutcome.Registered)

        // The OWNING workspace sees the matched entitlement (TYPED fact:
        // the protocol CODE + the engine's derived remaining label).
        val own = projection.project(workspaceId, listOf(resource("res-openai", "openai")))
        assertEquals(1, own["res-openai"]?.entitlements?.size)
        assertEquals("FREE_QUOTA", own["res-openai"]?.entitlements?.first()?.entitlementType)
        assertTrue(
            own["res-openai"]?.entitlements?.first()?.remainingLabel?.isNotBlank() == true
        )

        // A DIFFERENT workspace does NOT (workspace-scoped applicability).
        val foreign = projection.project(otherWorkspaceId, listOf(resource("res-openai", "openai")))
        assertEquals(0, foreign["res-openai"]?.entitlements?.size)

        // A different provider does not match either (recorded-provider match).
        val otherProvider = projection.project(workspaceId, listOf(resource("res-x", "anthropic")))
        assertEquals(0, otherProvider["res-x"]?.entitlements?.size)
    }

    @Test
    fun `the context window comes from the discovered offering row only`() = runBlocking {
        db.serviceOfferingDao().upsert(
            ServiceOfferingEntity(
                id = "off-gpt",
                serviceId = "svc-openai",
                offeringType = "CHAT",
                name = "GPT",
                description = "",
                contextWindowTokens = 128000,
                supportedCapabilitiesJson = "[]",
                isLocal = false,
                isAvailable = true,
                latencyScoreMs = 100,
                discoveredEpochMs = 1,
                discoverySource = "test"
            )
        )
        val withOffering = projection.project(workspaceId, listOf(resource("res-openai", "openai", offering = "off-gpt")))
        assertEquals(128000L, withOffering["res-openai"]?.contextWindowTokens)

        // No offering row → the honest null (never a guessed number).
        val without = projection.project(workspaceId, listOf(resource("res-anthropic", "anthropic", offering = "off-unknown")))
        assertNull(without["res-anthropic"]?.contextWindowTokens)
    }

    @Test
    fun `rate limits appear only when actually configured`() = runBlocking {
        // Unconfigured: the dimension is omitted (null), not a fake zero.
        val before = projection.project(workspaceId, listOf(resource("res-openai", "openai")))
        assertNull(before["res-openai"]?.rpmLimit)
        assertNull(before["res-openai"]?.tpmLimit)

        economics.configureRateLimits("PROVIDER:openai", 60, 120_000)
        val after = projection.project(workspaceId, listOf(resource("res-openai", "openai")))
        assertEquals(60, after["res-openai"]?.rpmLimit)
        assertEquals(120_000, after["res-openai"]?.tpmLimit)
    }

    // ------------------------------------------------------------------
    // D-FIW-10 continuation (round 2) — the PRICE-PRECEDENCE fix: the
    // offering identity rides the resolution so MODEL > SERVICE > PROVIDER
    // actually runs (the round-1 call passed null — the defect §5.1).
    // ------------------------------------------------------------------

    @Test
    fun `a model-scoped price beats the service and provider scopes`() = runBlocking {
        val now = System.currentTimeMillis()
        // All three scopes registered — the most specific (MODEL = the
        // resource's DISCOVERED offering id) MUST win.
        store.upsertPricing(
            PricingEntry(
                id = "price-provider",
                scope = PricingScope.PROVIDER,
                providerId = "openai",
                serviceId = null,
                modelId = null,
                inputPricePerMillion = MoneyAmount(1_500_000, "USD"),
                outputPricePerMillion = MoneyAmount(3_000_000, "USD"),
                billingClass = BillingClass.PAID,
                pricingVersion = "v-p",
                effectiveFromEpochMs = now - 1_000,
                provenance = "USER_CONFIG"
            )
        )
        store.upsertPricing(
            PricingEntry(
                id = "price-service",
                scope = PricingScope.SERVICE,
                providerId = "openai",
                serviceId = "svc-openai",
                modelId = null,
                inputPricePerMillion = MoneyAmount(5_000_000, "USD"),
                outputPricePerMillion = MoneyAmount(10_000_000, "USD"),
                billingClass = BillingClass.PAID,
                pricingVersion = "v-s",
                effectiveFromEpochMs = now - 1_000,
                provenance = "USER_CONFIG"
            )
        )
        store.upsertPricing(
            PricingEntry(
                id = "price-model",
                scope = PricingScope.MODEL,
                providerId = "openai",
                serviceId = "svc-openai",
                modelId = "off-gpt",
                inputPricePerMillion = MoneyAmount(10_000_000, "USD"),
                outputPricePerMillion = MoneyAmount(20_000_000, "USD"),
                billingClass = BillingClass.PAID,
                pricingVersion = "v-m",
                effectiveFromEpochMs = now - 1_000,
                provenance = "USER_CONFIG"
            )
        )
        val cards = projection.project(
            workspaceId,
            listOf(resource("res-openai", "openai", offering = "off-gpt"))
        )
        val card = cards["res-openai"]
        assertNotNull(card)
        assertTrue(card!!.pricingResolved)
        assertEquals(PricingScope.MODEL, card.price.matchedScope)
        assertEquals(10_000_000L, card.price.inputPriceMicroPerMillion)
        assertEquals(20_000_000L, card.price.outputPriceMicroPerMillion)
        // The less specific prices must NOT leak into the typed values.
        assertFalse(card.price.inputPriceMicroPerMillion == 1_500_000L)
        assertFalse(card.price.inputPriceMicroPerMillion == 5_000_000L)
    }

    @Test
    fun `an expired model price is not used`() = runBlocking {
        val now = System.currentTimeMillis()
        // The MODEL entry EXPIRED yesterday; the PROVIDER entry is live —
        // the resolution must fall to the LIVE provider price, never the
        // stale model one.
        store.upsertPricing(
            PricingEntry(
                id = "price-model-expired",
                scope = PricingScope.MODEL,
                providerId = "openai",
                serviceId = "svc-openai",
                modelId = "off-gpt",
                inputPricePerMillion = MoneyAmount(10_000_000, "USD"),
                outputPricePerMillion = MoneyAmount(20_000_000, "USD"),
                billingClass = BillingClass.PAID,
                pricingVersion = "v-m-stale",
                effectiveFromEpochMs = now - 100_000,
                effectiveToEpochMs = now - 86_400_000,
                provenance = "USER_CONFIG"
            )
        )
        store.upsertPricing(
            PricingEntry(
                id = "price-provider-live",
                scope = PricingScope.PROVIDER,
                providerId = "openai",
                serviceId = null,
                modelId = null,
                inputPricePerMillion = MoneyAmount(2_500_000, "USD"),
                outputPricePerMillion = MoneyAmount(5_000_000, "USD"),
                billingClass = BillingClass.PAID,
                pricingVersion = "v-p-live",
                effectiveFromEpochMs = now - 1_000,
                provenance = "USER_CONFIG"
            )
        )
        val cards = projection.project(
            workspaceId,
            listOf(resource("res-openai", "openai", offering = "off-gpt"))
        )
        val card = cards["res-openai"]
        assertNotNull(card)
        assertTrue(card!!.pricingResolved)
        assertEquals(PricingScope.PROVIDER, card.price.matchedScope)
        assertEquals(2_500_000L, card.price.inputPriceMicroPerMillion)
        assertFalse(card.price.inputPriceMicroPerMillion == 10_000_000L)
    }

    // ------------------------------------------------------------------
    // D-FIW-4 — the actual-cost dimension aggregates
    // ------------------------------------------------------------------

    private fun ledgerEntry(
        id: String,
        model: String?,
        agent: String?,
        task: String?,
        amountMicro: Long?,
        status: String,
        workspace: String = workspaceId,
        tokens: Int = 100,
        currency: String = "USD",
        isEstimate: Boolean = false
    ): CostLedgerEntryEntity = CostLedgerEntryEntity(
        id = id,
        executionId = "exec-$id",
        taskId = task,
        workspaceId = workspace,
        agentId = agent,
        providerId = "openai",
        serviceId = "svc-openai",
        modelId = model,
        resourceId = null,
        inputTokens = tokens,
        outputTokens = 0,
        cachedTokens = 0,
        totalTokens = tokens,
        isEstimate = isEstimate,
        appliedInputPriceMicroPerMillion = null,
        appliedOutputPriceMicroPerMillion = null,
        appliedCachedInputPriceMicroPerMillion = null,
        appliedPricingVersion = null,
        costAmountMicro = amountMicro,
        currency = currency,
        costStatus = status,
        billingClass = "PAID",
        timestampEpochMs = 1
    )

    @Test
    fun `cost dimensions sum known costs count unknowns and scope by workspace`() = runBlocking {
        // Model-A: one KNOWN (1.00) + one UNKNOWN. Model-B: one KNOWN (5.00).
        // Plus: a FOREIGN-workspace row, and an unattributed (NULL model) row.
        db.costLedgerEntryDao().insert(ledgerEntry("l1", "model-a", "agent-1", "task-1", 1_000_000, "ACTUAL"))
        db.costLedgerEntryDao().insert(ledgerEntry("l2", "model-a", "agent-1", "task-1", null, "UNKNOWN"))
        db.costLedgerEntryDao().insert(ledgerEntry("l3", "model-b", "agent-2", "task-2", 5_000_000, "ACTUAL"))
        db.costLedgerEntryDao().insert(ledgerEntry("l4", "model-a", "agent-1", "task-1", 9_000_000, "ACTUAL", workspace = otherWorkspaceId))
        db.costLedgerEntryDao().insert(ledgerEntry("l5", null, "agent-1", "task-1", 7_000_000, "ACTUAL"))

        val byModel = db.costLedgerEntryDao().costByModelFlow(workspaceId).first()
        assertEquals(2, byModel.size)
        val modelA = byModel.first { it.dimKey == "model-a" }
        assertEquals(2, modelA.entries)
        assertEquals(1_000_000L, modelA.knownCostMicro)
        assertEquals(1, modelA.unknownEntries)
        assertEquals(200L, modelA.tokens)
        val modelB = byModel.first { it.dimKey == "model-b" }
        assertEquals(5_000_000L, modelB.knownCostMicro)
        assertEquals(0, modelB.unknownEntries)

        val byAgent = db.costLedgerEntryDao().costByAgentFlow(workspaceId).first()
        // agent-1 carries l1+l2+l5 (the NULL-model row still has an agent).
        val agent1 = byAgent.first { it.dimKey == "agent-1" }
        assertEquals(3, agent1.entries)
        assertEquals(8_000_000L, agent1.knownCostMicro)
        assertEquals(1, agent1.unknownEntries)
        assertEquals(2, byAgent.size)

        val byTask = db.costLedgerEntryDao().costByTaskFlow(workspaceId).first()
        assertEquals(2, byTask.size)
        val task1 = byTask.first { it.dimKey == "task-1" }
        assertEquals(8_000_000L, task1.knownCostMicro)

        // The OTHER workspace sees only its own row.
        val foreignByModel = db.costLedgerEntryDao().costByModelFlow(otherWorkspaceId).first()
        assertEquals(1, foreignByModel.size)
        assertEquals(9_000_000L, foreignByModel.first().knownCostMicro)
    }

    // ------------------------------------------------------------------
    // D-FIW-4 continuation (round 2) — currency separation + estimate
    // separation in the dimension aggregates (§5.2/§5.3).
    // ------------------------------------------------------------------

    @Test
    fun `dimension aggregates never merge different currencies`() = runBlocking {
        // model-a with BOTH USD (1.00) and EUR (2.00) ACTUAL rows.
        db.costLedgerEntryDao().insert(ledgerEntry("mx1", "model-a", "a1", "t1", 1_000_000, "ACTUAL"))
        db.costLedgerEntryDao().insert(
            ledgerEntry("mx2", "model-a", "a1", "t1", 2_000_000, "ACTUAL", currency = "EUR")
        )
        val byModel = db.costLedgerEntryDao().costByModelFlow(workspaceId).first()
        // TWO rows — one per (dimKey, currency); never one merged number.
        assertEquals(2, byModel.size)
        val usd = byModel.first { it.currency == "USD" }
        val eur = byModel.first { it.currency == "EUR" }
        assertEquals(1_000_000L, usd.knownCostMicro)
        assertEquals(2_000_000L, eur.knownCostMicro)
        assertEquals(1, usd.entries)
        assertEquals(1, eur.entries)
    }

    @Test
    fun `dimension aggregates keep estimated sums separate from actuals`() = runBlocking {
        db.costLedgerEntryDao().insert(ledgerEntry("ma1", "model-a", "a1", "t1", 1_000_000, "ACTUAL"))
        db.costLedgerEntryDao().insert(
            ledgerEntry("me1", "model-a", "a1", "t1", 400_000, "ESTIMATED", isEstimate = true)
        )
        val byModel = db.costLedgerEntryDao().costByModelFlow(workspaceId).first()
        assertEquals(1, byModel.size)
        val row = byModel.first()
        // The ACTUAL sum never absorbs the estimate — separate fields.
        assertEquals(1_000_000L, row.knownCostMicro)
        assertEquals(400_000L, row.estimatedCostMicro)
        assertEquals(1, row.estimatedEntries)
        assertEquals(2, row.entries)
    }
}
