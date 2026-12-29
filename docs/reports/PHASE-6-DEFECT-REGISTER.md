# PHASE 6 — DEFECT REGISTER

Discipline per contract §13: every defect carries ID, severity, component,
repro, root cause, fix, regression proof, evidence, status. **All P0/P1
items closed in-phase.** Nothing is hidden as a "future improvement".

## Contract defects (ratified in the P6-0 freeze; closed in-phase)

### P6-R01 — provider cost shown as workspace cost (unscoped, cross-currency, unpriced-as-zero) — **P0 — FIXED**
- Component: budget data layer + Budget screen.
- Repro (pre-fix): the Budget surface presented the pricing-chain
  `costByProviderFlow()` (global, single-currency-merged,
  `COALESCE`-zeroed) as if it were the workspace's provider cost.
- Root cause: the pricing chain has no workspace attribution
  (`calculation_scope_id` NULL on every written row); the query merged
  currencies and folded unknown prices into the sum.
- Fix: workspace truth = new `costByProviderFlow(workspaceId)` DAO over
  `cost_ledger_entries` (the proven-attribution chain) following the
  `CostDimensionRow` contract verbatim (currency-grouped, ACTUAL/ESTIMATED
  separated, UNKNOWN counted, NULL-provider excluded). The calculated query
  became currency-grouped + `unpricedLineCount` and is presented ONLY as
  the tagged GLOBAL Ledger block.
- Regression proof: `BudgetDashboardServiceTest` (workspace scoping +
  isolation + kinds), `ModelEconomicsProjectionServiceTest` (contract),
  `BudgetViewModelTest` (feed split), `BudgetScreenGovernanceFlowTest`.
- Evidence: P6-4 report §2/§6. Status: **FIXED (in-phase)**.

### P6-R02 — the same metric may never appear as a workspace total — **P0 — FIXED with R01**
- The calculated chain is now reachable only as the Ledger's GLOBAL block;
  `workspaceCostByProvider` is the only workspace-labeled provider cost.
- Regression proof: `Phase6BudgetLinkContractsTest` + the VM feed split;
  the Providers & Models section renders the attribution feed.

### P6-D01 — CHAT_MIN_WIDTH_DP (420dp) guard weakened on the base — **P1 — FIXED**
- Repro: `ChatCapabilities` no longer pinned the 420dp chat-minimum (the
  P6-0 extraction; Phase-5 regression).
- Fix: constant restored + boundary tests (639 fails / 640 exact pass =
  220 pane + 420 chat; proportional clamp; constant pinned by name).
  `ChatInputAcceptanceTest` qualifiers moved to honest class interiors
  (w800dp / w1120dp).
- Regression proof: `ChatCapabilityPolicyTest` + `ChatInputAcceptanceTest`.
- Status: **FIXED**.

### P6-R03 — two stacked header bars on the studio route — **P1 — FIXED**
- Fix: the unified studio header (shell facts via value+lambda
  `StudioShellContext`; the ONE shared `WorkspaceSwitcherMenu`); the shell
  top bar is not composed on `STUDIO`.
- Regression proof: `StudioKeyboardImeE2ETest` case 3 (device — compile-
  verified, CI pending); the ReverseLeg journey covers the studio route's
  settings path; header tags asserted across the studio suites.

### P6-R06 — Health route unproven — **P2 — FIXED**
- The Health entry is part of the More taxonomy and its click routing is
  pinned: `MoreGroupsTest` asserts `routed.contains("health")` through the
  real grid.

### P6-R08 — untyped economics projection (Arabic strings from services) — **P1 — FIXED**
- Fix: `ModelEconomicsProjectionService` fully typed
  (`TypedPrice/TypedEntitlement/ModelEconomicsCard`,
  `matchedScope: PricingScope?`, `rpmLimit/tpmLimit: Int?`); precedence from
  the ONE authority; UNKNOWN honest; zero Arabic in services; display
  strings in resources (AR+EN).
- Regression proof: `ModelEconomicsProjectionServiceTest` (typed
  assertions, cached price, scopes, limits).

### P6-R09 — cached-input pricing absent from the editor + card — **P1 — FIXED**
- Fix: `pricing_form_cached_price` field in the pricing editor (P6-R09)
  and `cachedInputPricePerMillion` rendered on the recorded-evidence card;
  the typed Studio card renders the cached price with its currency,
  source, window, and billing class.
- Regression proof: `BudgetScreenGovernanceFlowTest` (pricing editor
  save), `ModelEconomicsProjectionServiceTest` (cached price typed).

### P6-R10 — Budget as one long settings scroll — **P2 — FIXED**
- Fix: the five-tab Economic Control Center shell (P6-4 report §3), every
  editor a focused sheet with a pinned save.
- Regression proof: `BudgetScreenFxManagementTest` +
  `BudgetScreenGovernanceFlowTest` drive the user paths end-to-end;
  `Phase6BudgetLinkContractsTest` pins the five-tab enum; AR+EN captures
  re-recorded + verify PASS.

### P6-R07 — stale IME documentation (`adjustResize`) — **P2 — FIXED (doc reconciliation)**
- Fix: dated blockquote in `docs/CHAT-FINAL-CLOSURE.md` §11 —
  `adjustNothing` is the engineered state (round-4; no-op on API 35+;
  removes the resize contributor on 24–34); the stale line is corrected
  with pointers to the manifest comment and the device evidence path.
