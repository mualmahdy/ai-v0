# PHASE 6 — P6-3: STUDIO FOCUS & IME (Unified Header + Keyboard Behavior)

Gate: P6-3 of the ratified contract (§4.B / §4.E).
Status: **DONE — JVM-verified locally; DEVICE execution BLOCKED in this
sandbox (documented with the exact reasons and the compile-level evidence);
CI device workflow will run the suite on push.**

## 1. What the contract demanded

- **P6-R03 (closed):** ONE header for the studio — the workspace switcher,
  session identity and actions live in it; the shell's own top bar is NOT
  composed on the studio route (no two stacked bars).
- **§5.3:** a unified header that does not lose Workspace/Project/Session
  identity; a **Compact Focus Mode** when the IME opens or height is short;
  the conversation stays primary under space pressure.
- **§4.B/§5.7:** keep the chat width bounds and pane priorities
  (`CHAT_MIN_WIDTH_DP = 420dp`, boundary-tested); Enter = newline,
  Ctrl+Enter = send, Escape = stop/clear (the accepted split — never an
  accidental send); the composer is never hidden by the IME; no draft,
  session, or execution-scope loss.
- **P6-R07 (reconciled):** do NOT flip `adjustNothing`/`adjustResize` by
  guessing — inspect and document with evidence.

## 2. The unified header

- `StudioShellContext` (value+lambda — **no shared VM state**): the shell
  facts (workspace name/id, project name, all-workspaces list, live LLM /
  resource counts, drawer/panel recalls, and the actions). Built once in
  `MainAppScreen` where the shell facts live; consumed by `ChatHeader`.
- `WorkspaceSwitcherMenu` — the ONE switcher component (tags
  `workspace_switcher` / `workspace_option_$id`), hosted by the shell top
  bar on every other route and by the studio header on the studio route
  (compact anchor).
- `MainAppScreen`: the shell top bar is skipped when
  `currentRoute == WorkspaceRoutes.STUDIO` — P6-R03's closure.
- Row 1 (identity): switcher + breadcrumb (project › session title) +
  execution indicator (FOCUS) + session actions. Row 2 (FULL): context chip,
  policy chip, live status line, app-settings gear (`btn_open_settings`).
- FOCUS mode: one line — ellipsized breadcrumb, execution indicator,
  context icon (`btn_focus_context`), policy icon (`btn_focus_policy`),
  **the settings gear keeps its journey-stable tag `btn_open_settings`**
  (P6-D03 — see §6), new-session. The sessions-browse icon is the ONE
  deferred affordance in the collapsed line (documented; it returns when
  the mode lifts; the sessions list is a pane at medium+ widths and
  new-session stays one tap away).
- Degraded composition (`shell == null` — previews/unit compositions):
  the identity-only line renders honestly, no fabricated workspace list.

The mode resolver is the PURE `ChatAdaptiveLayout.studioHeaderModeFor(
imeBottomPx, chatColumnHeightDp)` — FOCUS when the real IME inset is > 0 or
the measured chat column is short (<480dp: FULL header ≈88dp + composer ≥56dp
leaves ≥~250dp of usable timeline). It only READS the inset; it never
consumes it (§8.2).

## 3. Geometry restoration — P6-D01 (P1)

`CHAT_MIN_WIDTH_DP = 420` is restored in `ChatCapabilities` and now
**boundary-tested** (`ChatCapabilityPolicyTest`): 639dp fails the 220+420
guarantee, 640dp is the exact passing boundary (220 pane + 420 chat), the
proportional clamp holds, and the constant is pinned by name.
`ChatInputAcceptanceTest`'s MEDIUM/EXPANDED qualifier widths were adjusted
to the honest class boundaries (w800dp/w1120dp) so the guard runs inside
its class, not on the boundary.

## 4. IME chain (P6-R07 — evidence, not guessing)

