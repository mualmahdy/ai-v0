# Product Decisions — AI-V0 (Design Closure 2026, Phase 3 / P3)

> This file records explicit, dated PRODUCT and ARCHITECTURE decisions made
> while closing the Design Closure 2026 gap register (Phases 0–3). Each
> entry states the decision, the reason, and what would reopen it. It is
> the in-repo home the audit asked for (the code comments referenced
> the "Design Closure 2026, ADR-x" with no in-repo record).

---

## D-16 — Language mechanism and locale formatting closure: per-app language with system follow (OD-05 option ب) and locale-following display formatting (OD-06); font stays system (product owner decision, 2026-12-10 — Phase 3: Design & Language Foundations)

**Decision (2026-12-10, product owner — "Phase 3 — Design & Language Foundations" execution order):** the two open decisions that gate Phase 3 are CLOSED as follows. This is the product-governance pin recorded in the Phase 3 execution order; Phase 3 implements it.

1. **OD-05 (language-selection mechanism & priority): option (ب) — system follow + persisted manual override (per-app language).** The UI language follows the SYSTEM locale by default; the user may override it per-app from Settings with a **three-way selector — «حسب النظام» (System) / «العربية» (Arabic) / "English"**. Platform wiring: **Android 13+ (API 33+)** declares the supported set via `localeConfig` and applies the choice through the official per-app language path (`LocaleManager.setApplicationLocales` — the system persists and reapplies it); **Android 8.0–12L (API 24–32 compat)** uses an internal persisted override (`language_settings.preferences_pb` DataStore, Application-owned) applied by wrapping the Activity base context with the chosen locale configuration — **WITHOUT changing MainActivity's inheritance** (it stays a `FragmentActivity`; AppCompatDelegate is NOT used — the execution order's explicit constraint) and **without touching the AppLock/biometric wiring**. Switching is **immediate** (the Activity recreates on the policy change); **state is preserved across recreation** (the navigation back stack and the feature ViewModels survive `recreate()` — the OD-07 back contract is untouched). Persistence: on <33 the DataStore policy is the single source of truth, cached at Application scope so `attachBaseContext` can read it synchronously; on 33+ the system's own per-app storage is authoritative and the in-app selector syncs through `setApplicationLocales` (an empty list = follow system). **TN-13** (the test pattern) pins: system-follow default, manual override, switch-back, and persistence across restart.
2. **OD-06 (number/date/currency formatting + dual-language font): locale-following display formatting via ONE unified formatter; font stays the system family.** **Numbers, percentages, dates, times and currency AMOUNTS format according to the display locale** through one unified display-formatting utility adopted screen-by-screen as the extraction waves touch each screen — with these binding guards: (a) **display-only** — stored values, grouping keys, the USD/EUR/SDG isolation and the actual-vs-estimated separation are NOT touched (the D-FIW-4 guard); (b) **null and UNKNOWN never fabricate a zero** — a missing measurement displays as the honest empty/unknown text, never a formatted 0; (c) dates keep the **unified numeric pattern** (`yyyy/MM/dd` date, `HH:mm` 24-hour time) — the current product pattern — now resolved locale-aware (Gregorian; stored ISO representations unchanged); (d) **Arabic keeps Latin (western) digits** (the Arabic display locale resolves with the Latin number system) — visual continuity with the app's Arabic-first present: technical IDs, versions, currencies and code blocks already render in Latin digits, and an unreviewed flip to Arabic-Indic digits is exactly the blind locale assumption spec §14.4 prohibits; an independent digit-style setting stays the recorded future option (reopenable, not built now); (e) **the font stays the system family** (`FontFamily.Default`) — embedding a dual-script family (spec §11.4) requires a license review plus real-device visual-balance testing that no phase has commissioned; recorded as future work, not a Phase 3 deliverable.

**Scope & boundaries (binding):** implementation on branch `feat/phase-3-design-language-foundation` from `main@02e1119`. The layout direction follows the UI language at the app level (PD-UI-09): the transitional `LocalLayoutDirection provides LayoutDirection.Rtl` pin in `MainActivity` is **replaced by locale-derived direction** (AR→RTL, EN→LTR) — one control point, no per-screen direction code; the Bidi LTR isolation islands for code/technical content (ChatRichContent) are the pattern to generalize. MainActivity inheritance, the AppLock gate, the three frozen navigation modes (D-14), the five destinations and the "More" structure (D-15), and the OD-07 back contract are all untouched. No third language enters this scope (PD-UI-08).