- The manifest itself was NOT flipped (no guessing: the engineered state
  and its evidence chain are preserved).

## Defects found DURING the phase (all closed in-phase)

### P6-D02 — More-grid swipe search composition gap (test infra + product tag) — **P2 — FIXED**
- Repro: `MoreGroupsTest`/`NavigationShellTest` deterministically missed
  `more_tab_radar` (and `more_tab_providers`/`more_tab_tasks`).
- Root cause (probe-proven): one full-height swipe FLINGS the short grid
  top-clamp→bottom-clamp; middle rows sit in the composition gap between
  clamped settled sets. Small fractional drags scroll nothing under
  Robolectric LEGACY graphics; LEGACY also measures items taller (moving
  the initial viewport), so the flake's victims differed run-to-run.
- Fix: the product tags its scrollable (`more_grid`); both suites use
  `performScrollToNode` (step-wise lazy-axis walk, forward and backward —
  probe-verified). No assertion weakened; no product behavior change.
- Regression proof: MoreGroupsTest 4/4, NavigationShellTest 21/21.
- Status: **FIXED**.

### P6-D03 — settings action lost its journey-stable tag in FOCUS mode — **P1 — FIXED**
- Repro: `ReverseLegTranscriptDiagnosticsTest` timed out opening settings
  from the studio with the IME up (320dp): `btn_open_settings` absent.
- Root cause: my FOCUS header re-tagged the settings action
  (`btn_focus_policy`) and, over-constrained at 320dp, deferred the gear —
  breaking the studio→settings contract the device/JVM journey suites
  drive.
- Fix: the gear composes in BOTH modes under the one tag
  `btn_open_settings` (route push via `shell.onOpenSettings`); the Tune
  sheet icon keeps `btn_focus_policy`; the workspace-name ellipsis budget
  tightens (56dp) in FOCUS so every action icon fits at 320dp; the
  sessions-browse icon is the single documented deferred affordance in the
  collapsed line.
- Regression proof: `ReverseLegTranscriptDiagnosticsTest` PASS (the exact
  journey that failed), `LanguageSwitchFrameworkPathTest` 3/3.
- Status: **FIXED**.

### P6-D04 — FX editor wall-clock leak broke the VM clock authority — **P2 — FIXED**
- Repro: FX registration through the form produced
  `NOT_YET_EFFECTIVE` applicability and a duplicate REGISTERED rule on
  identical re-submission (the replay test failed).
- Root cause: the sheet resolved a blank "from" with
  `System.currentTimeMillis()` — a DIFFERENT clock from the ViewModel's
  injected `nowEpochMs()`; the rule id embeds the from-timestamp, so
  replay identity diverged.
- Fix: blank ⇒ null; the ViewModel (the one clock authority) resolves it
  against `nowEpochMs()`; honest blank-hint on the field
  (`budget_fx_from_now_hint`).
- Regression proof: `BudgetScreenFxManagementTest` 6/6 (OPEN_ENDED_ACTIVE
  applicability + idempotent `budget_vm_fx_replayed` outcome + one DB row).
- Status: **FIXED**.

### P6-D05 — policy quick-entry did not compose the editor — **P2 — FIXED**
- Root cause: the Overview quick entry set the editor-open flag, but the
  flag is consumed by the POLICY section — the sheet never composed while
  the user stayed on Overview.
- Fix: the quick entry selects the POLICY tab and opens the sheet (one
  predictable landing; closing the sheet leaves the user on the policy
  summary that carries the new version's facts).
- Regression proof: `BudgetScreenGovernanceFlowTest` flows 1–3 drive the
  helper end-to-end (authority/version/rollover against the real DB).
- Status: **FIXED**.

### P6-D06 — CostDimensionRow `entries` expectation (test-only) — **P3 — FIXED**
- My workspace-cost test expected `entries == 2` (kind-filtered); the
  established contract is `COUNT(*)` — all attribution rows of the
  (dimKey, currency) group, kinds carried in separate fields (canonical:
  `ModelEconomicsProjectionServiceTest`'s model-dimension cases). The DAO
  query was correct from the start; the TEST expectation was corrected to
  3 with the contract documented.
- Status: **FIXED (test)**.

### P6-D07 — budget tab route casing (P6-LINK contract) — **P3 — FIXED**
- The builder emitted `it.name` (UPPERCASE) while the typed-link contract
  pins the conventional lowercase query form. Resolved: lowercase in the
  route string + case-insensitive single parse point; pinned by
  `Phase6BudgetLinkContractsTest`.
- Status: **FIXED**.

### P6-D08 — holds feed mid-switch assertion (test-only) — **P3 — FIXED**
- `state.flatMapLatest` keeps the previous period's holds until the new
  Room flow emits; the period-switch test asserted mid-switch. Fixed with a
  bounded settle wait (the assertion itself unchanged).
- Status: **FIXED (test)**.

## Non-defects (recorded for honesty)

- `StudioKeyboardImeE2ETest` initially drafted against `uiautomator` (not on
  the androidTest classpath) — rewritten to the suite family's established
  `uiAutomation.executeShellCommand` helper before any red run; an
  engineering note, not a shipped defect.
- Roborazzi verify failures on projects/files/activity/execution-detail/
  shell-EN captures in this sandbox: **pre-existing environment
  nondeterminism** — the identical failing set reproduces at the BASE
  commit (control run documented in the P6-5 report §2). Not product
  defects; no re-record (would inject sandbox noise into committed
  baselines).
