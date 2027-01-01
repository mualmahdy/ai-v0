# AI-V0 — Project State

**Updated:** 2027-01-01  
**Repository:** `mualmahdy/ai-v0`  
**State:** Phase 5 owner-accepted for closure; deferred debt carried forward. Agent Sandbox contract AI-V0-SEC-SBX-02 completed on `fix/agent-sandbox-2` (path A); path B NOT ADOPTED — see below.

## Closed phase
- **Phase:** 5 — Core Workspace Experience.
- **Features:** P5-F1 Projects Lifecycle; P5-F2 Session Affiliation & Filters; P5-F3 Project Artifacts Browser; P5-F4 Workspace Switch Clarity & Rename.
- **Branch:** `feat/phase-5-core-workspace-experience`.
- **Base:** `main@97f7a7fbf6fe5aabdc26b57b28b03608b37e4c3a`.
- **Implementation head tested by final CI:** `68dc4e2cd6ae47e7d0cec108344f8898eb9d5a0e`.
- **PR:** https://github.com/mualmahdy/ai-v0/pull/13
- **Owner decision:** Close Phase 5 and proceed; do not reopen its scope automatically. Carry open debt forward.

## Verification
| Gate | Status | Evidence |
|---|---|---|
| Android CI | PASS | https://github.com/mualmahdy/ai-v0/actions/runs/52516528914 |
| Device E2E + Process Death | PASS | https://github.com/mualmahdy/ai-v0/actions/runs/52516528791 |
| First Process Death run | PASS | https://github.com/mualmahdy/ai-v0/actions/runs/52422490119 |
| Full local G1 matrix | PARTIAL / UNVERIFIED | One recorded unit run: 2112 passed, 0 failed, 0 skipped; remaining local commands not evidenced |
| Local emulator G2 | BLOCKED — NON-GATING | Local environment limitation; CI device emulator passed |
| Clean-clone `git am` | UNVERIFIED | DNS resolution to github.com failed |

## Open debt
TD-P4-01, TD-P4-03, TD-P4-04, TD-P4-05, TD-P5-01, TD-P5-02, TD-P5-03, TD-P5-04, TD-P5-05.

**Closed:** TD-P4-02 (two real Process Death CI passes; local run not required by OD-P5-11); TD-P4-06 (E2E scope comment corrected).

## Handoff rules
1. Start the next phase from the post-merge `main` head on a new branch.
2. Do not automatically pull the deferred debt into the next phase; require an owner-approved scope.
3. Never turn UNVERIFIED or BLOCKED into PASS.
4. Do not claim a production Sandbox, `run_code` or `run_tests` without a real isolated runner.

## Agent Sandbox (AI-V0-SEC-SBX-02) — 2027-01-01
- **Branch:** `fix/agent-sandbox-2`, base `a942aa6680efc0461b1d9ae04296472a617a4999`.
- **Report:** `docs/active/AGENT-SANDBOX-COMPLETION.md` (clause-by-clause status).
- **Path A:** implemented; Kotlin unit 2203/2203 (1 skipped: live runner), Python runner 24 passed / 2 skipped (cgroup unavailable locally), debug APK + release AAB built, lint 11 pre-existing errors / 0 new.
- **Path B:** NOT ADOPTED (no unprivileged Android mechanism enforces network or process-tree resource limits); PoC instrumentation written and compiled, NOT VERIFIED (no emulator/device).
- **Not verified here:** CI on the final commit (workflow added, not run), cgroup-backed limits, live client↔runner test, instrumentation, TLS pinning against a real HTTPS runner.
