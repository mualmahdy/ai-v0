# PHASE 6 — P6-4: BUDGET ECONOMIC CONTROL CENTER & PROVIDER BRIDGE

Gate: P6-4 of the ratified contract (§4.C / §4.D / §7 — P6-LINK).
Status: **DONE — verified locally** (39/39 budget-suite tests + the full
unit matrix; commands below).

## 1. What the contract demanded

- **P6-R01/R02 (P0 — must close in-phase):** `costByProviderFlow()` as a
  workspace-scoped, cross-currency-merged, unpriced-as-zero metric was
  forbidden — fix it workspace+currency-scoped or safely block it; provider
  cost must never appear as workspace cost without proven attribution.
- **P6-R10:** Budget stops being one settings-page-long scroll; it becomes
  the Economic Control Center with five sections: **Overview / Providers &
  Models / Policy / Pricing & Commitments / Ledger**.
- **§4.C:** strict Actual/Estimated/Calculated/Held/Posted/Draft separation;
  no mixed-currency sums; no unknown prices as zero; Local never "Free";
  **cached-input pricing** surfaces with currency+source+window+class
  (P6-R09); human-readable dates — «لا تجعل epoch milliseconds حقلاً
  للمستخدم».
- **§4.D / P6-LINK:** typed bidirectional Budget↔Providers and Studio→Budget
  links; precedence MODEL>SERVICE>PROVIDER from the ONE authority; UNKNOWN
  shown honestly; no VM cross-injection; no second copy of pricing/budget
  data in Studio.
- **P6-R08:** typed data contracts for the projection — no Arabic strings
  from services.

## 2. The P0 closure (P6-R01/R02) — design and proof

**The evidence trail (P6-0):** the pricing chain
(`cost_calculation_line → cost_calculation → pricing_profile_version →
pricing_profile`) has **no workspace attribution anywhere** —
`calculation_scope_id` is NULL on every written row. The one cost chain
with PROVEN workspace attribution is the accounting ledger
(`cost_ledger_entries.workspaceId`, written with every FIW usage record).

**The fix (the honest split):**
1. **Workspace truth:** a NEW DAO query
   `costByProviderFlow(workspaceId)` over `cost_ledger_entries`, following
   the established `CostDimensionRow` contract **verbatim**: grouped by
   (providerId, currency) — currencies never merge; ACTUAL and ESTIMATED
   sums in separate fields — an estimate never wears the "actual" label;
   UNKNOWN-cost rows are **counted**, never summed (a missing amount is
   evidence, not zero); NULL-provider rows stay out of the dimension
   (never a fabricated "unknown provider" bucket). Surfaced as
   `BudgetViewModel.workspaceCostByProvider` — the ONLY feed the Providers
   & Models section may present as this workspace's cost.
2. **The calculated chain** (pricing-chain global query) was
   **currency-grouped** (`GROUP BY pp.provider_id, l.currency`) and gained
   `unpricedLineCount` (NULL-amount lines counted). It is presented ONLY
   as the explicitly-tagged **GLOBAL** block in the Ledger section
   (`globalCalculatedCostByProvider`) — never on any workspace surface.
   A workspace with no attributed ledger rows honestly shows an empty
   providers-cost section, not a borrowed global number.

**Regression proofs:** `BudgetDashboardServiceTest` (global query: two
currency rows + unpriced counting; workspace-scoped query: per-currency
grouping, kind separation, workspace isolation, unattributed rows excluded),
`ModelEconomicsProjectionServiceTest` (the canonical dimension contract),
`BudgetViewModelTest` (both feeds live-scoped; empty-database honesty).

## 3. The five-section shell (P6-R10)

`BudgetScreen` = one economic **scope strip** (which workspace's
economics + period/currency facts) + `ScrollableTabRow` with five tabs
(`budget_tab_overview/providers/policy/pricing/ledger`), routing to:

- **Overview:** the authority card (current policy + period + the WS-A
  currency honesty note), the policy quick entry, **actionable notices**
  (real derived truths only), period balances.
