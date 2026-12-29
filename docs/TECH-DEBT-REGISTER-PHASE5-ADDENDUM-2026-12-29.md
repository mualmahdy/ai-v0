# Phase 5 Technical Debt Addendum

**Date:** 2026-12-29  
**Reviewed branch:** `feat/phase-5-core-workspace-experience`  
**Implementation head:** `68dc4e2cd6ae47e7d0cec108344f8898eb9d5a0e`  
**Base:** `97f7a7fbf6fe5aabdc26b57b28b03608b37e4c3a`

This addendum supplements `docs/TECH-DEBT-REGISTER.md`. It records the findings from the final Phase 5 review and the owner-directed handoff decision.

## Closed items

### TD-P4-02 — Process Death evidence gap — **CLOSED**

OD-P5-11 makes local emulator execution non-gating. Both required real Process Death executions passed on CI:
- 5B-0: https://github.com/mualmahdy/ai-v0/actions/runs/52422490119
- 5B-5: https://github.com/mualmahdy/ai-v0/actions/runs/52516528791

The second run tested `68dc4e2cd6ae47e7d0cec108344f8898eb9d5a0e` and performed the real process-death gate followed by the full instrumentation suite. No local Process Death PASS is claimed.

### TD-P4-06 — E2E workflow scope comment — **FIXED**

The outdated scope comment in `.github/workflows/e2e-device.yml` was corrected to describe the actual test suite and Process Death stage.

## New deferred items

### TD-P5-01 — Owning-project confirmation is not surfaced from Artifacts — **OPEN**
- **Finding:** `ArtifactsScreen` invokes `ProjectsViewModel.openProject(projectId)`. When unsaved work exists, `pendingProjectSwitch` is populated, but the confirmation dialog is rendered only inside `ProjectsScreen`. While the user remains on the Artifacts route, the dialog is not visible.
- **Impact:** The "Switch to owning project" action can appear to do nothing when confirmation is required. This is a route/UI integration defect; no authorization bypass was found.
- **Relevant files:** `ArtifactsScreen.kt`, `MainAppScreen.kt`, `ProjectsScreen.kt`, `ProjectsViewModel.kt`.
- **Priority:** P1 UX/workflow.
- **Closure:** Lift the confirmation dialog to a shared shell level (or equivalent globally rendered owner) and add a UI test initiated from Artifacts with an unsaved draft, covering Confirm and Cancel.

### TD-P5-02 — Possible stale lifecycle snapshot response race — **OPEN / NOT REPRODUCED**
- **Finding:** `loadLifecycleSnapshot(state)` launches independent requests without a per-section generation token or guaranteed cancellation of an earlier request. An older request may finish later and overwrite a more recent snapshot for the same workspace.
- **Confidence:** Inferred from request structure; not reproduced in the review. Do not label as a proven production failure until reproduced.
- **Relevant file:** `ProjectsViewModel.kt`.
- **Priority:** P2 correctness/concurrency.
- **Closure:** Add request sequencing/cancellation and a deterministic test that returns responses out of order, proving only the newest snapshot is applied.

### TD-P5-03 — Rename draft vs UnsavedWork guard mismatch — **OPEN / CONTRACT RECONCILIATION**
- **Finding:** The contract includes unfinished dialog inputs/actions in the unsaved-work boundary, while `UnsavedWork` currently models composer draft, attachment drafts, attachment import in progress and artifact-canvas edits; it does not explicitly model the rename draft.
- **Confidence:** The representation mismatch is visible. The review did not prove that a Workspace switch can be initiated concurrently while the Rename dialog is open in the current route flow.
- **Relevant files:** `ContextSwitchGuard.kt`, `MainActivity.kt`, `SettingsViewModel.kt`, `RenameWorkspaceDraft.kt`.
- **Priority:** P2 data-loss prevention.
- **Closure:** Either prove with UI tests that every Workspace-switch entry point is blocked/confirmed while a rename draft exists, or include the rename draft in the guard and test preserve/cancel/switch behavior.

### TD-P5-04 — Full local G1 matrix not evidenced — **OPEN / VERIFICATION**
- **Finding:** One recorded `:app:testDebugUnitTest` execution reports 2112 tests, 0 failures and 0 skipped. The complete local G1 matrix was not evidenced on final implementation HEAD: `compileDebugKotlin`, `assembleDebug`, `compileDebugAndroidTestKotlin`, and Release Bundle where applicable.
- **Priority:** P2 verification.
- **Closure:** Execute the full local command matrix on a clean checkout of the accepted code head; preserve raw output and exit status for each command; verify that no tests were silently skipped or filtered.

### TD-P5-05 — Clean-clone `git am` rehearsal not completed — **OPEN / DELIVERY**
- **Finding:** The execution environment could not resolve `github.com`, so the patch could not be applied with `git am` to a clean clone. GitHub PR mergeability is not equivalent to this local rehearsal.
- **Priority:** P2 delivery integrity.
- **Closure:** Download https://github.com/mualmahdy/ai-v0/pull/13.patch, apply it with `git am` to a clean clone starting at `97f7a7fbf6fe5aabdc26b57b28b03608b37e4c3a`, and verify the resulting tree and required validation gates.

## Owner handoff

The owner has accepted Phase 5 closure and transition to the next phase while carrying the open items above. This changes phase disposition only; it does not mark the open items fixed or waive their closure criteria.
