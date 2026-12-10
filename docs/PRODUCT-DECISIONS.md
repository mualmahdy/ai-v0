# Product Decisions — AI-V0 (Design Closure 2026, Phase 3 / P3)

> This file records explicit, dated PRODUCT and ARCHITECTURE decisions made
> while closing the Design Closure 2026 gap register (Phases 0–3). Each
> entry states the decision, the reason, and what would reopen it. It is
> the in-repo home the audit asked for (the code comments referenced
> "Design Closure 2026, ADR-x" with no in-repo record).

---

## D-16 — Language policy & formatting/fonts policy ADOPTED (OD-05 + OD-06 closed): system-default with a persisted manual app-language override (API 33+ per-app language / API 24–32 compat), Arabic RTL + English LTR at app level, display-locale formatting with explicit currency symbols, FontFamily.Default (product owner decision, 2026-12-10 — Phase 3 opening)

**Decision (2026-12-10, product owner — "Phase 3: Design & Language
Foundations" execution order):** the two remaining Phase-0 open decisions
that blocked Phase 3 are CLOSED as follows. Both policies below are
APPROVED ARCHITECTURAL decisions — final for Phase 3's scope, not
proposals for re-discussion.

1. **OD-05 — language policy (PD-UI-10): option (b) — system default +
   persisted manual override.** The system language is the DEFAULT. The
   user MAY set an independent app language manually (System Default /
   العربية / English) from the existing Settings screen; the manual
   choice is PERSISTED and survives app restarts; with no manual choice
   the app follows the system language (and per the documented current
   behavior, Arabic is the effective default when the system preference
   resolves to no supported language). Mechanism per platform: **API 33+**
   uses the OFFICIAL per-app language mechanism (`localeConfig` +
   framework `LocaleManager`), integrated WITHOUT changing MainActivity's
   inheritance or the AppLock/biometric mechanism (a verified
   compatibility constraint — the FragmentActivity base stays because
   BiometricPrompt requires a fragment host); **API 24–32** uses a
   compatible alternative that preserves the choice (a process-owned
   preference store + `attachBaseContext` configuration wrapping +
   Activity recreation — the documented non-AppCompat path). Arabic is
   RTL and English is LTR **at app level** (direction derives from the
   app's effective locale — the old hard-coded RTL pin is REMOVED).
   Switching the language must NOT lose the session, project, workspace,
   screen path, or any material state (Activity recreation preserves
   ViewModels + saved-state back stack). The selected language is
   CONSISTENT across screens, dialogs, notifications, and app-owned
   messages. Technical identifiers, file names, system commands, user
   content, and model output are NOT translated; internal logs/audit
   events stay un-translated and separate from user-facing messages.
2. **OD-06 — formatting & fonts policy (PD-UI-11): display locale
   formatting + FontFamily.Default.** Numbers follow the DISPLAY locale
   (no independent numeral-language selector in this phase). Dates are
   rendered per display locale WITHOUT changing the stored value or its
   temporal meaning. Time follows the device's 12/24-hour setting.
   Currencies display with their EXPLICIT symbol/code — no rate
   conversion, no mixing of USD/EUR/SDG, no change to the
   actual-vs-estimated distinction or the aggregation/grouping rules
   (the D-FIW-4 guard stays green). Typography uses
   **`FontFamily.Default`** (the system family); NO external font is
   bundled unless real-device visual inspection proves a problem the
   default font does not handle. Formatting is DISPLAY-ONLY: internal
   storage, computation semantics, budget limits, and protocol values
   are untouched.

**Scope & boundaries (binding):** the whole of Phase 3 executes as ONE
package on branch `feat/phase-3-design-language-foundation` from
`main@02e1119` (2026-12-09 manual merge point). Phase 3 scope:
(3.1) design tokens unification, (3.2) the real bilingual i18n structure
with the four extraction waves, (3.3) language selection UI + live
switching, (3.4) app-level RTL/LTR + Bidi, (3.5) the centralized display
formatting layer — plus the deferred Step-3 closure-report corrections
ordered for the END of Phase 3. NO Shell/Navigation redesign, no change
to destination count/order, no conversation-experience redesign, no
project/execution centers, no Settings rebuild beyond what language and
formatting require.

**Evidence base:** `docs/phase-0/PHASE-0-OPEN-DECISIONS.md` (OD-05/OD-06
options history — preserved as history), `BILINGUAL-READINESS-AUDIT.md`
(§3/§4/§7 — the structural readiness: zero physical Left/Right, the
single RTL pin at MainActivity, no embedded fonts),
`PHASE-0-TEST-PLAN.md` (TL/TN-13 test obligations), and the Phase 3
execution order itself (the approved scenario).

**Reopen when:** the product owner explicitly issues a new decision order
— e.g. a numeral-language selector (Arabic-Indic vs Western digits),
a locale-aware external font family backed by real-device visual
evidence, or a change to the language priority mechanism.

---

## D-15 — Information architecture closure: the five top-level destinations stand in their current order; "More" keeps its three groups; the two radars stay separate (product owner decision, 2026-12-09 — Step 3, scenario A/A/A)
