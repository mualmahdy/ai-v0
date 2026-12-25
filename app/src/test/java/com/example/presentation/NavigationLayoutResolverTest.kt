package com.example.presentation

import com.example.domain.core.ui.NavigationMode
import com.example.domain.core.ui.NavigationSettings
import com.example.presentation.ui.navigation.NavWidthClass
import com.example.presentation.ui.navigation.PrimaryNavForm
import com.example.presentation.ui.navigation.ShellGeometry
import com.example.presentation.ui.navigation.ShellPresentation
import com.example.presentation.ui.navigation.ShellUserRequests
import com.example.presentation.ui.navigation.navWidthClassForWidthDp
import com.example.presentation.ui.navigation.resolveShellLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ============================================================================
 * NavigationLayoutResolverTest — the PURE Step 2 + PHASE 4 + PHASE 4
 * RESPONSIVE layout matrix
 * ============================================================================
 *
 * Pins [resolveShellLayout] — the single pure function that turns the
 * persisted navigation policy + the ACTUAL available shell width + the
 * shell's TRANSIENT user requests into the shell's chrome layout — for
 * every mode across the canonical 600/840dp boundaries (D-14's INITIAL
 * breakpoints: <600 / 600–839 / ≥840, kept as-is per the Phase 4
 * Responsive mission), the PHASE 4 space rule C = W − P − S ≥ M with the
 * components' REAL widths (220/80dp primary, 264/56dp secondary — the
 * same [ShellGeometry] constants the components render), and — since
 * PHASE 4 RESPONSIVE WORKSPACE — the THREE independent primary states
 * (EXPANDED / COLLAPSED rail / HIDDEN with the drawer recall) and the
 * secondary panel's docked/overlay eligibility.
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
        assertFalse(resolveShellLayout(NavigationSettings.DEFAULT, 1000).secondaryPanelDocked)
    }

    // ------------------------------------------------------------------
    // 2. BOTTOM mode: the bottom bar in EVERY width, never a side bar,
    //    never the secondary panel, never its overlay
    // ------------------------------------------------------------------

    @Test
    fun `BOTTOM mode renders the bottom bar at every width`() {
        val policy = NavigationSettings.DEFAULT.copy(mode = NavigationMode.BOTTOM)
        listOf(320, 411, 599, 600, 720, 839, 840, 1280).forEach { width ->
            assertEquals("width $width", ShellPresentation.BOTTOM_BAR, resolveShellLayout(policy, width).presentation)
        }
    }

    @Test
    fun `BOTTOM mode never renders the secondary panel nor offers its overlay even when the preference is on`() {
        val policy = NavigationSettings(
            mode = NavigationMode.BOTTOM,
            secondaryPanelEnabled = true
        )
        assertFalse(resolveShellLayout(policy, 411).secondaryPanelDocked)
        assertFalse(resolveShellLayout(policy, 900).secondaryPanelDocked)
        // The overlay is a Side/Adaptive-wide capability — never Bottom's.
        assertFalse(resolveShellLayout(policy, 411).secondaryPanelOverlayAvailable)
        assertFalse(resolveShellLayout(policy, 900).secondaryPanelOverlayAvailable)
    }

    // ------------------------------------------------------------------
    // 3. SIDE mode: docked forms from 600dp; the DRAWER form below it
    //    (zero permanent width — no 80dp strip pretending to be hidden)
    // ------------------------------------------------------------------

    @Test
    fun `SIDE mode renders the side-bar presentation at every width`() {
        val policy = NavigationSettings.DEFAULT.copy(mode = NavigationMode.SIDE)
        listOf(320, 599, 600, 839, 840, 1280).forEach { width ->
            assertEquals("width $width", ShellPresentation.SIDE_BAR, resolveShellLayout(policy, width).presentation)
        }
    }

    @Test
    fun `PHASE4RESPONSIVE SIDE below 600dp renders the DRAWER form - zero permanent width`() {
        // The mission §2.1: on narrow phones the bar becomes a Start-side
        // drawer WITHOUT reserving any width («لا تترك شريطاً بعرض 80dp
        // بحجة أنه مطوي»). The docked forms do not exist below 600dp.
        val expanded = NavigationSettings(mode = NavigationMode.SIDE, primarySidebarCollapsed = false)
        val collapsed = NavigationSettings(mode = NavigationMode.SIDE, primarySidebarCollapsed = true)
        listOf(320, 411, 599).forEach { width ->
            assertEquals(
                "width $width must render the drawer form",
                PrimaryNavForm.DRAWER_OVERLAY,
                resolveShellLayout(expanded, width).primaryForm
            )
            assertEquals(
                "width $width must render the drawer form (collapse preference irrelevant)",
                PrimaryNavForm.DRAWER_OVERLAY,
                resolveShellLayout(collapsed, width).primaryForm
            )
            assertEquals(
                "the drawer form reserves zero docked width",
                0,
                resolveShellLayout(expanded, width).primarySidebarWidthDp
            )
        }
    }

    @Test
    fun `SIDE mode honors the stored collapse preference from 600dp`() {
        val expanded = NavigationSettings(mode = NavigationMode.SIDE, primarySidebarCollapsed = false)
        val collapsed = NavigationSettings(mode = NavigationMode.SIDE, primarySidebarCollapsed = true)
        assertEquals(PrimaryNavForm.DOCKED_EXPANDED, resolveShellLayout(expanded, 600).primaryForm)
        assertEquals(PrimaryNavForm.DOCKED_RAIL, resolveShellLayout(collapsed, 600).primaryForm)
        assertEquals(PrimaryNavForm.DOCKED_EXPANDED, resolveShellLayout(expanded, 900).primaryForm)
        assertEquals(PrimaryNavForm.DOCKED_RAIL, resolveShellLayout(collapsed, 900).primaryForm)
        assertFalse(resolveShellLayout(expanded, 600).primarySidebarCollapsed)
        assertTrue(resolveShellLayout(collapsed, 900).primarySidebarCollapsed)
    }

    @Test
    fun `the sidebar collapse control is actionable exactly where the stored preference is live`() {
        // A2: the expand control must never advertise an action it cannot
        // perform. SIDE: live from 600dp (both docked forms); in the
        // drawer form (below 600dp) there is nothing docked to expand.
        val side = NavigationSettings(mode = NavigationMode.SIDE, primarySidebarCollapsed = false)
        assertFalse(
            "compact SIDE has no docked bar to expand (the drawer IS the presentation)",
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
        // ADAPTIVE: the MEDIUM rail is the mode's own presentation — the
        // control is never actionable there; at EXPANDED the mission's
        // rule makes the stored preference live («إظهار Rail أو Sidebar
        // وفق التفضيلات والمساحة») — the control works there.
        assertFalse(resolveShellLayout(NavigationSettings.DEFAULT, 700).primarySidebarCollapseControlEnabled)
        assertTrue(resolveShellLayout(NavigationSettings.DEFAULT, 900).primarySidebarCollapseControlEnabled)
    }

    @Test
    fun `SIDE mode renders the secondary panel only when enabled AND at least 600dp AND the space rule holds`() {
        val enabled = NavigationSettings(mode = NavigationMode.SIDE, secondaryPanelEnabled = true)
        val disabled = NavigationSettings(mode = NavigationMode.SIDE, secondaryPanelEnabled = false)
        assertFalse("compact hides the panel", resolveShellLayout(enabled, 599).secondaryPanelDocked)
        // PHASE 4: 600dp passes the width policy — but with BOTH bars in
        // their expanded forms (220 + 264) the workspace would keep only
        // 116dp < 320dp, so the space rule hides the panel (the exact
        // acceptance-matrix row 1).
        assertFalse(
            "600dp hides the panel for space (C=116<320)",
            resolveShellLayout(enabled, 600).secondaryPanelDocked
        )
        // 844dp is the first width where the fully-expanded pair fits
        // (844 − 220 − 264 = 360 = M).
        assertTrue(
            "844dp shows the panel (C=360>=360)",
            resolveShellLayout(enabled, 844).secondaryPanelDocked
        )
        assertTrue("900dp shows the panel", resolveShellLayout(enabled, 900).secondaryPanelDocked)
        assertFalse(resolveShellLayout(disabled, 900).secondaryPanelDocked)
    }

    // ------------------------------------------------------------------
    // 4. ADAPTIVE mode: bottom <600 / rail 600–839 / rail-or-sidebar ≥840
    //    per the stored preference and the space rule
    // ------------------------------------------------------------------

    @Test
    fun `ADAPTIVE picks the bottom bar below 600dp`() {
        val policy = NavigationSettings.DEFAULT // ADAPTIVE
        assertEquals(ShellPresentation.BOTTOM_BAR, resolveShellLayout(policy, 599).presentation)
        assertEquals(PrimaryNavForm.NONE, resolveShellLayout(policy, 599).primaryForm)
        assertFalse(resolveShellLayout(policy, 599).secondaryPanelDocked)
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
        // Medium: the side bar but NOT the docked panel (the optional panel
        // is a WIDE-width capability of Adaptive) — but with the preference
        // on, the overlay is OFFERED (the mission's MEDIUM rule: «إمكانية
        // استدعاء اللوحة الثانوية كـOverlay عند تفعيلها»).
        assertFalse(resolveShellLayout(enabled, 839).secondaryPanelDocked)
        assertTrue(resolveShellLayout(enabled, 839).secondaryPanelOverlayAvailable)
        // Expanded with the rail preference: the panel follows the
        // preference (840 − 80 − 264 = 496 ≥ 360 → docks).
        val railPref = enabled.copy(primarySidebarCollapsed = true)
        assertTrue(resolveShellLayout(railPref, 840).secondaryPanelDocked)
        assertFalse(resolveShellLayout(railPref, 840).secondaryPanelOverlayAvailable)
        // And the disabled preference keeps it hidden (and unoffered).
        val disabled = NavigationSettings.DEFAULT.copy(secondaryPanelEnabled = false)
        assertFalse(resolveShellLayout(disabled, 840).secondaryPanelDocked)
        assertFalse(resolveShellLayout(disabled, 840).secondaryPanelOverlayAvailable)
    }

    @Test
    fun `PHASE4RESPONSIVE ADAPTIVE at MEDIUM is the mode's own rail - and the expanded preference is NOT live there`() {
        // REGRESSION PIN (ChatInputAcceptanceTest's MEDIUM/EXPANDED layouts
        // caught the expanded 220dp form stealing 140dp from the content):
        // the adaptive MEDIUM presentation is the rail — the exact
        // presentation this shell shipped before Step 2 — regardless of
        // the stored collapse preference.
        val expandedPref = NavigationSettings.DEFAULT.copy(primarySidebarCollapsed = false)
        assertEquals(
            "medium adaptive must render the icon-only rail form",
            PrimaryNavForm.DOCKED_RAIL,
            resolveShellLayout(expandedPref, 700).primaryForm
        )
        assertTrue(resolveShellLayout(expandedPref, 700).primarySidebarCollapsed)
        assertFalse(resolveShellLayout(expandedPref, 700).primarySidebarCollapseControlEnabled)
    }

    @Test
    fun `PHASE4RESPONSIVE ADAPTIVE at EXPANDED shows rail OR sidebar per the stored preference`() {
        // The mission's EXPANDED rule («إظهار Rail أو Sidebar وفق
        // التفضيلات والمساحة»): at ≥840dp the stored collapse preference
        // is live for ADAPTIVE too, and the collapse control is actionable
        // in BOTH docked forms (collapsing writes the preference; the rail
        // expands back through the same control).
        val expandedPref = NavigationSettings.DEFAULT.copy(primarySidebarCollapsed = false)
        val railPref = NavigationSettings.DEFAULT.copy(primarySidebarCollapsed = true)
        assertEquals(
            "expanded adaptive honors the stored EXPANDED preference",
            PrimaryNavForm.DOCKED_EXPANDED,
            resolveShellLayout(expandedPref, 900).primaryForm
        )
        assertEquals(
            "expanded adaptive honors the stored RAIL preference",
            PrimaryNavForm.DOCKED_RAIL,
            resolveShellLayout(railPref, 900).primaryForm
        )
        assertTrue(resolveShellLayout(expandedPref, 900).primarySidebarCollapseControlEnabled)
        assertTrue(resolveShellLayout(railPref, 900).primarySidebarCollapseControlEnabled)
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
    fun `the 840dp boundary enables the adaptive secondary panel exactly at 840 with the rail preference`() {
        val policy = NavigationSettings.DEFAULT
            .copy(secondaryPanelEnabled = true, primarySidebarCollapsed = true)
        assertFalse(resolveShellLayout(policy, 839).secondaryPanelDocked)
        assertTrue(resolveShellLayout(policy, 840).secondaryPanelDocked)
    }

    @Test
    fun `the width classifier itself keeps the canonical 600 and 840 thresholds`() {
        assertEquals(NavWidthClass.COMPACT, navWidthClassForWidthDp(599))
        assertEquals(NavWidthClass.MEDIUM, navWidthClassForWidthDp(600))
        assertEquals(NavWidthClass.MEDIUM, navWidthClassForWidthDp(839))
        assertEquals(NavWidthClass.EXPANDED, navWidthClassForWidthDp(840))
    }

    // ------------------------------------------------------------------
    // 6. A mode switch or a user request never changes the STORED policy
    //    (the resolver is a pure function — only the shell applies its
    //    output)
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
        resolveShellLayout(stored, 900, ShellUserRequests(primaryHidden = true, secondaryHidden = true))
        assertEquals(
            stored,
            NavigationSettings(
                stored.mode, stored.lockTaskbar, stored.primarySidebarCollapsed,
                stored.secondaryPanelEnabled, stored.secondaryPanelCollapsed
            )
        )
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
        val panelDocked: Boolean,
        /** The stored collapse preference the row's P assumes. */
        val primarySidebarCollapsed: Boolean = false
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
    fun `PHASE4 the mandatory §6 acceptance matrix - all rows over the actual component dims`() {
        // Rows 1–8: SIDE (the collapse preference is live from 600dp, so
        // the row's P comes from the STORED preference). Rows 9–10b:
        // ADAPTIVE (medium: the rail is the mode's own; expanded: the
        // stored preference is live per the mission's EXPANDED rule).
        val rows = listOf(
            MatrixRow(NavigationMode.SIDE, 600, 220, 264, 116, false, primarySidebarCollapsed = false),
            MatrixRow(NavigationMode.SIDE, 600, 220, 56, 324, true, primarySidebarCollapsed = false),
            MatrixRow(NavigationMode.SIDE, 600, 80, 264, 256, false, primarySidebarCollapsed = true),
            MatrixRow(NavigationMode.SIDE, 664, 80, 264, 320, true, primarySidebarCollapsed = true),
            MatrixRow(NavigationMode.SIDE, 804, 220, 264, 320, true, primarySidebarCollapsed = false),
            MatrixRow(NavigationMode.SIDE, 803, 220, 264, 319, false, primarySidebarCollapsed = false),
            MatrixRow(NavigationMode.SIDE, 843, 220, 264, 359, false, primarySidebarCollapsed = false),
            MatrixRow(NavigationMode.SIDE, 844, 220, 264, 360, true, primarySidebarCollapsed = false),
            // ADAPTIVE @ 839: MEDIUM — no docked panel (breakpoint row).
            MatrixRow(NavigationMode.ADAPTIVE, 839, null, null, null, false, primarySidebarCollapsed = false),
            // ADAPTIVE @ 840 EXPANDED with the RAIL preference: 496 → show.
            MatrixRow(NavigationMode.ADAPTIVE, 840, 80, 264, 496, true, primarySidebarCollapsed = true),
            // ADAPTIVE @ 840 EXPANDED with the EXPANDED preference: P=220 →
            // C=356 < 360 → the space rule hides the panel (the SAME rule
            // SIDE obeys — the preference decides the form; the space rule
            // guards the workspace).
            MatrixRow(NavigationMode.ADAPTIVE, 840, 220, 264, 356, false, primarySidebarCollapsed = false)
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
                primarySidebarCollapsed = row.primarySidebarCollapsed,
                secondaryPanelEnabled = true,
                secondaryPanelCollapsed =
                    row.expectedSecondaryWidth == ShellGeometry.SECONDARY_PANEL_COLLAPSED_WIDTH_DP
            )
            val layout = resolveShellLayout(policy, row.width)
            assertEquals(
                "matrix row ${index + 1} (${row.mode} @ ${row.width}dp): panel decision",
                row.panelDocked,
                layout.secondaryPanelDocked
            )
            if (row.expectedPrimaryWidth != null) {
                assertEquals(
                    "matrix row ${index + 1}: P (the primary bar's effective width)",
                    row.expectedPrimaryWidth,
                    layout.primarySidebarWidthDp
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
        assertFalse(resolveShellLayout(policy, 663).secondaryPanelDocked)
        assertTrue(resolveShellLayout(policy, 664).secondaryPanelDocked)
    }

    @Test
    fun `PHASE4 the content threshold at EXPANDED - 359 hides the panel and 360 shows it`() {
        val policy = NavigationSettings(mode = NavigationMode.SIDE, secondaryPanelEnabled = true)
        assertFalse(resolveShellLayout(policy, 842).secondaryPanelDocked)
        assertFalse(resolveShellLayout(policy, 843).secondaryPanelDocked)
        assertTrue(resolveShellLayout(policy, 844).secondaryPanelDocked)
        assertTrue(resolveShellLayout(policy, 845).secondaryPanelDocked)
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
        assertFalse(resolveShellLayout(expandedPanel, 600).secondaryPanelDocked)
        assertTrue(resolveShellLayout(collapsedPanel, 600).secondaryPanelDocked)
    }

    @Test
    fun `PHASE4 the primary's effective width participates - both bars collapsed still guard the workspace`() {
        val policy = NavigationSettings(mode = NavigationMode.SIDE, secondaryPanelEnabled = true)
        // 600dp: expanded primary leaves 116 (hide); collapsed primary 256
        // (still < 320 — hide; §6 row 3).
        assertFalse(resolveShellLayout(policy, 600).secondaryPanelDocked)
        assertFalse(
            resolveShellLayout(policy.copy(primarySidebarCollapsed = true), 600).secondaryPanelDocked
        )
        // 664dp + collapsed primary: exactly 320 (show; §6 row 4).
        assertTrue(
            resolveShellLayout(policy.copy(primarySidebarCollapsed = true), 664).secondaryPanelDocked
        )
        // 804dp + expanded primary: exactly 320 (show; §6 row 5).
        assertTrue(resolveShellLayout(policy, 804).secondaryPanelDocked)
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
        assertFalse(resolveShellLayout(stored, 600).secondaryPanelDocked)
        // …with NO preference rewrite (the resolver is pure — §7's rule).
        assertEquals(before, stored)
        // 844dp: the SAME stored policy shows the panel again…
        assertTrue(resolveShellLayout(stored, 844).secondaryPanelDocked)
        // …and back at 600dp it is hidden again — the hide is width-scoped,
        // never a persisted state change.
        assertFalse(resolveShellLayout(stored, 600).secondaryPanelDocked)
        assertEquals(before, stored)
    }

    @Test
    fun `PHASE4 ADAPTIVE-with-rail never starves the workspace - every expanded width passes the space rule`() {
        // The rail's real 80dp footprint: from the 840dp breakpoint on,
        // the widest chrome pair (80 + 264) always leaves ≥ 496dp ≥ 360dp
        // — the space rule is satisfied at EVERY expanded width, so the
        // preference alone decides there (§6 row 10: 840 → 496 → show).
        val policy = NavigationSettings.DEFAULT
            .copy(secondaryPanelEnabled = true, primarySidebarCollapsed = true)
        assertTrue(resolveShellLayout(policy, 840).secondaryPanelDocked)
        assertTrue(resolveShellLayout(policy, 841).secondaryPanelDocked)
        assertTrue(resolveShellLayout(policy, 1_000).secondaryPanelDocked)
        // And the medium class never hosts the DOCKED panel (the
        // breakpoint rule — §6 row 9: 839 → no docked panel).
        assertFalse(resolveShellLayout(policy, 839).secondaryPanelDocked)
        assertFalse(resolveShellLayout(policy, 700).secondaryPanelDocked)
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
        assertFalse(resolveShellLayout(policy, 411).secondaryPanelDocked)
        assertFalse(resolveShellLayout(policy, 840).secondaryPanelDocked)
        assertFalse(resolveShellLayout(policy, 1_200).secondaryPanelDocked)
    }

    // ------------------------------------------------------------------
    // 8. PHASE 4 RESPONSIVE — the TRANSIENT user requests (§2.1/§2.2):
    //    the HIDDEN states, their preference purity, and the overlay
    //    eligibility
    // ------------------------------------------------------------------

    @Test
    fun `PHASE4RESPONSIVE the transient primary HIDDEN request swaps any docked form for the drawer at every width`() {
        // The user's full-hide: zero docked width at ANY width where a
        // docked form existed — the drawer overlay becomes the primary
        // navigation's reachable form («وسيلة الاستدعاء متاحة في جميع
        // الحالات التي يكون فيها الشريط مخفياً»).
        val side = NavigationSettings(mode = NavigationMode.SIDE)
        val adaptive = NavigationSettings.DEFAULT // ADAPTIVE
        ShellUserRequests(primaryHidden = true).let { hidden ->
            listOf(600, 700, 840, 900, 1_200).forEach { width ->
                assertEquals(
                    "SIDE hidden at $width must render the drawer form",
                    PrimaryNavForm.DRAWER_OVERLAY,
                    resolveShellLayout(side, width, hidden).primaryForm
                )
                assertEquals(
                    "SIDE hidden at $width reserves zero docked width",
                    0,
                    resolveShellLayout(side, width, hidden).primarySidebarWidthDp
                )
            }
            // ADAPTIVE's medium rail and expanded sidebar hide the same
            // way (the mission's MEDIUM rule: «إمكانية إخفاء مساحة
            // التنقل الجانبي تماماً»; EXPANDED: «السماح بإخفاء كل لوحة
            // بصورة مستقلة»).
            assertEquals(
                PrimaryNavForm.DRAWER_OVERLAY,
                resolveShellLayout(adaptive, 700, hidden).primaryForm
            )
            assertEquals(
                PrimaryNavForm.DRAWER_OVERLAY,
                resolveShellLayout(adaptive, 900, hidden).primaryForm
            )
        }
        // BELOW 600dp in SIDE the drawer is already the form — the hidden
        // request changes nothing (and stays harmless).
        assertEquals(
            PrimaryNavForm.DRAWER_OVERLAY,
            resolveShellLayout(side, 411, ShellUserRequests(primaryHidden = true)).primaryForm
        )
    }

    @Test
    fun `PHASE4RESPONSIVE the transient hidden request never rewrites the stored collapse preference`() {
        val stored = NavigationSettings(
            mode = NavigationMode.SIDE,
            primarySidebarCollapsed = false,
            secondaryPanelEnabled = true,
            secondaryPanelCollapsed = true
        )
        val hidden = ShellUserRequests(primaryHidden = true, secondaryHidden = true)
        // Hidden at a wide width: the drawer form renders, the stored
        // preference is NOT rewritten (purity — §2.3: «إخفاء إحداهما لا
        // يمسح تفضيلاتها»), and releasing the request restores the SAME
        // docked form the preference dictates.
        val whileHidden = resolveShellLayout(stored, 900, hidden)
        assertEquals(PrimaryNavForm.DOCKED_EXPANDED, resolveShellLayout(stored, 900).primaryForm)
        assertEquals(PrimaryNavForm.DRAWER_OVERLAY, whileHidden.primaryForm)
        val afterRestore = resolveShellLayout(stored, 900, ShellUserRequests.NONE)
        assertEquals(PrimaryNavForm.DOCKED_EXPANDED, afterRestore.primaryForm)
        assertEquals(stored, NavigationSettings(stored.mode, stored.lockTaskbar, stored.primarySidebarCollapsed, stored.secondaryPanelEnabled, stored.secondaryPanelCollapsed))
    }

    @Test
    fun `PHASE4RESPONSIVE the transient secondary HIDDEN request frees the panel's width without touching preferences`() {
        val stored = NavigationSettings(
            mode = NavigationMode.SIDE,
            secondaryPanelEnabled = true,
            secondaryPanelCollapsed = false
        )
        // 844dp: docked by default…
        assertTrue(resolveShellLayout(stored, 844).secondaryPanelDocked)
        // …the transient hide frees the full S for the workspace…
        val hidden = resolveShellLayout(stored, 844, ShellUserRequests(secondaryHidden = true))
        assertFalse(hidden.secondaryPanelDocked)
        // …the overlay is OFFERED (the recall)…
        assertTrue(hidden.secondaryPanelOverlayAvailable)
        // …and releasing the request re-docks with the SAME preferences.
        assertTrue(resolveShellLayout(stored, 844, ShellUserRequests.NONE).secondaryPanelDocked)
        assertEquals(stored, stored.copy())
    }

    @Test
    fun `PHASE4RESPONSIVE the overlay is offered exactly when the panel is enabled but NOT docked`() {
        // SIDE: at every width the enabled-but-not-docked panel is
        // overlay-eligible; the disabled panel is never offered; the
        // docked panel is its own visible form (no duplicate layer).
        val enabled = NavigationSettings(mode = NavigationMode.SIDE, secondaryPanelEnabled = true)
        // Compact (width policy says no docking): overlay offered.
        assertTrue(resolveShellLayout(enabled, 411).secondaryPanelOverlayAvailable)
        // Space failure at 600dp (116 < 320): overlay offered.
        assertTrue(resolveShellLayout(enabled, 600).secondaryPanelOverlayAvailable)
        // Docked at 844dp: NOT offered (the docked panel IS the panel).
        assertFalse(resolveShellLayout(enabled, 844).secondaryPanelOverlayAvailable)
        // Disabled: never offered.
        val disabled = enabled.copy(secondaryPanelEnabled = false)
        assertFalse(resolveShellLayout(disabled, 411).secondaryPanelOverlayAvailable)
        assertFalse(resolveShellLayout(disabled, 844).secondaryPanelOverlayAvailable)
        // ADAPTIVE: compact never offers (the bottom presentation); medium
        // offers when enabled (the mission's MEDIUM rule); expanded with
        // the rail preference docks and stops offering.
        val adaptiveEnabled = NavigationSettings.DEFAULT.copy(secondaryPanelEnabled = true)
        assertFalse(resolveShellLayout(adaptiveEnabled, 411).secondaryPanelOverlayAvailable)
        assertTrue(resolveShellLayout(adaptiveEnabled, 700).secondaryPanelOverlayAvailable)
        assertTrue(resolveShellLayout(adaptiveEnabled, 840).secondaryPanelOverlayAvailable)
    }

    // ------------------------------------------------------------------
    // 9. PHASE 4 RESPONSIVE — the drawer / overlay PROPORTIONAL widths
    //    («أبعاد متناسقة مع المساحة المتاحة» — never the fixed docked
    //    widths forced onto a narrow shell)
    // ------------------------------------------------------------------

    @Test
    fun `PHASE4RESPONSIVE the drawer width is the expanded form capped at 85 percent of the shell width`() {
        // Wide shells get the label form's full 220dp…
        assertEquals(220, ShellGeometry.primaryDrawerWidthDp(320))
        assertEquals(220, ShellGeometry.primaryDrawerWidthDp(600))
        assertEquals(220, ShellGeometry.primaryDrawerWidthDp(1_200))
        // …narrow shells cap at 85%: 240dp → 204dp (a SIDE-compact shell).
        assertEquals(204, ShellGeometry.primaryDrawerWidthDp(240))
        // The exact crossover: 85% of 258 = 219.3 → 219 < 220; 259 → 220.
        assertEquals(219, ShellGeometry.primaryDrawerWidthDp(258))
        assertEquals(220, ShellGeometry.primaryDrawerWidthDp(259))
        // Never below a comfortable floor at the narrowest phone shells.
        assertTrue(ShellGeometry.primaryDrawerWidthDp(320) >= 220)
    }

    @Test
    fun `PHASE4RESPONSIVE the secondary overlay width is the expanded form capped at 85 percent of the shell width`() {
        assertEquals(264, ShellGeometry.secondaryOverlayWidthDp(320))
        assertEquals(264, ShellGeometry.secondaryOverlayWidthDp(700))
        assertEquals(264, ShellGeometry.secondaryOverlayWidthDp(1_200))
        // 300dp shell → 255dp overlay (15% workspace stays visible).
        assertEquals(255, ShellGeometry.secondaryOverlayWidthDp(300))
        // 240dp shell → 204dp overlay.
        assertEquals(204, ShellGeometry.secondaryOverlayWidthDp(240))
    }

    // ------------------------------------------------------------------
    // 10. PHASE 4 RESPONSIVE — the full WIDTH LADDER (§8's target matrix:
    //     320 / 360 / 375 / 393 / 411 / 430 / 599 / 600 / 700 / 839 /
    //     840 / 900 / 1200+) × the three modes, table-driven
    // ------------------------------------------------------------------

    /** One ladder cell: the expected layout facts for one (mode, width). */
    private data class LadderCell(
        val mode: NavigationMode,
        val width: Int,
        val presentation: ShellPresentation,
        val primaryForm: PrimaryNavForm,
        val panelDocked: Boolean,
        val overlayAvailable: Boolean
    )

    @Test
    fun `PHASE4RESPONSIVE the width ladder x three modes resolves the full responsive shell`() {
        // Defaults: panel ENABLED, primary stored EXPANDED (the maximal
        // chrome demand — the ladder then exercises every hide decision).
        fun policy(mode: NavigationMode) = NavigationSettings(
            mode = mode,
            secondaryPanelEnabled = true,
            primarySidebarCollapsed = false
        )
        val cells = buildList {
            // BOTTOM: the bar in every width, no side nav, no panel, no overlay.
            listOf(320, 360, 411, 599, 600, 700, 839, 840, 900, 1200).forEach { w ->
                add(LadderCell(NavigationMode.BOTTOM, w, ShellPresentation.BOTTOM_BAR, PrimaryNavForm.NONE, false, false))
            }
            // SIDE: compact widths → drawer (zero width); from 600 the
            // expanded 220 docked form with the panel gated by the space
            // rule (hidden below 844 → overlay offered).
            listOf(320, 360, 375, 393, 411, 430, 599).forEach { w ->
                add(LadderCell(NavigationMode.SIDE, w, ShellPresentation.SIDE_BAR, PrimaryNavForm.DRAWER_OVERLAY, false, true))
            }
            add(LadderCell(NavigationMode.SIDE, 600, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, false, true))
            add(LadderCell(NavigationMode.SIDE, 700, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, false, true))
            // 839dp is still MEDIUM (M=320): 839 − 220 − 264 = 355 ≥ 320 →
            // the panel DOCKS; the moment the EXPANDED class begins (840,
            // M=360) 356 < 360 hides it again — the stricter expanded
            // floor takes over exactly at the class boundary.
            add(LadderCell(NavigationMode.SIDE, 839, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, true, false))
            // 840 → C=356 < 360 (hide); 843 → C=359 < 360 (hide);
            // 844 → C=360 = M (dock).
            add(LadderCell(NavigationMode.SIDE, 840, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, false, true))
            add(LadderCell(NavigationMode.SIDE, 843, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, false, true))
            add(LadderCell(NavigationMode.SIDE, 844, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, true, false))
            add(LadderCell(NavigationMode.SIDE, 900, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, true, false))
            add(LadderCell(NavigationMode.SIDE, 1200, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, true, false))
            // ADAPTIVE: compact → bottom bar (no panel, no overlay);
            // medium → the mode's own rail (no docked panel; overlay
            // offered when enabled); expanded → the stored EXPANDED form
            // (the mission's EXPANDED rule) with the panel space-gated
            // (840/843 → C=356/359 → hide + overlay; 844+ → dock).
            listOf(320, 360, 411, 599).forEach { w ->
                add(LadderCell(NavigationMode.ADAPTIVE, w, ShellPresentation.BOTTOM_BAR, PrimaryNavForm.NONE, false, false))
            }
            listOf(600, 700, 839).forEach { w ->
                add(LadderCell(NavigationMode.ADAPTIVE, w, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_RAIL, false, true))
            }
            add(LadderCell(NavigationMode.ADAPTIVE, 840, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, false, true))
            add(LadderCell(NavigationMode.ADAPTIVE, 843, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, false, true))
            add(LadderCell(NavigationMode.ADAPTIVE, 844, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, true, false))
            add(LadderCell(NavigationMode.ADAPTIVE, 900, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, true, false))
            add(LadderCell(NavigationMode.ADAPTIVE, 1200, ShellPresentation.SIDE_BAR, PrimaryNavForm.DOCKED_EXPANDED, true, false))
        }
        cells.forEach { cell ->
            val layout = resolveShellLayout(policy(cell.mode), cell.width)
            assertEquals(
                "ladder ${cell.mode} @ ${cell.width}dp: presentation",
                cell.presentation,
                layout.presentation
            )
            assertEquals(
                "ladder ${cell.mode} @ ${cell.width}dp: primary form",
                cell.primaryForm,
                layout.primaryForm
            )
            assertEquals(
                "ladder ${cell.mode} @ ${cell.width}dp: panel docked",
                cell.panelDocked,
                layout.secondaryPanelDocked
            )
            assertEquals(
                "ladder ${cell.mode} @ ${cell.width}dp: overlay offered",
                cell.overlayAvailable,
                layout.secondaryPanelOverlayAvailable
            )
        }
    }
}
