package com.example.presentation.ui.screens.budget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.core.budget.BillingClass
import com.example.presentation.ui.navigation.WorkspaceRoutes
import com.example.presentation.viewmodel.BudgetViewModel

/**
 * ============================================================================
 * BudgetScreen — the ECONOMIC CONTROL CENTER (Phase 6 §6 — P6-BUDGET)
 * ============================================================================
 *
 * The screen stops being a settings-page-long single scroll (P6-R10) and
 * becomes what the contract defines: ONE economic context strip + five
 * clear sections (Overview / Providers & Models / Policy / Pricing &
 * Commitments / Ledger) behind a scrollable tab row — every editor a
 * focused full-height sheet with its save pinned above the IME (§6.8), every
 * money figure carrying its currency, kind and scope (§7.4), and the old
 * unscoped mixed-currency provider total GONE from any workspace surface
 * (P6-R01/R02 — the honest workspace cost lives in Providers & Models;
 * the calculated chain appears only as the tagged GLOBAL block in Ledger).
 *
 * Section state (the active tab + the provider identity focus) is feature
 * state on the ViewModel: a deep link from Providers/Studio selects its
 * section typed (§7.2), a workspace switch re-scopes every feed and clears
 * the focus (§9.4).
 */
@Composable
fun BudgetScreen(
    viewModel: BudgetViewModel,
    /** PHASE 6 (§6.3): the active workspace's DISPLAY name (the shell's fact). */
    workspaceName: String? = null,
    /** PHASE 6 (§7.2): the typed navigation seam (Providers/Studio bridges). */
    onNavigate: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val periodBalances by viewModel.periodBalances.collectAsState()
    val workspaceCostByProvider by viewModel.workspaceCostByProvider.collectAsState()
    val globalCalculatedCost by viewModel.globalCalculatedCostByProvider.collectAsState()
    val providerUnits by viewModel.providerUnits.collectAsState()
    val ledgerEntries by viewModel.ledgerEntries.collectAsState()
    val holds by viewModel.holds.collectAsState()
    // D-FIW-4 (continuation round 2 — preserved through Phase 6): the
    // ACTUAL-cost dimensions (model/agent/task), workspace-scoped and
    // (dimKey, currency)-grouped. §6.2 places them in Providers & Models.
    val costDimensions by viewModel.costDimensions.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("budget_screen")
    ) {
        // ---- §6.3: the economic SCOPE strip (one line: WHICH workspace's
        // economics, with the period/currency facts from the projection) ----
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier
                        .size(30.dp)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.AccountBalance,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = workspaceName
                            ?.let { stringResource(R.string.budget_scope_workspace, it) }
                            ?: stringResource(R.string.budget_scope_no_workspace),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("budget_scope_strip")
                    )
                    val policy = state.authority?.modernPolicy
                    val period = state.authority?.modernPeriod
                    if (policy != null && period != null) {
                        Text(
                            text = com.example.presentation.ui.format.displayDateTime(period.periodStartEpochMs) +
                                " • " + policy.currency,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // ---- §6.2: the five sections ----
        val tabs = listOf(
            WorkspaceRoutes.BudgetTab.OVERVIEW to R.string.budget_tab_overview,
            WorkspaceRoutes.BudgetTab.PROVIDERS to R.string.budget_tab_providers,
            WorkspaceRoutes.BudgetTab.POLICY to R.string.budget_tab_policy,
            WorkspaceRoutes.BudgetTab.PRICING to R.string.budget_tab_pricing,
            WorkspaceRoutes.BudgetTab.LEDGER to R.string.budget_tab_ledger
        )
        ScrollableTabRow(
            selectedTabIndex = tabs.indexOfFirst { it.first == state.selectedTab }
                .coerceAtLeast(0),
            edgePadding = 16.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("budget_tabs")
        ) {
            tabs.forEach { (tab, labelRes) ->
                Tab(
                    selected = state.selectedTab == tab,
                    onClick = { viewModel.selectTab(tab) },
                    text = { Text(stringResource(labelRes)) },
                    modifier = Modifier.testTag("budget_tab_${tab.name.lowercase()}")
                )
            }
        }

        // ---- The ACTIVE section (width-capped so money rows stay scannable
        // on tablets and landscape) ----
        androidx.compose.foundation.layout.Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .widthIn(max = com.example.presentation.state.Phase6SpacePolicy.BUDGET_CONTENT_MAX_WIDTH_DP.dp)
                .fillMaxWidth()
        ) {
        when (state.selectedTab) {
            WorkspaceRoutes.BudgetTab.OVERVIEW -> BudgetOverviewSection(
                viewModel = viewModel,
                state = state,
                periodBalances = periodBalances,
                onOpenPolicyEditor = {
                    // §6.3: the overview's quick entry jumps to the POLICY
                    // section AND opens the SAME focused editor (the Policy
                    // tab hosts it permanently) — one predictable landing:
                    // closing the sheet leaves the user on the policy
                    // summary that carries the new version's facts.
                    viewModel.selectTab(WorkspaceRoutes.BudgetTab.POLICY)
                    viewModel.setEditorOpen(BudgetViewModel.EditorKind.POLICY, true)
                }
            )

            WorkspaceRoutes.BudgetTab.PROVIDERS -> BudgetProvidersSection(
                viewModel = viewModel,
                state = state,
                units = providerUnits,
                costDimensions = costDimensions,
                // §7.2: Budget → Providers — the focused identity rides the
                // typed route; the Providers screen owns the presentation.
                onOpenProviderResource = { providerId ->
                    onNavigate(WorkspaceRoutes.providers(focusResourceId = providerId))
                }
            )

            WorkspaceRoutes.BudgetTab.POLICY -> BudgetPolicySection(
                state = state,
                onConfigure = { amount, currency, overage, days ->
                    viewModel.configureWorkspaceBudget(amount, currency, overage, days)
                },
                onOpenEditor = { open ->
                    viewModel.setEditorOpen(BudgetViewModel.EditorKind.POLICY, open)
                }
            )

            WorkspaceRoutes.BudgetTab.PRICING -> BudgetPricingSection(
                viewModel = viewModel,
                state = state,
                onCheck = { provider, service, model ->
                    viewModel.checkPricing(provider, service, model)
                },
                onSave = { provider, service, model, inputPrice, outputPrice, cachedPrice, currency, billingClass, untilEpoch, evidence ->
                    viewModel.savePricing(
                        providerId = provider,
                        serviceId = service,
                        modelId = model,
                        inputPricePerMillionText = inputPrice,
                        outputPricePerMillionText = outputPrice,
                        cachedInputPricePerMillionText = cachedPrice,
                        currencyText = currency ?: "USD",
                        billingClass = billingClass,
                        effectiveUntilEpochMs = untilEpoch,
                        sourceNote = null,
                        evidenceReference = evidence
                    )
                },
                onResync = { viewModel.resyncPricingCatalog() },
                onRegisterFx = { from, to, rate, fromEpoch, untilEpoch, authority ->
                    viewModel.registerFxRule(from, to, rate, fromEpoch, untilEpoch, authority)
                },
                onRegisterEntitlement = { provider, scope, type, kind, quantity, unit, monetary, currency, credit, creditUnit, startsEpoch, expiresEpoch, resetPolicy ->
                    viewModel.registerEntitlement(
                        provider, scope, type, kind, quantity, unit, monetary, currency,
                        credit, creditUnit, startsEpoch, expiresEpoch, resetPolicy
                    )
                }
            )

            WorkspaceRoutes.BudgetTab.LEDGER -> BudgetLedgerSection(
                viewModel = viewModel,
                state = state,
                periodBalances = periodBalances,
                ledgerEntries = ledgerEntries,
                holds = holds,
                globalCalculatedCost = globalCalculatedCost
            )
        }
        }
        }
    }

}

/**
 * PHASE 6 (§7.2 — P6-LINK): the NavHost-level deep-link effect. Called by
 * the route composable with the CURRENT arguments: a changed deep link
 * selects its typed section focus (the ViewModel re-verifies against its
 * live feeds; the route argument is never an authorization).
 */
@Composable
fun BudgetDeepLinkEffect(
    viewModel: BudgetViewModel,
    tab: WorkspaceRoutes.BudgetTab?,
    providerId: String?,
    serviceId: String?,
    resourceId: String?,
    modelId: String?
) {
    LaunchedEffect(tab, providerId, serviceId, resourceId, modelId) {
        viewModel.applyDeepLink(tab, providerId, serviceId, resourceId, modelId)
    }
}
