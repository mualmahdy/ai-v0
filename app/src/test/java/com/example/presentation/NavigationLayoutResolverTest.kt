package com.example.presentation

import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import com.example.presentation.ui.navigation.NavWidthClass
import com.example.presentation.ui.navigation.ShellGeometry
import com.example.presentation.ui.navigation.ShellPresentation
import com.example.presentation.ui.navigation.navWidthClassForWidthDp
import com.example.presentation.ui.navigation.resolveShellLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ============================================================================
 * NavigationLayoutResolverTest — the PURE Step 2 + PHASE 4 layout matrix
 * ============================================================================
 *
 * Pins [resolveShellLayout] — the single pure function that turns the
 * persisted navigation policy + the ACTUAL available shell width into
 * the shell's chrome layout — for every mode across the canonical
 * 600/840dp boundaries (D-14's INITIAL breakpoints: <600 / 600–839 / ≥840),
 * the compact SIDE adaptation, and — since PHASE 4 (the workspace-geometry
 * execution contract) — the SPACE RULE C = W − P − S ≥ M with the
 * components' REAL widths (220/80dp primary, 264/56dp secondary — the
 * same [ShellGeometry] constants the components render), including the
 * contract §6's mandatory acceptance matrix and the 319/320 / 359/360
 * content thresholds.
 *
 * These are plain JVM unit tests on purpose: the boundary math is the
 * contract; composition-level behavior over the REAL shell is pinned in
 * NavigationModesTest (including the §10.C in-composition width-change
 * test).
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
    fun `SIDE mode renders the secondary panel only when enabled AND at least 600dp AND the space rule holds`() {
        val enabled = NavigationSettings(mode = NavigationMode.SIDE, secondaryPanelEnabled = true)
        val disabled = NavigationSettings(mode = NavigationMode.SIDE, secondaryPanelEnabled = false)
        assertFalse("compact hides the panel", resolveShellLayout(enabled, 599).secondaryPanelVisible)
        // PHASE 4: 600dp passes the width policy — but with BOTH bars in
        // their expanded forms (220 + 264) the workspace would keep only
        // 116dp < 320dp, so the space rule hides the panel (the exact
        // acceptance-matrix row 1).
        assertFalse(
            "600dp hides the panel for space (C=116<320)",
            resolveShellLayout(enabled, 600).secondaryPanelVisible
        )
        // 844dp is the first width where the fully-expanded pair fits
        // (844 − 220 − 264 = 360 = M).
        assertTrue(
            "844dp shows the panel (C=360>=360)",
            resolveShellLayout(enabled, 844).secondaryPanelVisible
        )
        assertTrue("900dp shows the panel", resolveShellLayout(enabled, 900).secondaryPanelVisible)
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

    // ------------------------------------------------------------------
    // 7. PHASE 4 (workspace geometry) — the space rule C = W − P − S ≥ M
    //    over the components' REAL widths (§3, §4, §6 and §10.A of the
    //    execution contract)
    // ------------------------------------------------------------------

    /** One §6 acceptance-matrix row (null = a breakpoint row, no space math). */
    private data class MatrixRow(
        val mode: NavigationMode,
        val width: Int,
        val expectedPrimaryWidth: Int?,
        val expectedSecondaryWidth: Int?,
        val expectedContent: Int?,
        val panelVisible: Boolean
    )

    @Test
    fun `PHASE4 the geometry contract matches the REAL component dimensions and the approved minima`() {
        // The ACTUAL component widths (ShellGeometry is the SAME source
        // PrimarySideBar/SecondaryPanel render from — §3's baseline).
        assertEquals(220, ShellGeometry.PRIMARY_SIDEBAR_EXPANDED_WIDTH_DP)
        assertEquals(80, ShellGeometry.PRIMARY_SIDEBAR_COLLAPSED_WIDTH_DP)
        assertEquals(264, ShellGeometry.SECONDARY_PANEL_EXPANDED_WIDTH_DP)
        assertEquals(56, ShellGeometry.SECONDARY_PANEL_COLLAPSED_WIDTH_DP)
        // The approved minimum content width M per width class (§3's
        // acceptance floor — unchangeable without the project owner).
        assertEquals(240, ShellGeometry.minimumContentWidthDp(NavWidthClass.COMPACT))
        assertEquals(320, ShellGeometry.minimumContentWidthDp(NavWidthClass.MEDIUM))
        assertEquals(360, ShellGeometry.minimumContentWidthDp(NavWidthClass.EXPANDED))
        // The space-rule arithmetic itself, on the real dimensions.
        assertTrue(
            ShellGeometry.secondaryPanelFitsSpace(
                availableWidthDp = 844,
                primarySidebarWidthDp = 220,
                secondaryPanelWidthDp = 264,
                widthClass = NavWidthClass.EXPANDED
            )
        )
        assertFalse(
            ShellGeometry.secondaryPanelFitsSpace(
                availableWidthDp = 843,
                primarySidebarWidthDp = 220,
                secondaryPanelWidthDp = 264,
                widthClass = NavWidthClass.EXPANDED
            )
        )
    }

    @Test
    fun `PHASE4 the mandatory §6 acceptance matrix - all ten rows over the actual component dims`() {
        val rows = listOf(
            MatrixRow(NavigationMode.SIDE, 600, 220, 264, 116, false),
            MatrixRow(NavigationMode.SIDE, 600, 220, 56, 324, true),
            MatrixRow(NavigationMode.SIDE, 600, 80, 264, 256, false),
            MatrixRow(NavigationMode.SIDE, 664, 80, 264, 320, true),
            MatrixRow(NavigationMode.SIDE, 804, 220, 264, 320, true),
            MatrixRow(NavigationMode.SIDE, 803, 220, 264, 319, false),
            MatrixRow(NavigationMode.SIDE, 843, 220, 264, 359, false),
            MatrixRow(NavigationMode.SIDE, 844, 220, 264, 360, true),
            MatrixRow(NavigationMode.ADAPTIVE, 839, null, null, null, false),
            MatrixRow(NavigationMode.ADAPTIVE, 840, 80, 264, 496, true)
        )
        rows.forEachIndexed { index, row ->
            // The matrix itself is arithmetically consistent: C = W − P − S.
            row.expectedPrimaryWidth?.let { p ->
                assertEquals(
                    "row ${index + 1}: C must equal W − P − S",
                    row.expectedContent,
                    row.width - p - row.expectedSecondaryWidth!!
                )
            }
            val policy = NavigationSettings(
                mode = row.mode,
                // The P the row expects: the stored collapse preference for
                // SIDE, or the EXPANDED preference for ADAPTIVE (its rail
                // footprint is the MODE's own, never the preference's —
                // row 10's P=80 with a stored expanded preference pins it).
                primarySidebarCollapsed =
                    if (row.mode == NavigationMode.ADAPTIVE) false
                    else row.expectedPrimaryWidth == ShellGeometry.PRIMARY_SIDEBAR_COLLAPSED_WIDTH_DP,
                secondaryPanelEnabled = true,
                secondaryPanelCollapsed =
                    row.expectedSecondaryWidth == ShellGeometry.SECONDARY_PANEL_COLLAPSED_WIDTH_DP
            )
            val layout = resolveShellLayout(policy, row.width)
            assertEquals(
                "matrix row ${index + 1} (${row.mode} @ ${row.width}dp): panel decision",
                row.panelVisible,
                layout.secondaryPanelVisible
            )
            if (row.expectedPrimaryWidth != null) {
                assertEquals(
                    "matrix row ${index + 1}: P (the primary bar's effective width)",
                    row.expectedPrimaryWidth,
                    ShellGeometry.primarySidebarWidthDp(layout.primarySidebarCollapsed)
                )
                assertEquals(
                    "matrix row ${index + 1}: S (the panel's required width)",
                    row.expectedSecondaryWidth,
                    ShellGeometry.secondaryPanelWidthDp(policy.secondaryPanelCollapsed)
                )
            }
        }
    }

    @Test
    fun `PHASE4 the content threshold at MEDIUM - 319 hides the panel and 320 shows it`() {
        // P collapsed (80) + S expanded (264): C = W − 344 → 663 gives
        // 319 (hide), 664 gives 320 (show) — the exact go/no-go values.
        val policy = NavigationSettings(
            mode = NavigationMode.SIDE,
            primarySidebarCollapsed = true,
            secondaryPanelEnabled = true
        )
        assertFalse(resolveShellLayout(policy, 663).secondaryPanelVisible)
        assertTrue(resolveShellLayout(policy, 664).secondaryPanelVisible)
    }

    @Test
    fun `PHASE4 the content threshold at EXPANDED - 359 hides the panel and 360 shows it`() {
        val policy = NavigationSettings(mode = NavigationMode.SIDE, secondaryPanelEnabled = true)
        assertFalse(resolveShellLayout(policy, 842).secondaryPanelVisible)
        assertFalse(resolveShellLayout(policy, 843).secondaryPanelVisible)
        assertTrue(resolveShellLayout(policy, 844).secondaryPanelVisible)
        assertTrue(resolveShellLayout(policy, 845).secondaryPanelVisible)
    }

    @Test
    fun `PHASE4 the panel's OWN collapse preference changes its required width - the strip fits where the expanded form does not`() {
        val expandedPanel = NavigationSettings(
            mode = NavigationMode.SIDE,
            secondaryPanelEnabled = true,
            secondaryPanelCollapsed = false
        )
        val collapsedPanel = expandedPanel.copy(secondaryPanelCollapsed = true)
        // 600dp with the primary expanded: 220 + 264 leaves 116 (hide);
        // 220 + 56 leaves 324 ≥ 320 (show — the §6 row-2 semantics).
        assertFalse(resolveShellLayout(expandedPanel, 600).secondaryPanelVisible)
        assertTrue(resolveShellLayout(collapsedPanel, 600).secondaryPanelVisible)
    }

    @Test
    fun `PHASE4 the primary's effective width participates - both bars collapsed still guard the workspace`() {
        val policy = NavigationSettings(mode = NavigationMode.SIDE, secondaryPanelEnabled = true)
        // 600dp: expanded primary leaves 116 (hide); collapsed primary 256
        // (still < 320 — hide; §6 row 3).
        assertFalse(resolveShellLayout(policy, 600).secondaryPanelVisible)
        assertFalse(
            resolveShellLayout(policy.copy(primarySidebarCollapsed = true), 600).secondaryPanelVisible
        )
        // 664dp + collapsed primary: exactly 320 (show; §6 row 4).
        assertTrue(
            resolveShellLayout(policy.copy(primarySidebarCollapsed = true), 664).secondaryPanelVisible
        )
        // 804dp + expanded primary: exactly 320 (show; §6 row 5).
        assertTrue(resolveShellLayout(policy, 804).secondaryPanelVisible)
    }

    @Test
    fun `PHASE4 a space-failure hide never rewrites any preference and the panel returns when the width does`() {
        val stored = NavigationSettings(
            mode = NavigationMode.SIDE,
            primarySidebarCollapsed = false,
            secondaryPanelEnabled = true,
            secondaryPanelCollapsed = false
        )
        val before = stored.copy()
        // 600dp: the space rule fails (116 < 320) → the panel is hidden…
        assertFalse(resolveShellLayout(stored, 600).secondaryPanelVisible)
        // …with NO preference rewrite (the resolver is pure — §7's rule).
        assertEquals(before, stored)
        // 844dp: the SAME stored policy shows the panel again…
        assertTrue(resolveShellLayout(stored, 844).secondaryPanelVisible)
        // …and back at 600dp it is hidden again — the hide is width-scoped,
        // never a persisted state change.
        assertFalse(resolveShellLayout(stored, 600).secondaryPanelVisible)
        assertEquals(before, stored)
    }

    @Test
    fun `PHASE4 ADAPTIVE never starves the workspace - the rail's 80dp keeps every expanded width comfortable`() {
        // The rail's real 80dp footprint: from the 840dp breakpoint on,
        // the widest chrome pair (80 + 264) always leaves ≥ 496dp ≥ 360dp
        // — the space rule is satisfied at EVERY expanded width, so the
        // preference alone decides there (§6 row 10: 840 → 496 → show).
        val policy = NavigationSettings.DEFAULT.copy(secondaryPanelEnabled = true)
        assertTrue(resolveShellLayout(policy, 840).secondaryPanelVisible)
        assertTrue(resolveShellLayout(policy, 841).secondaryPanelVisible)
        assertTrue(resolveShellLayout(policy, 1_000).secondaryPanelVisible)
        // And the medium class never hosts the panel (the breakpoint rule
        // — §6 row 9: 839 → no panel).
        assertFalse(resolveShellLayout(policy, 839).secondaryPanelVisible)
        assertFalse(resolveShellLayout(policy, 700).secondaryPanelVisible)
    }

    @Test
    fun `PHASE4 BOTTOM stays panel-free at every width regardless of space`() {
        // The mode policy decides before any space arithmetic: BOTTOM
        // never renders the panel (§5), even at desktop widths where the
        // space rule would trivially pass.
        val policy = NavigationSettings(
            mode = NavigationMode.BOTTOM,
            secondaryPanelEnabled = true
        )
        assertFalse(resolveShellLayout(policy, 411).secondaryPanelVisible)
        assertFalse(resolveShellLayout(policy, 840).secondaryPanelVisible)
        assertFalse(resolveShellLayout(policy, 1_200).secondaryPanelVisible)
    }
}
