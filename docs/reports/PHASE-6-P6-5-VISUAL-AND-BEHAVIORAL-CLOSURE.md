# PHASE 6 — P6-5: VISUAL & BEHAVIORAL CLOSURE

Gate: P6-5 of the ratified contract (§12 evidence matrix / §13 defect
discipline / §14 debt registers).
Status: **DONE for every locally executable item; BLOCKED/UNVERIFIED items
are explicitly classified below with reasons and impact.**

## 1. The full local G1 matrix (final tree, before commit)

Environment: sandbox JDK 21 + Android SDK (work/env), Gradle 9.3.1,
`TZ=UTC` (the documented reference zone — the sandbox's wall zone is
Asia/Hong_Kong; see §4), Maven-Central mirror init script, one task per
`--no-daemon` invocation.

| Gate | Command | Result |
|---|---|---|
| Compile (debug) | `./gradlew :app:compileDebugKotlin` | **BUILD SUCCESSFUL** |
| Full unit matrix | `./gradlew :app:testDebugUnitTest` | **BUILD SUCCESSFUL — 2135 tests, 0 failures, 0 errors, 0 skipped** (JUnit XML aggregation across all suites) |
| Instrumentation compile | `./gradlew :app:compileDebugAndroidTestKotlin` | **BUILD SUCCESSFUL** |
| Debug APK | `./gradlew :app:assembleDebug` | **BUILD SUCCESSFUL** (app-debug.apk) |
| Release bundle | `./gradlew :app:bundleRelease --max-workers=1 -Dorg.gradle.jvmargs=-Xmx1536m` | **BUILD SUCCESSFUL** (app-release.aab; the host's concurrent memory pressure requires the constrained heap/worker invocation — documented, same task, same result) |
| Roborazzi record (Budget + closure renderers) | `./gradlew :app:recordRoborazziDebug --tests …BudgetRoborazziMatrixTest --tests …ClosureTechnicalRenderersRoborazziTest` | **BUILD SUCCESSFUL** |
| Roborazzi verify (same scope) | `./gradlew :app:verifyRoborazziDebug --tests …` | **BUILD SUCCESSFUL — 12/12** |

## 2. Roborazzi disposition (§13 discipline — each capture accounted)

- **Re-recorded (intended product change):** `budget/budget_loaded.png`,
  `budget_en/budget_loaded.png` — the Budget screen is the re-designed
  five-tab Economic Control Center; AR+EN re-recorded and verify-PASS.
- **Recorded then verified (default-path baselines):**
  `ClosureTechnicalRenderersRoborazziTest`'s 10 captures — this suite
  captures to build-outputs paths (never-committed originals); the
  established fresh-sandbox contract is record-then-verify, done: 10/10.
- **NOT re-recorded — pre-existing environment nondeterminism, proven at
  base:** `projects(±en)/projects_loaded`, `files(±en)/files_loaded`,
  `slice7(±en)/activity_loaded`, `execution_detail(±en)`, and several
  `shell/*_en_ltr` captures failed verify **at the base commit too**
  (control run: stash → verify → unstash; identical failing set modulo
  run-to-run flapping). Pixel-diff analysis shows tiny glyph-level deltas
  (e.g. activity: a single 385×22px text strip; shell-side: a 6×8px dot)
  characteristic of font-raster nondeterminism in this sandbox, not UI
  change. Re-recording them here would inject sandbox-local noise INTO the
  committed baselines; CI (the environment those baselines were recorded
  in) stays the authority. Documented as an environment limitation; no
  product defect.

## 3. Workspace isolation & economic correctness proofs

- Workspace-scoped provider cost excludes other workspaces' rows and
  unattributed rows; the other workspace sees only its own
  (`BudgetDashboardServiceTest`).
- Currency separation held everywhere: dimension aggregates, provider
  units, global block (`ModelEconomicsProjectionServiceTest` +
  service tests).
- UNKNOWN/absent prices render as unknown; unpriced lines are counted in
  the global block; Local's billing class is explicit.
- FX idempotent replay + immutable rules + authority carried
  (`BudgetScreenFxManagementTest`).
- Policy immutable-version chain, rollover, workspace re-bind
  (`BudgetScreenGovernanceFlowTest`).
- No VM cross-injection (route-only seams); Studio renders the typed
  projection and links out.

## 4. Environment conditions, honestly stated

- **Sandbox timezone (Asia/Hong_Kong) vs CI (UTC):** `Phase3FormatTest`
  has a PRE-EXISTING order-dependent cached formatter under a non-UTC
  default zone (documented since an earlier phase; the recorded gate
  procedure runs the unit matrix with `TZ=UTC`). Control at base commit
  reproduces the 3 failures under HKT; the suite passes under UTC. My
  changes touch no timezone code. The full-matrix PASS is therefore
  evidenced under `TZ=UTC` (the CI-equal environment).
- **`/tmp` periodic reclamation** wiped `GRADLE_USER_HOME/init.d` twice
  mid-session (a plugin-resolution 429 workaround mirror); reinstalled
  from the persistent copy each time. Environment control only.
- **Host memory pressure:** a co-tenant process holds ~4.9GB; long-lived
  daemons were OOM-killed during R8. All heavy gates were re-run with the
  constrained one-worker invocation above — with successful, recorded
  results.

## 5. BLOCKED / UNVERIFIED classifications (contract §12: never inference
in place of evidence)

| Item | Classification | Reason | Impact / closure path |
|---|---|---|---|
| CI `android.yml` + `e2e-device.yml` runs | **BLOCKED** | No push credentials / no `gh` CLI in this sandbox; the branch cannot be pushed from here, so no Actions run exists to link | The owner pushes the branch (or applies the patch); CI runs on the same commits. All local evidence in this report is reviewable; nothing here substitutes a CI PASS |
| Device E2E incl. `StudioKeyboardImeE2ETest`, hardware keyboard matrix, TalkBack on device | **BLOCKED (UNVERIFIED on device)** | No `/dev/kvm`, no `vmx/svm`, no emulator binary or system images — an emulator cannot run in this sandbox | `e2e-device.yml` Stage B runs the suite on push; the suite is compile-VERIFIED locally; TalkBack basics are covered by semantics/content descriptions + the existing JVM accessibility pins (unchanged scope) |
| Roborazzi captures listed in §2 (third bullet) | **UNVERIFIED in this sandbox (pre-existing nondeterminism)** | Failing identically at base in this environment; CI baselines authoritative | CI verify on push |

## 6. Behavioral closure points checked in this gate

- The five-destination taxonomy, back-stack contract, and navigation
  coordinator rules: untouched (NavigationShellTest 21/21).
- No dead controls: grep over the phase diff finds no new TODO/FIXME/
  unimplemented markers (the only "placeholder" hits are Material3's
  `placeholder` hint parameter — a real, implemented hint slot — and the
  date-format hint string).
- RTL/LTR: AR-first resources + EN parity audited; More composes under
  RTL in its suite; Budget captures AR+EN.
- Light/dark: palette usage is MaterialTheme-derived only (no hard-coded
  colors in the new components — the earlier syntax-highlighting
  invariant, spot-checked in review).
- 320dp short-height reality: the one-column More composition pin, the
  FOCUS-mode 320dp header row, and the 420dp chat-minimum boundary tests
  all execute in the JVM matrix.
