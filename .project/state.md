# AI-V0 — Project State

**Updated:** 2027-01-02  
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

## Agent Sandbox remediation (AI-V0-SEC-SBX-02) — 2027-01-02 (second round)
- **Base:** remote head `fix/agent-sandbox-2@77ee49e99e7268aa00bcff1ff7a449d60d1ec757` (PR #17); delivered as ONE commit on top of it, patch `ai-v0-agent-sandbox-remediation.patch` + `.sha256`. `main` untouched; no commit rewritten or deleted.
- **Branch state found:** the remote was pushed piecemeal and lacked the run-card UI commit; its `tools/sandbox-runner/test_server.py` was damaged in transit (not importable), which made the old CI Python job a false green. The patch carries the correct file.
- **Implemented and locally verified:** fail-closed cgroup v2 setup before any `Popen` (refusal paths 7/7), per-architecture seccomp tables from Linux v6.6 (8/8), independent self-test verdicts (5/5), per-run enforcement evidence (6/6) reaching the client and the run card (Kotlin sandbox suites 93: 86 pass, 7 live tests skipped, 0 fail); full unit suite 2221: 2212 pass, 7 skipped, 2 load-timing failures that pass alone.
- **NOT VERIFIED (environment/CI):** cgroup-backed limits on a delegating kernel (host is cgroup v1; a user-namespace cgroup2 mount is refused), live runner + TLS/SPKI (runner refuses to start without cgroup here), the new CI workflow (GitHub App lacks the `workflows` permission), and the Path B PoC on the emulator (last CI run FAILED in 5 tests; the repaired harness compiled but was not run — the push of the fix was not confirmed).
- **Path B:** NOT ADOPTED. **Closure verdict:** REJECTED for missing proof of mandatory requirements (no known code defect); it lifts once the patch is applied and CI runs on the resulting commit.