**Evidence base:** `docs/phase-0/BILINGUAL-READINESS-AUDIT.md` (§3 inventory — remeasured fresh at branch start for this phase: **3,178 Arabic string literals across 179 main-source Kotlin files**; the 3,171/199 figures remain the a44d05a historical baseline, NOT reused for this phase's capacity math), the OD-05/OD-06 option histories (preserved as history in `docs/phase-0/PHASE-0-OPEN-DECISIONS.md`), spec v1.1 §14.4/§17, and the UI-Complexity map §7 risk rows R-L6..R-L8.

**Reopen when:** the product owner explicitly issues a new decision order — e.g. adopting an independent digit-style setting (hindi/latn) after use-case review (OD-06's recorded future option), commissioning an embedded dual-script font family, or adding a third language (a new PD-UI-08-level scope decision).

---

## D-15 — Information architecture closure: the five top-level destinations stand in their current order; "More" keeps its three groups; the two radars stay separate (product owner decision, 2026-12-09 — Step 3, scenario A/A/A)

**Decision (2026-12-09, product owner — "Step 3 — Information Architecture &
Top-Level Destinations Closure" execution order, scenario A/A/A — the
documented retention):** the three remaining open IA decisions of Phase 0 are
CLOSED as follows. This is a product-governance documentation closure; it is
NOT a re-design or re-implementation of the navigation shell — **no app code
changed** (docs-only diff, verified in the closure report). The prior
decision history in `PHASE-0-OPEN-DECISIONS.md` is preserved as history.

1. **OD-01 (remainder — the top-level destination list & order): option A.**
   The five current top-level destinations stand **in their current order**:
   الرئيسية `home` → المحادثة `studio` → المشاريع `projects` → النشاط
   `activity` → المزيد `more` (labels: nav_home/nav_chat/nav_projects/
   nav_activity/nav_more; the ONE taxonomy `TopLevelDestinations.kt`).
   Execution («التنفيذ») **remains a secondary destination** — NOT promoted
   to a sixth top-level destination in this step. Its existing entry points
   all stand (none removed; no back/entry-source semantics changed): the
   tasks board (the "المهام وخطط العمل" card in "More"), the live-execution
   card inside the studio conversation, and the execution-artifacts section
   in Activity. **Future reopen conditions (functional indicators only —
   recorded for review, NOT to be instrumented now; no new analytics system
   is to be built in this step):** the promotion may be reconsidered only if
   evidence shows execution becoming an independent, recurring center of
   work — a complete execution-management cycle (planning → tracking →
   results); management of running/pending/stopped/failed tasks; a real
   need for follow-up/resume/approval handling; workflow-usage growth making
   execution a daily center of gravity; usage evidence or usability-test
   results supporting promotion. Until then it stays a detail surface, not
   a top-level destination.
2. **OD-03 ("More" structure): option A.** The three existing groups
   (مساحة العمل / الذكاء / الحوكمة والنظام) and their cards stand AS-IS —
   no redistribution, no renaming, no moves. The five-hubs model (spec §5.2)
   is NOT implemented in this step; it is recorded as a **future reference
   option for Phase 6 review**, adoptable only if the product owner
   explicitly decides so then (the W2 path was explicitly NOT activated).
   Measured repo fact (honest scope note): the cards in `DashboardScreen.kt`
   are currently **eleven** — the "صحة النظام والإصلاح" card was added to
   the governance group after this register was founded at ten — the
   retention covers all eleven as they stand; the health card remains
   OUTSIDE the ten test-pinned "More" path tests (a documented coverage gap
   in the closure report — out of scope to fix here). **Terminology guard
   (binding):** accessibility (قابلية الوصول — a path exists that allows
   reaching the function) is DISTINCT from discoverability (قابلية
   الاكتشاف — the user can know where the function lives and find it without
   guessing). The current path tests prove accessibility ONLY; they do not
   by themselves prove ease of discoverability — **do NOT claim the current
   "More" structure is the best usability arrangement merely because path
   tests pass.** Reopen when: evidence emerges of discoverability
   difficulty/degradation, or comparative usability tests show the
   five-hubs model materially improves function discoverability.
3. **OD-04 (the two radars' placement): option A.** Separation and current
   placements stand: the **operational capability radar** stays a section
   inside Governance (its user: owner/operator — decision & cost); the
   **technical-evolution radar** stays an independent screen in the
   secondary routes (its user: the technical-capability builder).
   **Merging the two radars is prohibited** — purpose, user, data, and
   lifecycle differ. No change to radar logic, services, data sources,
   capability states, or approval gates. If the five-hubs model is adopted
   in a future phase, the radars' spatial distribution may be revisited
   accordingly, preserving their functional independence.

**Scope & boundaries (binding):** a docs-only governance closure on branch
`feat/step-3-ia-destinations` from `main@497a0d7`. One information
architecture across the three approved navigation modes (D-14 — Bottom /
Side / Adaptive): the shell composes from the ONE `topLevelDestinations`
taxonomy — no per-mode destination lists. `WorkspaceNavigationCoordinator`,
`TopLevelDestinations`, and `NavigationDestinationLabels` are untouched;
D-14 (the three modes) and OD-07 (the Step-1 back contract) are NOT
reopened; no sixth top-level destination; no destination removed; no
order/route/label/icon-identity change; W2 (the five-hubs redistribution)
explicitly NOT activated.

**Evidence base:** `docs/phase-0/PHASE-0-OPEN-DECISIONS.md` (the options
history — preserved as history), the Step 3 execution order (scenario
A/A/A), the ten path-pinned "More" entries in `NavigationShellTest`,
`NAVIGATION-ALTERNATIVES-ANALYSIS.md` §0, and the measured repo state
(`DashboardScreen.kt`, `WorkspaceRoutes.kt`, `TopLevelDestinations.kt`,
`strings.xml` labels). Closure report with the discoverability walkthrough
and gate evidence: `docs/reports/STEP-3-IA-CLOSURE.md`.

**Reopen when:** the product owner explicitly issues a new decision order
(per decision — the three reopen clauses above govern each).

---

## D-14 — Navigation architecture FROZEN: exactly three modes — Bottom Navigation, Side Navigation, Adaptive Navigation (product owner decision, 2026-12-07)

**Decision (2026-12-07, product owner — "Navigation Architecture Decision
Freeze"):** the navigation architecture is FROZEN at **three modes**,
superseding the five-independent-alternatives framing (A–E) studied in
Phase 0 (`docs/phase-0/NAVIGATION-ALTERNATIVES-ANALYSIS.md` §3; the study
is preserved there as the decision's evidence base, re-framed by its
governing §0). This is an APPROVED architectural amendment, final for the
current phase — not a proposal for re-discussion. The prior decision log
below is untouched history.

1. **Bottom Navigation** (merges study alternatives A + B into ONE mode) —
   a main bottom navigation bar with an independent **"Lock Taskbar"
   setting** (a setting WITHIN this mode, NOT a separate mode): locked =
   the bar stays pinned and visible; unlocked = the user may collapse or
   hide the bar and recall it, with a clear recall affordance after
   hiding. **No separate mode "B" is created.** General rule: bottom-bar
   mechanisms are not duplicated across modes without architectural
   necessity (the small-screen bottom presentation inside Adaptive is a
   documented adaptive necessity, built on one shared component — not a
   second copy).
2. **Side Navigation** (merges study alternatives C + D into ONE mode) —
   a **Primary Sidebar** for general navigation between app sections
   (main destinations such as Chat, Projects, Studio, Activity, Library,
   Settings — illustrative examples, not the final list; supports
   collapse/expand) plus an **optional Secondary Sidebar** (a feature
   WITHIN this mode, NOT a separate mode and NOT an additional primary
   destination): enable/hide from navigation settings; independent
   visibility/collapse/expand state from the primary; opening or closing
   it must NOT change the base destination or corrupt the Back Stack;
   contains two logical sections — a **Contextual Section** (content
   follows the current screen/workspace/task) and **Pinned Items/Tools**
   (user-pinned tools that remain available across screens); fully
   hideable with re-show from settings or a clear control; on small
   screens both bars adapt without being forced together over the
   workspace, each keeping independent state and appropriate access.
   **No separate mode "D" is created** — the two-bar configuration is an
   optional expanded configuration of Side Navigation itself.
3. **Adaptive Navigation** (study alternative E kept as its own mode) —
   the app picks the appropriate navigation layout for the available
   space/screen size; **this is the default recommended choice**; small
   screens = suitable bottom presentation, medium = suitable side
   presentation, wide = primary navigation + optional secondary panel
   (show/hide remains a user preference); size/orientation changes must
   not lose the current destination, workspace state, or user settings.

**Navigation settings reflect ONLY the three modes.** Per-mode settings
appear only when that mode is selected and inapplicable options are never
shown (chosen mode; Lock Taskbar with Bottom Navigation; primary sidebar
collapse/expand; secondary sidebar enable/hide and independent
collapse/expand where supported; pinned items/tools management; adaptive
behavior settings with Adaptive Navigation). Preferences persist across
restarts and must not change unintentionally across projects/workspaces.

**RTL/LTR:** in RTL the primary sidebar sits at **Start** (right) and the
secondary at **End** (left); LTR mirrors correctly via Start/End
semantics; no positional direction hardcoding that breaks either
language.

**Breakpoints** (the 600/840dp values measured in Phase 0) are INITIAL
values for testing and validation, not immutable constraints; Window
Size Classes, Compose capabilities and the versions actually present in
the project must be respected when finalizing them.

**What this decision does NOT resolve** (remains open in
`docs/phase-0/PHASE-0-OPEN-DECISIONS.md`): the final destination list and
order within the modes (the remainder of OD-01), the return-to-source
policy (OD-07), the "More" structure (OD-03), radar placement (OD-04),
the language-selection mechanism (OD-05), number/date/currency formats
(OD-06), the ADR-6 reference (OD-02), and the standalone agents page
(OD-08).

**Reopen when:** the product owner explicitly issues a new decision
order. Implementation evidence from Phases 1–4 may refine VALUES
(breakpoints, destination lists) within the three-mode architecture; it
does not reopen the three-mode structure itself.

---

## D-1 — UI language: Arabic-only, inline (GAP-20 / ADR-6 point 5)

**Decision (2026-09):** the product is **Arabic-only for now**. All
user-facing copy lives as Arabic string literals in the Compose screens
(~600 literals across 14 screens), the layout direction is pinned to RTL
in `MainActivity` (`LocalLayoutDirection provides LayoutDirection.Rtl`)
regardless of device locale, and there is **no i18n infrastructure** (a
single `values/strings.xml` containing only `app_name`; no `values-*`
qualifiers, no `localeConfig`, no per-app language support).

**Why:** the audience is Arabic-first; every screen already renders a
coherent RTL Arabic experience. Extracting ~600 literals to resources NOW
would be churn with no user-visible value — and per ADR-6 the
MainViewModel/UiState decomposition (feature ViewModels) comes FIRST; doing
resource extraction before that split would just move the same debt.

**Reopen when:** the UI-redesign track (ADR-6) starts. Then: NEW screens
introduce `stringResource()` from day one; existing literals migrate screen
-by-screen as each screen is redesigned. Do not mix inline literals into
new screens after that point.

**RESOLVED — substance superseded (2026-12-06, Phase 0 / UI-UX Product Design
Spec v1.1 adoption):** the reopen condition fired — the UI-redesign track ran
to completion (8/8 slices), and the product owner adopted the UI/UX spec
v1.1 (PD-UI-08/09/10), making **Arabic + English with language-following
layout direction (AR→RTL, EN→LTR)** an approved product requirement:

- The UI language scope is **Arabic + English** (no third language in this
  scope, per PD-UI-08). Arabic-only + RTL-pinned + no-i18n-infra is no longer
  the end state.
- Layout direction follows the UI language at the APP level (PD-UI-09). The
  `MainActivity` RTL pin (`MainActivity.kt:346`) becomes transitional
  behavior to be replaced by locale-driven direction in the bilingual phases
  (spec §14.2) — direction support includes the shell, navigation, graphics
  mirroring and mixed-content Bidi, not text translation alone.
- The D-12 prerequisite STANDS and becomes active: string extraction
  screen-by-screen (against each screen's owning feature ViewModel and its
  GAP-21 behavioral suite) is the mandatory first step before any
  second-locale resources ship (`values-en`, `localeConfig`, per-app
  language selection).
- Scale correction for planning: the 2026-09 "~600 literals / 14 screens"
  estimate described its own tree honestly; at `a44d05a` the measured scope
  is **3,171 quoted Arabic literals across 199 main-source Kotlin files**
  (+ ~197 raw-string blocks, vs 177 resource strings and 156 stringResource
  call sites in 8 closure-era files) — the inventory, method and per-wave
  extraction plan are in `docs/phase-0/BILINGUAL-READINESS-AUDIT.md`.
- Phase 0 itself performs NO extraction and adds NO English resources (the
  execution order's change boundary); the strings.xml header comment stating
  "no second language" was updated in the same phase (comment only).

The original decision text above is preserved verbatim as history: it
governs the 2026-09 state it described, not the current direction.

---

## D-11 — Terminal-event topology: a non-fatal provider error is NOT terminal; the loop's Completed is honest about DEGRADED completion, not about success

**Decision (2026-09, ADR-6 slice 6 — the "Decision slice" verdict the
slice-2 findings deferred to):** the execution kernel's terminal-event
topology stays AS IS. When a provider error is NON-FATAL at the step level
(within the task's retry budget / degradation policy), the closed loop
counts it and CONTINUES; the run eventually terminates with
`ExecutionEvent.Completed` carrying whatever accumulated output exists —
the Arabic fallback «اكتملت معالجة المهمة.» when nothing accumulated. The
transcript therefore shows an Error entry followed by a Completed entry,
which the Studio renders as two turns.

**Why not "fix" it now (the honest scope call):**
- The two events describe two DIFFERENT truths, not a contradiction: the
  step failed (Error), and the run ended (Completed — possibly degraded).
  `ExecutionEvent.Completed` already carries `isDegraded` +
  `degradedReason`; the semantics are "the loop finished", not "every step
  succeeded".
- Making a provider error TERMINATE the loop would change retry/degradation
  semantics (ADR-4 territory — the governed execution contract), a product
  behavior change with its own blast radius (idempotency ledger, resumable
  state, task persistence) — not a UI-redesign matter. The ADR-6 track's
  own rule is verbatim moves + display-honesty repairs only.
- The user-facing lie, if any, is in how the STUDIO RENDERS the pair, not
  in the kernel's emissions.

**Reopen when:** the Studio transcript rendering is redesigned to merge a
non-fatal Error + subsequent degraded Completed into ONE turn (a display
change owned by the Studio feature), OR a product decision makes provider
errors terminal (an execution-contract change owned by ADR-4). Until then
this topology is contractual.

**RESOLVED (2026-09, frontier chat upgrade):** the reopen condition fired —
the Studio transcript merge landed. A non-approval provider Error is now
RECORDED (banner feedback immediate) and rendered ONCE, folded into the
run's terminal Completed: ONE timeline entry, ONE durable turn (the merge
is durable-level BY DESIGN — the timeline is rebuilt from durable turns on
session reopen, so a display-only merge would resurrect the double entry).
The merged turn keeps the provider's own failure message (the kernel's
generic fallback never masks a real error) and renders the honest pill
«اكتمل جزئياً بعد خطأ» when the Completed carried isDegraded. The
finally-guard preserves durability (a kernel death before any terminal
event still lands the failed turn). The kernel's event topology stays
EXACTLY as this decision ruled — the change is wholly in the Studio
display layer, per the reopen clause's own ownership boundary.

---

## D-12 — i18n at UI-redesign track closure: Arabic-only stands; string extraction is the PREREQUISITE for any language expansion (GAP-20 / ADR-6 slice 8)

**Decision (2026-09, ADR-6 slice 8 — the track-closure verdict the
next-slices table deferred to):** the product stays **Arabic-only with
inline literals** — D-1's substance is unchanged and now CONFIRMED as the
deliberate end-state of the seven-slice UI-redesign track, not a temporary
stopgap. The track deliberately introduced **zero** `stringResource()`
migration: no NEW screens were created (every slice re-architected an
EXISTING screen onto its feature ViewModel), and D-1's "new screens adopt
resources from day one" clause was therefore never triggered. Mixing a
~600-literal resource extraction into slices whose own rule was
verbatim-move-plus-display-honesty-repairs-only would have been exactly the
churn-without-user-value D-1 predicted, with real regression risk on every
redesigned surface.

**The standing rule going forward:** any language expansion — a second
locale, per-app language selection, unpinning RTL — REQUIRES the string
extraction as a PREREQUISITE, done screen-by-screen. The track made that
migration tractable: every screen now has exactly ONE owning feature
ViewModel whose GAP-21 behavioral suite pins its behavior, so a
screen-scoped extraction can be verified per screen instead of as one
unverifiable global churn.

**Reopen when:** a concrete second-language requirement exists; or the
D-11 Studio-transcript redesign lands and touches the remaining inline
literals anyway.

**RESOLVED — reopen condition fired (2026-12-06, Phase 0 / UI-UX spec v1.1
adoption):** "a concrete second-language requirement exists" — it now does:
the product owner adopted the UI/UX spec v1.1 (PD-UI-08/09/10: Arabic +
English; RTL for Arabic and LTR for English at the app level, synchronized
with the language; system-follow or manual selection with the priority and
persistence behavior to be pinned before implementation — open decision
OD-05/PD-UI-10). This decision's standing rule is UNCHANGED and now ACTIVE:

- String extraction remains the PREREQUISITE for any language expansion,
  done screen-by-screen against each screen's owning feature ViewModel and
  its GAP-21 behavioral suite (the per-screen verification unit — the
  tractability this decision predicted is what makes the now-5x-larger
  scope manageable).
- Measured scope at `a44d05a`: 3,171 inline Arabic literals in 199
  main-source Kotlin files + ~197 raw-string blocks (method + per-file
  counts: `docs/phase-0/BILINGUAL-READINESS-AUDIT.md`); the extraction
  waves, ordering proposal and per-screen definition-of-done are defined
  there for the owner's adoption.
- The expansion covered by this reopen INCLUDES layout direction (logical
  properties audit, bars/drawers mirroring, directional icons, mixed Bidi
  content isolation) — not text translation alone (spec §14.2, §19).
- Phase 0 performed NO extraction and created NO English resources; the
  language-selection mechanism (OD-05) and number/date/currency formats
  (OD-06/PD-UI-11) must be pinned before the first extraction wave starts.

---

## D-13 — the app shell keeps NO writerless display state: UiState.isDegraded / degradedReason / diagnosticBanner REMOVED (GAP-23 family / ADR-6 slice 8)

**Decision (2026-09, ADR-6 slice 8 — the latent-shell-mirror verdict the
slice-7 delivery deferred to):** the three shell fields are DELETED, not
wired. `isDegraded` / `degradedReason` had NO WRITER since the slice-2
extraction (their only reader styled a banner leg that was permanently
false), and `diagnosticBanner` itself had NO WRITER either — the shell's
banner block in MainAppScreen could never render anything, and its dismiss
function dismissed a channel nobody wrote.

**Why delete rather than write them:** there is NO honest shell-scope
degradation source. The shell owns the bootstrap gate (which has its own
explicit full-screen failure surface) and display mirrors; real
degradation display already lives in the features that own real sources —
the Studio feature's execution-degradation banner, the workflow report's
DEGRADED outcome row, and the durable execution rows. Fabricating a
shell-level writer (e.g. OR-ing feature degradations into the shell) would
re-introduce exactly the shared-mutable-state coupling the seven slices
removed, to style a banner that today renders nothing.

**Reopen when:** a genuinely shell-scoped diagnostic gains a real source
(e.g. a global resource-pressure or connectivity authority) — then it gets
a REAL channel with a REAL writer, never a writerless hook resurrected from
version control.

---

## D-2 — Audit truth: two tables, two documented mandates, ONE unified reader (GAP-24 / ADR-8 option ج)

**Decision (2026-09):** keep BOTH audit tables with EXPLICIT, distinct
roles, and read them through ONE unified reader so the observatory sees
a single audit truth:

- `audit_trail` — **runtime governance/security decisions** (admission
  verdicts, permission grants/revokes, budget-gate denials, bootstrap
  degradation). Written via `TelemetryPort.recordAudit`; severity/decision
  model (INFO/WARN/ERROR/CRITICAL + ALLOW/DENY/...).
- `audit_events` (REPAIR ORDER §30) — **user/project lifecycle & portability
  actions** with full who/what/when/source-scope/target-scope/policy/result
  attribution. Written via `AuditTrailService`.

The unified reader is `RoomTelemetryRepository.auditEvents(...)`
(both overloads): it `combine`s both tables' Room-invalidation flows, maps
§30 rows into the feed's severity/decision shape
(SUCCESS→INFO, DENIED/DEGRADED→WARN, FAILURE→ERROR; provenance preserved in
the `attributes["source"]` tag), and re-sorts by time. Workspace scoping
(GAP-04) applies to BOTH sources; `null` workspace stays the honest empty
feed.

**Adjacent honesty repairs shipped with this decision:**
- `recordAudit` write failures are now COUNTED and surfaced
  (`MeasurementHealth` → the Governance "صحة القياس" card) instead of a
  swallowed `-1L`.
- `SessionExportService` is now wired to `AuditTrailService` in
  `AppContainer` (its SESSION_EXPORTED events previously never landed).
- `ArtifactService` labels its events truthfully (FILE_REGISTERATED /
  FILE_READ / FILE_COPIED — previously all three were FILE_EXPORTED).

**Long-term (recorded, NOT yet decided):** ADR-8's option (أ) — unify on the
richer `audit_events` schema with a new reader — is the planned end state,
to be executed at the NEXT schema touch (it merges with the ADR-1 migration
discipline). Until then the roles above are contractual.

---

## D-3 — Vector similarity: one strict kernel; recorded exemptions and debt (GAP-28)

**Decision (2026-09):** `domain.core.memory.VectorMath` is the SINGLE
similarity kernel. The four divergent cosine copies
(RagPipelineService / RagIntelligenceService / MemoryLifecycleService /
RoomVectorStoreAdapter) now all delegate to it; its contract is
**strict**: dimension mismatch → 0 (never min-length truncation — a
truncated dot product is a fabricated score), zero-vector → 0, result
coerced to [-1, 1]. RagPipelineService's previous truncation semantics were
upgraded to the strict kernel deliberately: mismatched pairs could only
reach its cosine when the score was discarded by the `vectorCompatible`
gate anyway.

**Exemptions (deliberate, documented):**
- `CaseBase.computeCosineSimilarity` keeps its **zero-padding** variant —
  a test-pinned domain fix (FIX DOM-P0-01) for legacy decision feature
  vectors; see its KDoc.
- The RAG pipeline's 32-dim lexical generator stays LOCAL (different
  tokenizer + dimension): persisted document chunks already carry 32-dim
  vectors from it, and changing the space would silently invalidate stored
  corpora. The memory subsystem's 128-dim lexical builder IS unified
  (`VectorMath.lexicalSparseVector`).

**Deferred debt (recorded; matters as corpora grow):**
- Vector storage is JSON text (~3-5x bloat vs BLOB). Migration to BLOB
  (+ possibly sqlite-vec) is deferred to the next schema-touching phase —
  it must ride an ADR-1-disciplined migration, not a drive-by.
- Vector decode failure policy is now uniform (skip the row, count it,
  log it) across KnowledgePersistenceService, RoomVectorStoreAdapter,
  MemoryLifecycleService, and RagIntelligenceService.

---

## D-4 — Bootstrap corruption semantics: repair, not fail (GAP-25)

**Decision (2026-09):** a project `rootPath` outside the sanctioned
projects directory is REPAIRED to the canonical sandbox path, recorded via
the bootstrap repair note (`repaired_corrupt_root_path`) and surfaced as a
bootstrap degradation — it is NOT a fatal startup failure. The
never-emitted `PROJECT_CORRUPT` failure constant was removed (declaring a
failure state that never fires is the dishonesty, not the repair).

**Reopen when:** a corruption class is discovered that CANNOT be repaired
safely — then add a real failure state that the startup gate renders.

---

## D-5 — Capability declarations: provisional until verified (GAP-25)

**Decision (2026-09):** the connect-wizard and bootstrap LLM offerings
declare REASONING + STREAMING as **UNVERIFIED defaults**. Their comments
now say so explicitly: the wizard's validation proves endpoint
reachability + auth (GET /models) only; it never probes streaming (SSE) or
reasoning behavior. The discovery path (DiscoveryAdapterFactory) already
declares only verified capabilities. The unverified defaults are KEPT
because decision-engine contracts filter offerings by these capabilities —
removing them would starve those contracts today. Real capability
verification (probe-based) belongs to the ADR-6 redesign track.

---

## D-6 — i18n-adjacent: build inputs (GAP-26, closed)

`.env.example` no longer carries any API-key placeholder: its only content
is the explanatory comment from Phase 1 (GAP-08/ADR-7 deleted the dead
GEMINI plumbing; no BuildConfig field is generated from it). Re-add a real
key only when a live consumer is wired.

---

## D-7 — Retrieval authority is ONE pipeline (RagIntelligenceService deleted)

**Decision (2026-09, ADR-4/ADR-7):** `RagIntelligenceService` and its
`domain.core.rag.intelligence` models are DELETED. The service was
production-dead its whole life (tested-only, zero production callers)
while the LIVE pipeline (`RagPipelineService`) already ships hybrid
retrieval — semantic 0.6 + lexical F1 0.4 + contains-boost rerank +
bounded scan — under the gap-closed guards (scope-mode isolation,
embedding-compatibility boundary, Arabic normalization, per-chunk
retrievalMode). Its v2 delta (BM25/RRF/heuristic rerank) was marginal and
never justified a SECOND retrieval authority — the exact DUPLICATED
AUTHORITY pattern this closure eliminates. The retired `@Deprecated`
message on `retrieveRelevantContext(query, topK, maxTokenBudget)` no
longer claims a "budget authority moved to RagIntelligenceService" that
never existed: the pipeline owns its bounded scan/assembly budget.

**Reopen when:** agentic retrieval (ADR-4 medium-term — passing retrieval
tools to the model in AGENT modes) lands on the redesign track; it extends
the ONE pipeline, it does not resurrect the deleted layer.

---

## D-8 — Scope resolution authority: ScopeRules + pinned ExecutionScope

**Decision (2026-09, ADR-7):** `ContextResolverService` is DELETED. It was
wired with ZERO callers (main and test), its "ONE service… every service"
KDoc was contradicted by the 8+ production sites that read
`ExecutionScope` inline, and its injected `AppDatabase` was never used.
The canonical scope authority remains the pinned
`ExecutionScope` (workspace + sandbox project bound at execution launch)
plus `ScopeRules`; every service resolves scope from the coroutine context
— there is no second resolver to drift from it.

**Reopen when:** a real multi-source scope-resolution need appears (e.g.
flow-restore of an interrupted execution's scope) — extend
`ExecutionScope`/`ScopeRules`, do not re-introduce a parallel resolver.

---

## D-9 — Memory lifecycle surface = what production calls

**Decision (2026-09, ADR-7):** `rank` / `forget` / `storeScoped` /
`retrieveScoped` are DELETED from `MemoryLifecyclePort` (and
`MemoryLifecycleService`), together with `ForgettingPolicy`,
`RankedMemoryRecord`, the MemoryDao methods that served ONLY them
(getMemoriesBelowDecay, deleteArchivedOlderThan, activeCountGlobal,
leastRecentlyUsedGlobal, getActiveForWorkspaceAndAgentAndTypes,
getMemoryById), and the service's never-read `memoryRepository` +
`embeddingProvider` constructor params. All four APIs had ZERO production
callers since inception; `rank` was reachable only from the uncalled
`retrieveScoped` and carried an N+1 (one getMemoryById round-trip per
memory); `forget`'s semantics overlap the production-called `applyDecay` +
`consolidate`. The production surface is exactly what production calls:
decay + consolidate (bootstrap) and namespaces (AgentLifecycleService).

**Reopen when:** a real ranking consumer appears (e.g. the memory screen
sorting by final rank) — re-derive it from the LIVE retrieval scores
(`RoomVectorStoreAdapter`), not from a second N+1 path.

---

## D-10 — WorkspaceContextEngine deleted; resource_edges schema stays until ADR-1

**Decision (2026-09, ADR-7):** `WorkspaceContextEngine`, its
`domain.core.workspace.context` models (events, snapshot, suggestions,
signals — zero importers after the engine's deletion) are DELETED. Every
input path was dead (`registerResource`/`registerDependency`/
`recordExecutionActivity` had zero callers) so `resource_edges` was never
written, its events had zero collectors, and the only production-read
surface — the suggestions flow feeding a dashboard stat + a feed filter +
their cards — was permanently EMPTY: a fabricated-zero capability, removed
with the engine (feed filter/cards + the dashboard stat now show real
rows only). The `resource_edges` TABLE/DAO/entity stay schema-registered
(NO v18 touch in this phase — schema changes are frozen to ADR-1); they
are droppable at the next ADR-1 schema change.

**Reopen when:** the redesign track actually builds a live resource-graph
surface — then wire a REAL input path first (writers before readers), or
drop the table at the next ADR-1 schema touch.