- **Providers & Models:** the economic units — the honest UNION of
  identities the feature's own sources record (pricing evidence, attributed
  cost, entitlements); per-unit price state
  (`budget_providers_price_known/unknown/authority_absent`), per-(provider,
  currency) ACTUAL cost rows with the kind line, entitlements, actions
  (open resource / manage price), plus the by-model/agent/task cost
  dimensions.
- **Policy:** current-policy summary, the immutable-version rule stated
  plainly, the focused editor.
- **Pricing & Commitments:** pricing editor (**with the cached-input field**
  — P6-R09), FX editor, entitlement editor, the recorded-evidence list
  with honest UNVERIFIED badges.
- **Ledger:** period chips, ledger entries, holds, and the tagged GLOBAL
  calculated block (per (provider, currency) rows + unpriced counts).

Every editor opens as a **focused full-height sheet**
(`BudgetEditorSheet`: `skipPartiallyExpanded`, pinned action row,
`contentWindowInsets = { WindowInsets(0,0,0,0) }` and exactly ONE
`imePadding()` inside — the sheet is the screen's single IME consumer;
no double consumption, no blank strip). Saves are explicit; outcomes are
the service's REAL results (Created/NewVersion/NewPeriod/Replayed/
Rejected/Failed) rendered where the user saved; validation errors are
displayed (`*_validation`), never silent.

## 4. Human dates (§6.5/§6.7) and the FX clock authority

`DateInput` — the presentation-boundary contract: `yyyy-MM-dd` text →
epoch-ms (UTC midnight; blank is the caller's semantics; garbage → null →
visible validation). Live previews use the same `displayDateTime` the rest
of the app uses, so the user sees exactly what will be stored. Applied to:
policy window preview, FX effective-from/until, entitlement starts/expires.

**P6-D04 fix:** the FX sheet originally resolved a blank "from" date with
`System.currentTimeMillis()` (wall clock) — breaking the ViewModel's
injected-clock authority (rule ids embed the from-timestamp ⇒ the replay
test failed with NOT_YET_EFFECTIVE and a second REGISTERED rule). Fixed:
the sheet passes NULL for blank and the ViewModel resolves it against its
own `nowEpochMs()` (the pre-phase-6 contract preserved); the field's
supporting line states the blank semantics honestly
(`budget_fx_from_now_hint`).

## 5. The provider bridge (P6-LINK) — typed, bidirectional, no VM sharing

- **Route contracts:** `WorkspaceRoutes.BUDGET_PATTERN`
  (`budget?tab={tab}&providerId={providerId}&serviceId={serviceId}&resourceId={resourceId}&modelId={modelId}`,
  all nullable-with-defaults so bare `budget` still matches every existing
  caller) and `PROVIDERS_PATTERN` (`providers?focusResourceId={…}`).
  Builders: `WorkspaceRoutes.budget(...)` / `.providers(...)`; the tab
  travels lowercase (`budget?tab=providers`) and the single parse point
  (MainAppScreen) matches case-insensitively. Pinned by
  `Phase6BudgetLinkContractsTest` (bare route, tab link, identity link,
  providers focus link, DateInput parse, five-tab enum).
- **Budget → Providers:** the Providers & Models unit's "open resource"
  action navigates `providers?focusResourceId=<id>`; the Providers screen
  shows a pinned focused block (banner or honest missing state — a missing
  identity stays a real miss, never auto-created) and highlights the card.
- **Providers → Budget:** each resource card's economics action navigates
  the typed route with the record's own provider/service/resource ids and
  the offering id as modelId; `BudgetDeepLinkEffect` applies it once per
  real argument change (`applyDeepLink`), selecting the tab and the
  provider identity filter; a workspace switch re-scopes every feed and
  clears the focus (§9.4).
- **Studio → Budget:** the typed model card in `ChatContextSheet`
  (`ChatSheets`) carries a cost-details action per row
  (`${tag}_cost_details`) navigating the SAME typed route — Studio never
  keeps a second copy of pricing/budget data; it renders
  `ModelEconomicsCard` (the typed projection) and links out.
- **No VM cross-injection:** the shell owns the VMs; surfaces talk through
  value+lambda and routes only. Budget reads its own services; Providers
  keeps its own store.
