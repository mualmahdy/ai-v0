# PHASE 6 — P6-2: FIVE HUBS (Capability Center Re-IA)

Gate: P6-2 of the ratified contract
`docs/completed/phase-6/PHASE-6-CORE-INTERACTION-AND-ECONOMIC-WORKSPACE-V1.md` (§4.A).
Branch: `feat/phase-6-core-interaction-economic-workspace` (base `f2f1b284`).
Status: **DONE — verified locally** (all evidence commands below ran in the
execution sandbox; no gate was claimed PASS without a recorded run).

## 1. What the contract demanded (§4.A — verbatim anchors)

- Exactly **five** top-level destinations are kept — no sixth destination,
  no change to the back-stack contract (`[home, parentTab?, secondary…]`)
  or the navigation-coordinator rules.
- More becomes **five clear, usable hubs**; every group is real — no dead
  cards, no fake records.
- Budget gains its entry **over the existing `budget` route**; the Activity
  shortcut **reuses the existing top-level `activity` destination id** —
  never a second Activity screen.
- All thirteen links are tested, **including Health** (P6-R06).

## 2. The ratified five-hub distribution (from the P6-1 blueprint)

| # | Hub | Entries (route ids) |
|---|-----|---------------------|
| 1 | المعرفة والملفات / Knowledge & Files | `explorer`, `knowledge`, `files` |
| 2 | الذكاء والموارد / Intelligence & Resources | `providers`, `decision`, `radar`, `extensions` |
| 3 | الحوكمة والاستخدام / Governance & Usage | `governance`, `budget`, `tasks` |
| 4 | المراقبة والنظام / Monitoring & System | `health`, `activity` (shortcut) |
| 5 | إعدادات التطبيق / App Settings | `settings` |

13 entry rows total. Every entry maps to a real, already-integrated backend
surface (no route was added or removed from the graph; `budget` and
`activity` reuse their existing routes).

## 3. Implementation shape

- `DashboardScreen.kt`: `capabilityHubs()` (the pure taxonomy) +
  `LocalizedHub/LocalizedEntry` resolved **inside the composable body**
  (§4.4: the local search matches what the user READS — the locale-resolved
  title/description — plus the route id for technical names).
- One-column full-width touch rows at compact widths (§4.4):
  `SectionRow` ≥64dp, `GridCells.Adaptive(220.dp)` (one column at 320dp —
  the pinned CI panel reality; two columns from ~460dp).
- Honest group headers: real entry-count chip with
  `more_group_count_cd` content description (TalkBack-readable), group icon,
  hint line.
- Local search: `more_search_field`; filters by visible names + route ids;
  a non-matching hub's rows disappear; no-match renders the honest
  `more_search_empty` state (no fabricated results, no silent pass-through);
  clearing restores the full taxonomy (state survives scroll/recomposition).
- The grid's scrollable is tagged `more_grid` (see P6-D02 below — the test
  instrument needed the scrollable addressable; a product-level tag, zero
  behavior change).
- AR + EN string parity for every new key (audited; `Phase3BilingualStringsTest`
  updated to the five-hub key set — the old three-group keys are gone with
  the groups they named).

## 4. Evidence (local runs; sandbox = the documented gate environment)

| Suite | Command | Result |
|---|---|---|
| MoreGroupsTest (4) | `:app:testDebugUnitTest --tests com.example.presentation.MoreGroupsTest` | 4/4 PASS |
| NavigationShellTest (21) | `--tests com.example.presentation.NavigationShellTest` | 21/21 PASS |
| Phase3BilingualStringsTest | full unit suite | PASS (five-hub key parity AR/EN) |
| Full unit suite | `:app:testDebugUnitTest` (TZ=UTC) | **2135 tests, 0 failures, 0 errors** |

Pinned by MoreGroupsTest:
- top band renders: page title/subtitle, search field, evidence-derived
  stats row, hub 1 header + its 3 entries;
- every one of the 13 rows composes (programmatic grid scroll) and **its
  click routes to the advertised destination** — `routed == [explorer,
  knowledge, files, providers, decision, radar, extensions, governance,
  budget, tasks, health, activity, settings]`, with explicit assertions that
  `health`, `budget`, and the `activity` SHORTCUT (existing top-level id)
  are all present (P6-R06 closed);
- 320dp one-column reality: the search + stats + first hub + first entries
  all compose (the pinned span-deferred regression guard);
- search: matches "budget" by its localized title; non-matching hub rows
  gone; "zz-no-such-capability" ⇒ `more_search_empty`; clear ⇒ full
  taxonomy restored.

## 5. Defect found and closed inside this gate — P6-D02 (P2, test-infra)

**Repro:** `MoreGroupsTest`/`NavigationShellTest` deterministically missed
`more_tab_radar` (and `more_tab_providers`/`more_tab_tasks` in the nav loop)
— never composed by the swipe-based lazy search.
**Root cause (proven with a scratch probe, then deleted):** a full-height
`swipeUp()` FLINGS this short grid from its top clamp to its bottom clamp
in one gesture — the middle rows sit in the composition GAP between the two
clamped settled sets. Small fractional drags (swipePercent 0.1) scroll
nothing under Robolectric LEGACY graphics (the class's mode — items also
measure taller than under NATIVE, which moves the initial viewport's end).
**Fix:** the product tags its own scrollable (`more_grid`) and both suites
scroll with `performScrollToNode` — the lazy axis walks step by step, no
fling physics, no gap, forward AND backward (probe-verified both
directions). No assertion was weakened; no product behavior changed.
**Regression proof:** the two suites above, green.

## 6. Contract guardrails honored

- No change to `WorkspaceNavigationCoordinator`, the back-stack contract,
  or the five-destination taxonomy (`WorkspaceRoutes.topLevel` untouched).
- No fabricated entry counts (the chip reads `visibleEntries.size`).
- No Arabic strings inside services (all UI strings in resources).
- D-16: AR-RTL and EN-LTR both rendered and captured (Roborazzi matrix
  re-record for Budget covers the sectioned shell; More is covered by the
  JVM suites' RTL composition — `MoreGroupsTest` composes under
  `LayoutDirection.Rtl`).
