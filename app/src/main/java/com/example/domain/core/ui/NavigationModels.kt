package com.example.domain.core.ui

/**
 * ============================================================================
 * NAVIGATION MODELS (domain vocabulary) — the Step 2 navigation-shell policy
 * ============================================================================
 *
 * The product-owner-FROZEN three-mode navigation architecture (decision
 * D-14, 2026-12-07, `docs/PRODUCT-DECISIONS.md`):
 *
 *   1. Bottom Navigation — the main bar sits at the bottom of the screen;
 *      no primary side bar in this mode. "Lock Taskbar" is a setting
 *      WITHIN this mode (locked = the bar stays pinned and visible;
 *      unlocked = the user may collapse/hide it and recall it) — NOT a
 *      fourth mode.
 *   2. Side Navigation — a collapsible/expandable primary side bar, plus
 *      an OPTIONAL secondary panel (a contextual surface for pinned
 *      tools / current-screen content — NOT an independent navigation
 *      system, NOT a required part of the mode).
 *   3. Adaptive Navigation — the app picks the layout for the available
 *      width (initial breakpoints <600dp / 600–839dp / ≥840dp, per the
 *      Phase-0 measurement note). THE DEFAULT when no preference is
 *      stored.
 *
 * Only the POLICY is persisted (never a resolved layout — that is
 * derived at composition time from the policy + the live width, exactly
 * like [ThemeMode] never persists a resolved dark/light boolean). Pure
 * Kotlin on purpose: testable on the JVM, no Android types.
 */
enum class NavigationMode {
    /** The bottom-bar shell (D-14 mode 1). */
    BOTTOM,

    /** The collapsible side-bar shell with the optional secondary panel (D-14 mode 2). */
    SIDE,

    /**
     * The width-adaptive shell (D-14 mode 3) — the default recommended
     * choice: bottom presentation on compact widths, side presentation
     * from 600dp, primary + optional secondary panel from 840dp.
     */
    ADAPTIVE
}

/**
 * The COMPLETE persisted navigation policy — exactly what D-14 §0.2 lists
 * under the navigation settings, nothing more:
 *
 *  - [mode] — the chosen mode (settings reflect ONLY the three modes).
 *  - [lockTaskbar] — Bottom Navigation's pinned-bar setting (locked = the
 *    bar stays visible; unlocked = hideable with a clear recall
 *    affordance). Applies ONLY in [NavigationMode.BOTTOM].
 *  - [primarySidebarCollapsed] — the primary side bar's collapse/expand
 *    preference (independent of the secondary panel's own state).
 *  - [secondaryPanelEnabled] — the OPTIONAL secondary panel's enable/hide
 *    preference. One shared preference across the modes that support the
 *    panel (Side and Adaptive-on-wide) — D-14 §0.2 "في الأنماط التي
 *    تدعمه" names no per-mode split, and the panel is ONE feature.
 *  - [secondaryPanelCollapsed] — the secondary panel's own independent
 *    collapse/expand preference.
 *
 * DEFAULTS (first install / nothing stored): ADAPTIVE (the approved
 * default recommended choice), Lock Taskbar ON (the production behavior
 * Step 2 inherits — the bar was always pinned and visible; an unlocked
 * default would change existing users' shells without a stored choice),
 * primary side bar EXPANDED, secondary panel DISABLED (it is optional —
 * "ليست شرطاً لتفعيل الوضع") and expanded when enabled.
 *
 * Step 2 scope note (recorded ambiguity, not an invented decision): the
 * docs do not pin a default for Lock Taskbar. ON is chosen because it is
 * the only value that preserves the pre-existing approved behavior for a
 * user who never touched the setting; flipping the default would be the
 * kind of unapproved behavior change the Step 2 order forbids.
 */
data class NavigationSettings(
    val mode: NavigationMode = NavigationMode.ADAPTIVE,
    val lockTaskbar: Boolean = true,
    val primarySidebarCollapsed: Boolean = false,
    val secondaryPanelEnabled: Boolean = false,
    val secondaryPanelCollapsed: Boolean = false
) {
    companion object {
        /** The first-install / nothing-stored policy. */
        val DEFAULT = NavigationSettings()
    }
}