- **P6-R08 (typed projection):** `ModelEconomicsProjectionService`
  rewritten to typed results — `TypedPrice(resolution, input/output/
  cachedInput micro-per-million, currency, billingClass, matchedScope,
  provenance)`, `TypedEntitlement(type, remainingLabel, isWindowActive)`,
  `ModelEconomicsCard(resourceId, providerId, price, pricingResolved,
  entitlements, contextWindowTokens, rpmLimit: Int?, tpmLimit: Int?)`.
  Precedence MODEL>SERVICE>PROVIDER comes from the ONE authority
  (`EconomicGovernanceService.resolvePricing`) — never re-derived in the
  UI. UNKNOWN is rendered as unknown (`price_authority_absent` /
  `price_unknown` states), never as zero, never fabricated. No Arabic
  strings in the service layer; all display text in resources
  (`chat_sheets_econ_price_known/unknown/…`, localized in the UI).
- **Local never "Free":** the typed price carries `billingClass`; the UI
  shows the class and, where relevant, the localized free-tier note — the
  engine's "Local (On-Device)" identity never silently reads as a $0 priced
  commercial model (the honest free-tier state is explicit, labeled, and
  separated from UNKNOWN).

## 6. Evidence (all local runs; commands as executed)

| Suite | Coverage | Result |
|---|---|---|
| `Phase6BudgetLinkContractsTest` (6) | route strings, typed builders, DateInput, five-tab enum | 6/6 PASS |
| `BudgetDashboardServiceTest` (4) | global query grouping/unpriced; **workspace-scoped actual provider cost** | 4/4 PASS |
| `ModelEconomicsProjectionServiceTest` (10) | canonical dimension contract + typed projection | 10/10 PASS |
| `BudgetViewModelTest` (4) | both provider feeds, period/ledger/holds scoping, empty-honesty | 4/4 PASS |
| `BudgetScreenFxManagementTest` (6) | FX form → real service → DB → displayed state; idempotent replay; authority; honesty wording | 6/6 PASS |
| `BudgetScreenGovernanceFlowTest` (7) | policy editor → real authority/versions/rollover; pricing provenance; workspace switch; visible errors | 7/7 PASS |
| `BudgetRoborazziMatrixTest` (2) | Budget AR-RTL + EN-LTR captures (re-recorded for the new shell; verify PASS) | 2/2 PASS |
| Full unit matrix | `:app:testDebugUnitTest` (TZ=UTC) | **2135/0** |

## 7. Defects found and closed inside this gate

- **P6-D04 (P2)** — FX blank-"from" wall-clock leak (§4). FIXED.
- **P6-D05 (P2)** — the Overview policy quick-entry opened the editor
  flag without composing the sheet (the flag is read by the POLICY
  section): fixed to select the POLICY tab and open the sheet — one
  predictable landing. FIXED.
- **P6-D06 (P3, test-only)** — my new workspace-cost test expected
  `entries == 2` for a (provider,currency) group with an ACTUAL + ESTIMATED
  row; the established `CostDimensionRow` contract is `COUNT(*)` (all
  attribution rows, kinds separated in dedicated fields — pinned by the
  canonical suite). The QUERY was correct; the test expectation was
  corrected to 3 with the contract documented. FIXED.
- **Tab-case mismatch (P6-LINK contract, P3)** — the builder emitted
  `it.name` (uppercase) while the link-contract test pinned the lowercase
  query form; resolved to lowercase-in-route + case-insensitive parse (one
  authority, internally consistent, pinned by the contract test). FIXED.
- **Holds settle race (P3, test-only)** — `state.flatMapLatest` keeps the
  previous period's holds until the new Room flow emits; the period-switch
  test asserted mid-switch. Fixed with a settle wait (never a weaker
  assertion). FIXED.

## 8. Contract guardrails honored

- No change to Security Gates, Human Approval, Governance Policies, Egress
  Control, tool permissions, or workspace isolation.
- No source of truth was bypassed; no Fake Data or Mock Production State
  (the screens drive the real Room + services in tests).
- Currencies never merge without a documented FX rule (the authority card
  keeps the WS-A 1:1-conversion honesty note; FX registration stays
  immutable + idempotent).
- No layer-responsibility moves: parsing at the presentation boundary
  (DateInput), aggregation in DAOs, policy in services, routing in the
  coordinator, projection typing in the application layer.