The window declares `adjustNothing` — the **engineered** state (manifest
comment; on API 35+ it is the forced behavior and a no-op declaration; on
API 24–34 it removes the window-resize contributor). The composer owns the
**single** `imePadding()` of the studio; the scaffold insets are zeroed;
the bottom NavigationBar's IME swap is the pure animated-inset gate
(`shouldShowBottomNavigationBar`, own 9-case unit suite) — all preserved
verbatim from the accepted closure state. The stale `adjustResize` line in
`docs/CHAT-FINAL-CLOSURE.md` §11 is corrected by a dated reconciliation
blockquote pointing at the manifest's full IME comment (no doc silence).

New in this phase (P6-3 scope): the composer's soft-IME **action key is
wired to send** — `imeAction = ImeAction.Send` +
`KeyboardActions(onSend = { if (value.isNotBlank() && !isExecuting) onSend() })`
(the same guard the send button applies). The hardware split is untouched:
Enter inserts a newline; Ctrl+Enter sends (`isCtrlPressed` handling
preserved verbatim); Escape stops/clears while executing.

## 5. Evidence (JVM channel — local runs)

| Item | Command | Result |
|---|---|---|
| Resolver + 420 boundaries | `ChatCapabilityPolicyTest` | PASS (639/640 boundary, clamp, 420 pin, 4 header-mode cases incl. hardware-keyboard ⇒ FULL) |
| Composer acceptance | `ChatInputAcceptanceTest` | PASS |
| Studio→settings journey (IME open at 320dp) | `ReverseLegTranscriptDiagnosticsTest` | PASS (after P6-D03's fix) |
| Language framework path | `LanguageSwitchFrameworkPathTest` | PASS (3/3) |
| Full suite | `:app:testDebugUnitTest` (TZ=UTC) | **2135/0 failures** |

## 6. Defect found and closed inside this gate — P6-D03 (P1)

**Repro:** after any composer interaction (IME up) at 320dp,
`ReverseLegTranscriptDiagnosticsTest` timed out waiting for
`screen_settings`: the FOCUS header had re-tagged the settings action
(`btn_focus_policy`) and dropped `btn_open_settings`, and the over-
constrained 320dp line deferred the gear.
**Root cause:** my FOCUS composition broke the journey-stable
studio→settings contract the device/JVM suites drive (LanguageSwitchDevice/
FrameworkPath, NavigationModes*, ReverseLeg) — the action existed but under
a different identity.
**Fix:** the gear is composed in BOTH modes with the one tag
`btn_open_settings` (route push via `shell.onOpenSettings`); the Tune
policy-SHEET icon keeps `btn_focus_policy`; the workspace name's ellipsis
budget tightens to 56dp in FOCUS so the one-line header keeps every action
icon on-screen at 320dp; the sessions-browse icon is documented as the one
deferred affordance.
**Regression proof:** ReverseLeg green (journey: IME open → gear click →
settings route), LanguageSwitchFrameworkPath green.

## 7. Device channel — honest classification

`StudioKeyboardImeE2ETest` (androidTest) — 3 tests: soft-IME round trip
(draft survival via `SemanticsProperties.EditableText`, composer stays
composed, `show_ime_with_hard_keyboard` CI seam), hardware Enter = newline,
unified header present + `main_top_bar` absent on studio.

- `:app:compileDebugAndroidTestKotlin` — **BUILD SUCCESSFUL** (the suite
  compiles against the real app; shell access uses the family's established
  `uiAutomation.executeShellCommand` helper — the initial draft used
  `uiautomator`, which is not on the androidTest classpath, and was
  rewritten; engineering note, no behavior change).
- Execution in this sandbox: **BLOCKED** — no `/dev/kvm`, no `vmx/svm` CPU
  flags, no emulator binary or system images installed. An Android emulator
  cannot run here; this is an environment limitation, not a test failure.
- The suite runs in `e2e-device.yml` Stage B (connectedDebugAndroidTest)
  on push. Per the contract («لا تكتب PASS إلا إذا كان لديك Run ناجح يمكن
  التحقق منه») this gate is reported **UNVERIFIED-on-device / compile-VERIFIED**
  until that workflow's run is linked by the owner.
