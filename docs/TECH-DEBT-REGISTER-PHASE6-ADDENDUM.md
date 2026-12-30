# TECH-DEBT-REGISTER — PHASE 6 ADDENDUM (2026-12-30)

Mechanism: the same as the Phase-5 addendum. The main register is NOT
rewritten (old debts keep their IDs/reasons per the Phase-6 contract §14).
This addendum records (a) closures the Phase-6 work actually discharged,
(b) new debts the phase introduced or surfaced — each with a real closure
path, never auto-expanded scope.

## 1. Closures discharged by Phase 6

### TD-P5-04 — Full local G1 matrix not evidenced — **CLOSED (2026-12-30)**
- The finding (Phase 5): only one `testDebugUnitTest` execution was
  evidenced; `compileDebugKotlin`, `assembleDebug`,
  `compileDebugAndroidTestKotlin`, and the Release Bundle were not.
- Phase 6 evidence (final tree, docs/completed/phase-6/
  PHASE-6-P6-5-VISUAL-AND-BEHAVIORAL-CLOSURE.md §1): **all five** gates ran
  with recorded commands and results — compileDebugKotlin
  (BUILD SUCCESSFUL), testDebugUnitTest (**2135 tests, 0 failures, 0
  errors, 0 skipped**, TZ=UTC), compileDebugAndroidTestKotlin (BUILD
  SUCCESSFUL), assembleDebug (BUILD SUCCESSFUL, app-debug.apk),
  bundleRelease (BUILD SUCCESSFUL, app-release.aab — constrained
  one-worker invocation documented for the 8GB host under co-tenant
  memory pressure).
- Verification runs exist for each command; nothing was silently skipped
  or filtered.

### TD-P5-05 — Clean-clone `git am` rehearsal not completed — **CLOSED (2026-12-30)**
- The finding (Phase 5): the environment could not resolve github.com, so
  the patch could not be applied with `git am` to a clean clone.
- Phase 6 rehearsal (performed and recorded): a clean clone of
  `f2f1b284b6d3cfae16c4770aa9240566af037eed` (the branch's base) received
  the full `git format-patch` series via `git am` — applied cleanly, then:
  - **Tree identity:** the applied clone's tree `bbb13c03fe…` is
    byte-identical to the branch HEAD's tree (`git rev-parse HEAD^{tree}`).
  - **Fresh-tree build:** on the clone — `:app:compileDebugKotlin`
    rc=0 (BUILD SUCCESSFUL), then `:app:testDebugUnitTest` rc=0 —
    **2135 tests, 0 failures** (JUnit XML aggregation over the clone's own
    build/test-results).
- The rehearsal is repeatable with the commands in the P6-6 delivery
  report §"patch apply + verify".

## 2. New debts recorded by Phase 6

### TD-P6-01 — Device E2E not executed locally (IME / hardware-keyboard / TalkBack-on-device) — **OPEN / BLOCKED**
- **Finding:** `StudioKeyboardImeE2ETest` (soft-IME round trip with draft
  survival, hardware Enter = newline, unified-header/no-top-bar) and the
  existing device suites did not run in this sandbox: no `/dev/kvm`, no
  `vmx/svm` CPU flags, no emulator binary or system images — an Android
  emulator cannot execute here. The suite is
  `compileDebugAndroidTestKotlin`-verified on the exact final tree.
- **Priority:** P1 verification (the contract's §12 device/IME gates ride
  on it).
- **Closure:** push the branch (or apply the patch) and let
  `e2e-device.yml` Stage B run `connectedDebugAndroidTest`; link the run
  numbers in the P6-3 report §7. No code change expected — the suite
  compiles against the final tree and drives documented, existing seams
  (`show_ime_with_hard_keyboard`, `dumpsys input_method`,
  `uiAutomation.executeShellCommand`).

### TD-P6-02 — CI runs (`android.yml`, `e2e-device.yml`) not triggerable from the execution sandbox — **OPEN / BLOCKED**
- **Finding:** no push credentials / no `gh` CLI; the branch cannot leave
  the sandbox from here, so no Actions run exists to link. Per the
  contract, no PASS was claimed for CI — the local matrix substitutes as
  reviewable evidence, never as a CI verdict.
- **Priority:** P1 verification.
- **Closure:** the owner pushes `feat/phase-6-core-interaction-economic-workspace`
  (or applies the patch series); both workflows run on the same commits.

### TD-P6-03 — Sandbox Roborazzi render nondeterminism on pre-existing captures — **OPEN / PRE-EXISTING**
- **Finding:** in THIS sandbox, `projects(±en)`, `files(±en)`,
  `slice7(±en)/activity`, `execution_detail(±en)` and several
  `shell/*_en_ltr` captures fail verify with glyph-level pixel deltas —
  and the **identical failing set reproduces at the BASE commit**
  (control run documented in the P6-5 report §2). The committed baselines
  were recorded in CI, which stays the authority; no re-record was made
  here (it would inject sandbox noise).
- **Priority:** P3 verification.
- **Closure:** CI's `verifyRoborazziDebug` on push. If the deltas persist
  in CI, they become a real defect and get their own register entry.

### TD-P6-04 — `Phase3FormatTest` cached-formatter order dependence under non-UTC zones — **OPEN / PRE-EXISTING (now control-proven)**
- **Finding:** the suite pins the JVM zone UTC in `@BeforeClass`, but a
  cached formatter makes three cases order-dependent when the default zone
  is non-UTC at class start (the sandbox runs Asia/Hong_Kong: +8h deltas).
  Phase 6 added the missing control: the identical 3 failures reproduce at
  the BASE commit under HKT and pass under `TZ=UTC` — no timezone code was
  touched by this phase. The documented gate environment (`TZ=UTC`, the
  CI-equal zone) runs the matrix green.
- **Priority:** P3 test hygiene.
- **Closure:** pin the formatter's zone per call (or clear the cache in
  the pin/restore), making the suite zone-independent in any order.

## 3. Untouched, per the contract's non-expansion rule

All other open items in `docs/TECH-DEBT-REGISTER.md` and the Phase-5
addendum (D-RCTE-*, D-FIW-*, TD-P4-*, TD-P5-01/02/03) are unchanged by
Phase 6: their scope, IDs, reasons, and closure criteria stand exactly as
recorded. Phase 6 neither expanded nor waived them.

## 4. Documented product decisions (NOT debts)

- The FOCUS header's ONE deferred affordance is the sessions-browse icon
  (`btn_open_sessions`): it returns when the mode lifts; the sessions list
  is a pane at medium+ widths and new-session stays one tap away. This is
  the §5.3 collapse contract, recorded in code comments and the P6-3
  report — a decision with its rationale, not an unfinished feature.
