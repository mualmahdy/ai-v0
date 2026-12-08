package com.example.presentation

import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import com.example.presentation.ui.navigation.NavWidthClass
import com.example.presentation.ui.navigation.ShellPresentation
import com.example.presentation.ui.navigation.navWidthClassForWidthDp
import com.example.presentation.ui.navigation.resolveShellLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ============================================================================
 * NavigationLayoutResolverTest — the PURE Step 2 layout decision matrix
 * ============================================================================
 *
 * Pins [resolveShellLayout] — the single pure function that turns the
 * persisted navigation policy + the live width into the shell's chrome
 * layout — for every mode across the canonical 600/840dp boundaries
 * (D-14's INITIAL breakpoints: <600 / 600–839 / ≥840), plus the compact
 * SIDE adaptation and the secondary-panel width rules.
 *
 * These are plain JVM unit tests on purpose: the boundary math is the
 * contract; composition-level behavior over the REAL shell is pinned in
 * NavigationModesTest.
 */
class NavigationLayoutResolverTest {

    // ------------------------------------------------------------------
    // 1. The default policy is ADAPTIVE and renders the pre-Step-2 shell
    // ------------------------------------------------------------------

    @Test
    fun `the default policy is ADAPTIVE with panel disabled and bar locked`() {
        assertEquals(NavigationMode.ADAPTIVE, NavigationSettings.DEFAULT.mode)
        assertTrue(NavigationSettings.DEFAULT.lockTaskbar)
        assertFalse(NavigationSettings.DEFAULT.primarySidebarCollapsed)
        assertFalse(NavigationSettings.DEFAULT.secondaryPanelEnabled)
        assertFalse(NavigationSettings.DEFAULT.secondaryPanelCollapsed)
    }

    @Test
    fun `the default ADAPTIVE policy reproduces the pre-Step-2 width-adaptive shell`() {
        // <600dp: the shared bottom bar (the old compact behavior).
        assertEquals(
            ShellPresentation.BOTTOM_BAR,
            resolveShellLayout(NavigationSettings.DEFAULT, 411).presentation
        )
        // 600–839dp: the side bar (the old medium+ rail).
        assertEquals(
            ShellPresentation.SIDE_BAR,
            resolveShellLayout(NavigationSettings.DEFAULT, 700).presentation
        )
        // ≥840dp: the side bar (the old expanded rail).
        assertEquals(
            ShellPresentation.SIDE_BAR,
            resolveShellLayout(NavigationSettings.DEFAULT, 1000).presentation
        )
        // The optional panel is OFF by default at every width.
        assertFalse(resolveShellLayout(NavigationSettings.DEFAULT, 1000).secondaryPanelVisible)
    }

    // ------------------------------------------------------------------
    // 2. BOTTOM mode: the bottom bar in EVERY width, never a side bar,
    //    never the secondary panel
    // ------------------------------------------------------------------

    @Test
    fun `BOTTOM mode renders the bottom bar at every width`() {
        val policy = NavigationSettings.DEFAULT.copy(mode = NavigationMode.BOTTOM)
        listOf(320, 411, 599, 600, 720, 839, 840, 1280).forEach { width ->
            assertEquals("width $width", ShellPresentation.BOTTOM_BAR, resolveShellLayout(policy, width).presentation)
        }
    }

    @Test
    fun `BOTTOM mode never renders the secondary panel even when the preference is on`() {
        val policy = NavigationSettings(
            mode = NavigationMode.BOTTOM,
            secondaryPanelEnabled = true
        )
        assertFalse(resolveShellLayout(policy, 411).secondaryPanelVisible)
        assertFalse(resolveShellLayout(policy, 900).secondaryPanelVisible)
    }

    // ------------------------------------------------------------------
    // 3. SIDE mode: the side bar in every width; compact forces the
    //    collapsed (icon-only) form; the panel needs ≥600dp
    // ------------------------------------------------------------------

    @Test
    fun `SIDE mode renders the side bar at every width`() {
        val policy = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE)
        listOf(320, 599, 600, 839, 840, 1280).forEach { width ->
            assertEquals("width $width", ShellPresentation.SIDE_BAR, resolveShellLayout(policy, width).presentation)
        }
    }

    @Test
    fun `SIDE mode forces the collapsed icon-only primary bar below 600dp`() {
        val policy = NavigationSettings(mode = NavigationMode.SIDE, primarySidebarCollapsed = false)
        // The user's EXPANDED preference is overridden by width necessity…
        assertTrue(resolveShellLayout(policy, 411).primarySidebarCollapsed)
        // …and honored again from 600dp.
        assertFalse(resolveShellLayout(policy, 600).primarySidebarCollapsed)
    }

    @Test
    fun `SIDE mode resizing from compact to medium restores the stored expanded preference - never a rewrite`() {
        // A2 (final stabilization), the resize contract: the SAME stored
        // policy resolves compact-forced below 600dp and live from 600dp —
        // the resize itself changes nothing in the policy.
        val policy = NavigationSettings(mode = NavigationMode.SIDE, primarySidebarCollapsed = false)
        // Compact: forced icon-only (the compact-width rule is unchanged)…
        assertTrue(resolveShellLayout(policy, 411).primarySidebarCollapsed)
        // …the resize to medium restores the stored EXPANDED preference…
        assertFalse(resolveShellLayout(policy, 600).primarySidebarCollapsed)
        assertFalse(resolveShellLayout(policy, 840).primarySidebarCollapsed)
        // …and the stored policy object itself was never mutated.
        assertFalse(policy.primarySidebarCollapsed)
    }

    @Test
    fun `the sidebar collapse control is actionable exactly where the stored preference is live`() {
        // A2: the expand control must never advertise an action it cannot
        // perform. SIDE: actionable from 600dp (the stored preference is
        // live), NOT actionable below 600dp (the icon-only form is forced
        // by width necessity).
        val side = NavigationSettings(mode = NavigationMode.SIDE, primarySidebarCollapsed = false)
        assertFalse(
            "compact SIDE must disable the expand control (the form is forced)",
            resolveShellLayout(side, 411).primarySidebarCollapseControlEnabled
        )
        assertTrue(
            "SIDE at 600dp must offer a working collapse/expand control",
            resolveShellLayout(side, 600).primarySidebarCollapseControlEnabled
        )
        assertTrue(
            "SIDE at 900dp must offer a working collapse/expand control",
            resolveShellLayout(side, 900).primarySidebarCollapseControlEnabled
        )
        // ADAPTIVE: the side presentation is ALWAYS the rail (the mode's
        // own presentation) — the control is never actionable there, at
        // BOTH medium and expanded widths.
        assertFalse(resolveShellLayout(NavigationSettings.DEFAULT, 700).primarySidebarCollapseControlEnabled)
        assertFalse(resolveShellLayout(NavigationSettings.DEFAULT, 900).primarySidebarCollapseControlEnabled)
    }

    @Test
    fun `SIDE mode honors the stored collapse preference from 600dp`() {
        val expanded = NavigationSettings(mode = NavigationMode.SIDE, primarySidebarCollapsed = false)
        val collapsed = NavigationSettings(mode = NavigationMode.SIDE, primarySidebarCollapsed = true)
        assertFalse(resolveShellLayout(expanded, 600).primarySidebarCollapsed)
        assertTrue(resolveShellLayout(collapsed, 900).primarySidebarCollapsed)
    }

    @Test
    fun `SIDE mode renders the secondary panel only when enabled AND at least 600dp`() {
        val enabled = NavigationSettings(mode = NavigationMode.SIDE, secondaryPanelEnabled = true)
        val disabled = NavigationSettings(mode = NavigationMode.SIDE, secondaryPanelEnabled = false)
        assertFalse("compact hides the panel", resolveShellLayout(enabled, 599).secondaryPanelVisible)
        assertTrue("medium shows the panel when enabled", resolveShellLayout(enabled, 600).secondaryPanelVisible)
        assertTrue("expanded shows the panel when enabled", resolveShellLayout(enabled, 900).secondaryPanelVisible)
        assertFalse(resolveShellLayout(disabled, 900).secondaryPanelVisible)
    }

    // ------------------------------------------------------------------
    // 4. ADAPTIVE mode: bottom <600 / rail 600–839 / rail+panel ≥840,
    //    all per the user's stored preferences
    // ------------------------------------------------------------------

    @Test
    fun `ADAPTIVE picks the bottom bar below 600dp`() {
        val policy = NavigationSettings.DEFAULT // ADAPTIVE
        assertEquals(ShellPresentation.BOTTOM_BAR, resolveShellLayout(policy, 599).presentation)
        assertFalse(resolveShellLayout(policy, 599).secondaryPanelVisible)
    }

    @Test
    fun `ADAPTIVE picks the side bar from 600dp`() {
        val policy = NavigationSettings.DEFAULT
        assertEquals(ShellPresentation.SIDE_BAR, resolveShellLayout(policy, 600).presentation)
        assertEquals(ShellPresentation.SIDE_BAR, resolveShellLayout(policy, 839).presentation)
    }

    @Test
    fun `ADAPTIVE renders the optional panel from 840dp per the stored preference`() {
        val enabled = NavigationSettings.DEFAULT.copy(secondaryPanelEnabled = true)
        // Medium: the side bar but NOT the panel (D-14: the optional
        // panel is a WIDE-width capability of Adaptive).
        assertFalse(resolveShellLayout(enabled, 839).secondaryPanelVisible)
        // Expanded: the panel follows the preference.
        assertTrue(resolveShellLayout(enabled, 840).secondaryPanelVisible)
        // And the disabled preference keeps it hidden.
        val disabled = NavigationSettings.DEFAULT.copy(secondaryPanelEnabled = false)
        assertFalse(resolveShellLayout(disabled, 840).secondaryPanelVisible)
    }

    @Test
    fun `ADAPTIVE renders the side bar in the ICON-ONLY rail form - the pre-Step-2 NavigationRail footprint`() {
        // REGRESSION PIN (ChatInputAcceptanceTest's MEDIUM/EXPANDED
        // layouts caught the expanded 220dp form stealing 140dp from the
        // content): the adaptive side presentation is the rail — the
        // exact presentation this shell shipped before Step 2 — at BOTH
        // medium and expanded widths, regardless of the stored collapse
        // preference (that toggle is a Side-mode setting; the Settings
        // surface shows it only while Side Navigation is selected).
        val expandedPref = NavigationSettings.DEFAULT.copy(primarySidebarCollapsed = false)
        assertTrue(
            "medium adaptive must render the icon-only rail form",
            resolveShellLayout(expandedPref, 700).primarySidebarCollapsed
        )
        assertTrue(
            "expanded adaptive must render the icon-only rail form",
            resolveShellLayout(expandedPref, 900).primarySidebarCollapsed
        )
    }

    // ------------------------------------------------------------------
    // 5. The exact 600/840 boundaries (the values around them)
    // ------------------------------------------------------------------

    @Test
    fun `the 600dp boundary flips the adaptive presentation exactly at 600`() {
        val policy = NavigationSettings.DEFAULT
        assertEquals(ShellPresentation.BOTTOM_BAR, resolveShellLayout(policy, 599).presentation)
        assertEquals(ShellPresentation.SIDE_BAR, resolveShellLayout(policy, 600).presentation)
    }

    @Test
    fun `the 840dp boundary enables the adaptive secondary panel exactly at 840`() {
        val policy = NavigationSettings.DEFAULT.copy(secondaryPanelEnabled = true)
        assertFalse(resolveShellLayout(policy, 839).secondaryPanelVisible)
        assertTrue(resolveShellLayout(policy, 840).secondaryPanelVisible)
    }

    @Test
    fun `the width classifier itself keeps the canonical 600 and 840 thresholds`() {
        assertEquals(NavWidthClass.COMPACT, navWidthClassForWidthDp(599))
        assertEquals(NavWidthClass.MEDIUM, navWidthClassForWidthDp(600))
        assertEquals(NavWidthClass.MEDIUM, navWidthClassForWidthDp(839))
        assertEquals(NavWidthClass.EXPANDED, navWidthClassForWidthDp(840))
    }

    // ------------------------------------------------------------------
    // 6. A mode switch never changes the STORED preferences (the resolver
    //    is a pure function — only the shell applies its output)
    // ------------------------------------------------------------------

    @Test
    fun `the resolver never mutates the stored policy`() {
        val stored = NavigationSettings(
            mode = NavigationMode.SIDE,
            lockTaskbar = false,
            primarySidebarCollapsed = true,
            secondaryPanelEnabled = true,
            secondaryPanelCollapsed = true
        )
        resolveShellLayout(stored, 411)
        resolveShellLayout(stored, 1000)
        assertEquals(stored, NavigationSettings(stored.mode, stored.lockTaskbar, stored.primarySidebarCollapsed, stored.secondaryPanelEnabled, stored.secondaryPanelCollapsed))
    }
}
